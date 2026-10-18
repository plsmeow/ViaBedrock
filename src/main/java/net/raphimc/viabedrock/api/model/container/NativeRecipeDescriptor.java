/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeMolangExpression;

import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/** Resolved native descriptor values. Registry queries remain live for alias enumeration. */
public sealed interface NativeRecipeDescriptor permits NativeRecipeDescriptor.Empty, NativeRecipeDescriptor.Ordinary,
        NativeRecipeDescriptor.ComplexAlias, NativeRecipeDescriptor.Deferred, NativeRecipeDescriptor.Molang, NativeRecipeDescriptor.Tag {

    /** Each decoded ingredient position owns its lazy name or admitted concrete payload. */
    static NativeRecipeDescriptor resolve(final ItemDescriptor input, final Supplier<? extends Registry> registry) {
        return switch (input) {
            case ItemDescriptor.InvalidDescriptor _ -> Empty.INSTANCE;
            case ItemDescriptor.ItemNameDescriptor name -> name.fullName().isEmpty() ? Empty.INSTANCE : new Deferred(name.fullName(), name.auxValue());
            case ItemDescriptor.ItemTagDescriptor tag -> resolveTag(tag.itemTag(), registry.get());
            case ItemDescriptor.MolangDescriptor molang -> resolveMolang(molang.tagExpression());
            default -> throw new IllegalArgumentException("Unsupported native recipe descriptor: " + input.getType());
        };
    }

    static NativeRecipeDescriptor resolveTag(final String name, final Registry registry) {
        return name.isEmpty() || registry.tagMembers(name).isEmpty() ? Empty.INSTANCE : new Tag(name);
    }

    static NativeRecipeDescriptor resolveName(final String name, final int auxiliary, final Registry registry) {
        if (name.isEmpty()) {
            return Empty.INSTANCE;
        }
        final short requested = (short) auxiliary;
        if (requested == Short.MAX_VALUE && registry.hasComplexAlias(name)) {
            return new ComplexAlias(name, registry.aliasRepresentative(name));
        }
        final Lookup lookup = registry.lookupItem(name, requested);
        if (lookup == null || lookup.item == null) {
            final NativeItemDefinitions.Definition<?> fallback = registry.fallbackBlockItem(name);
            return fallback == null ? Empty.INSTANCE : new Ordinary(fallback, Short.MAX_VALUE);
        }
        final short resolved = (short) lookup.auxiliary;
        if (resolved != Short.MAX_VALUE && registry.hasAssociatedBlock(lookup.item)
                && registry.blockState(lookup.item, resolved) == null) {
            return Empty.INSTANCE;
        }
        return new Ordinary(lookup.item, (short) Math.max(0, resolved));
    }

    static NativeRecipeDescriptor resolveMolang(final String expression) {
        return RecipeMolangExpression.compile(expression).<NativeRecipeDescriptor>map(Molang::new).orElse(Empty.INSTANCE);
    }

    boolean isEmpty(Registry registry);

    /** Preview descriptors never carry a source stack or its network identity. */
    default Preview preview(final Registry registry, final String preferred, final int amount) {
        return switch (this) {
            case Empty _, Molang _ -> null;
            case Deferred deferred -> deferred.value(registry).preview(registry, preferred, amount);
            case Ordinary ordinary -> new Preview(new ItemRecipeDescriptor(ordinary.item, ordinary.auxiliary), (short) amount);
            case Tag tag -> variant(registry.tagMembers(tag.name), preferred);
            case ComplexAlias alias -> variant(registry.aliasMembers(alias.name).stream().map(registry::aliasMember)
                    .filter(Objects::nonNull).toList(), preferred);
        };
    }

    private static Preview variant(final Iterable<NativeItemDefinitions.Definition<?>> members, final String preferred) {
        NativeItemDefinitions.Definition<?> first = null;
        for (final var member : members) {
            if (first == null) {
                first = member;
            }
            if (familyPrefix(member.identifier()).equals(preferred)) {
                return new Preview(new ItemRecipeDescriptor(member, Short.MAX_VALUE), 1);
            }
        }
        return first == null ? null : new Preview(new ItemRecipeDescriptor(first, Short.MAX_VALUE), 1);
    }

    /** The native Item path excludes its namespace and stops at its first underscore. */
    static String familyPrefix(final String identifier) {
        final int start = identifier.indexOf(':') + 1;
        final int end = identifier.indexOf('_', start);
        return end < 0 ? "" : identifier.substring(start, end);
    }

    /** Ordinary descriptors retain recipe metadata; predicates choose a concrete source. */
    default ItemRecipeDescriptor craftDescriptor(final ItemRecipeDescriptor source, final Registry registry) {
        return switch (this) {
            case Empty _ -> null;
            case Deferred deferred -> deferred.value(registry).craftDescriptor(source, registry);
            case Ordinary ordinary -> new ItemRecipeDescriptor(ordinary.item, ordinary.auxiliary);
            case ComplexAlias _, Tag _, Molang _ -> source;
        };
    }

    /** Match the default concrete descriptor produced from a source stack after native source guards. */
    default boolean matchesSource(final BedrockItem source, final Registry registry,
                                  final Function<BedrockItem, ItemRecipeDescriptor> descriptor) {
        if (!RecipeIngredientMatcher.eligible(source)) {
            return false;
        }
        return this.matchesStack(source, registry, descriptor);
    }

    /** Compare constructed descriptors independently of the caller's recipe-source admission. */
    default boolean matchesStack(final BedrockItem source, final Registry registry,
                                 final Function<BedrockItem, ItemRecipeDescriptor> descriptor) {
        final ItemRecipeDescriptor candidate = descriptor.apply(source);
        return this.matchesCandidate(candidate, source.tag() != null, registry);
    }

    private boolean matchesCandidate(final ItemRecipeDescriptor candidate, final boolean userdata, final Registry registry) {
        return switch (this) {
            case Empty _ -> candidate == null && !userdata;
            case Deferred deferred -> deferred.value(registry).matchesCandidate(candidate, userdata, registry);
            case Ordinary ordinary -> candidate != null && candidate.key().matches(ordinary.key(), auxiliary -> registry.hasAssociatedBlock(ordinary.item)
                    ? registry.blockState(ordinary.item, (short) auxiliary) : null);
            case Tag tag -> candidate != null && registry.tags(candidate.definition()).contains(tag.name);
            case Molang molang -> candidate != null && molang.expression.matches(registry.tags(candidate.definition()));
            case ComplexAlias alias -> {
                if (candidate == null) {
                    yield false;
                }
                boolean matched = false;
                for (final String member : registry.aliasMembers(alias.name)) {
                    final NativeItemDefinitions.Definition<?> item = registry.aliasMember(member);
                    if (item != null && (item.id() & 0xFFFF) == (candidate.definition().id() & 0xFFFF)) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
        };
    }

    record Preview(ItemRecipeDescriptor descriptor, int amount) { }

    /** These are native registry/block interfaces, not a fallback policy for unavailable data. */
    interface Registry {
        boolean hasComplexAlias(String name);

        List<String> tags(NativeItemDefinitions.Definition<?> item);

        Set<NativeItemDefinitions.Definition<?>> tagMembers(String name);

        Lookup lookupItem(String name, short auxiliary);

        NativeItemDefinitions.Definition<?> fallbackBlockItem(String name);

        boolean hasAssociatedBlock(NativeItemDefinitions.Definition<?> item);

        Object blockState(NativeItemDefinitions.Definition<?> item, short auxiliary);

        NativeItemDefinitions.Definition<?> aliasRepresentative(String name);

        List<String> aliasMembers(String name);

        NativeItemDefinitions.Definition<?> aliasMember(String name);
    }

    record Lookup(NativeItemDefinitions.Definition<?> item, int auxiliary) { }

    /** Each native ingredient position owns its deferred value and retains the first resolution. */
    final class Deferred implements NativeRecipeDescriptor {
        private final String name;
        private final short auxiliary;
        private NativeRecipeDescriptor resolved;

        public Deferred(final String name, final int auxiliary) {
            this.name = Objects.requireNonNull(name);
            this.auxiliary = (short) auxiliary;
        }

        private NativeRecipeDescriptor value(final Registry registry) {
            if (this.resolved == null) {
                this.resolved = resolveName(this.name, this.auxiliary, registry);
            }
            return this.resolved;
        }

        @Override
        public boolean isEmpty(final Registry registry) {
            return this.value(registry).isEmpty(registry);
        }
    }

    enum Empty implements NativeRecipeDescriptor {
        INSTANCE;

        @Override
        public boolean isEmpty(final Registry registry) {
            return true;
        }
    }

    record Ordinary(NativeItemDefinitions.Definition<?> item, short auxiliary) implements NativeRecipeDescriptor {
        public Ordinary {
            Objects.requireNonNull(item);
            if (auxiliary < 0) {
                throw new IllegalArgumentException("Resolved descriptor auxiliary must be nonnegative");
            }
        }

        public ItemRecipeKey key() {
            return new ItemRecipeKey(this.item.id() & 0xFFFF, this.auxiliary);
        }

        @Override
        public boolean isEmpty(final Registry registry) {
            return this.item.identifier().equals("minecraft:air");
        }
    }

    /** Admission and emptiness enumerate the index; matching reads the candidate receiver independently. */
    record Tag(String name) implements NativeRecipeDescriptor {
        public Tag {
            Objects.requireNonNull(name);
        }

        @Override
        public boolean isEmpty(final Registry registry) {
            for (final var member : registry.tagMembers(this.name)) {
                if (!member.identifier().equals("minecraft:air")) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Native Molang payloads have no representative even when their predicate matches concrete Items. */
    record Molang(RecipeMolangExpression expression) implements NativeRecipeDescriptor {
        public Molang {
            Objects.requireNonNull(expression);
        }

        @Override
        public boolean isEmpty(final Registry registry) {
            return true;
        }
    }

    /** The representative is retained for presentation. Membership controls emptiness and matching. */
    record ComplexAlias(String name, NativeItemDefinitions.Definition<?> representative) implements NativeRecipeDescriptor {
        public ComplexAlias {
            Objects.requireNonNull(name);
        }

        @Override
        public boolean isEmpty(final Registry registry) {
            for (final String member : registry.aliasMembers(this.name)) {
                final NativeItemDefinitions.Definition<?> item = registry.aliasMember(member);
                if (item != null && !item.identifier().equals("minecraft:air")) {
                    return false;
                }
            }
            return true;
        }
    }

}
