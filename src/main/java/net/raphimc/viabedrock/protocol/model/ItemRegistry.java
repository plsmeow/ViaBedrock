/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.api.model.container.NativeStoragePolicy;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeDescriptor;
import net.raphimc.viabedrock.api.model.NativeItemNames;

import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/** A connection's constructed definitions, raw declarations and independent lookup owners. */
public final class ItemRegistry {

    private final NativeItemDefinitions<ItemDefinitionProperties> definitions;
    private final List<ItemEntry> registrations;
    private final Map<String, Integer> ids;
    private final Map<String, Set<NativeItemDefinitions.Definition<?>>> tagIndex;

    public ItemRegistry(final ItemEntry[] entries) {
        this(entries, BuiltinItemRegistry::resolveBlock, BaseGameVersion.INVALID);
    }

    public ItemRegistry(final ItemEntry[] entries, final BaseGameVersion baseGameVersion) {
        this(entries, BuiltinItemRegistry::resolveBlock, baseGameVersion);
    }

    public ItemRegistry(final ItemEntry[] entries, final Function<String, String> resolveBlock) {
        this(entries, resolveBlock, BaseGameVersion.INVALID);
    }

    public ItemRegistry(final ItemEntry[] entries, final Function<String, String> resolveBlock, final BaseGameVersion baseGameVersion) {
        Objects.requireNonNull(baseGameVersion);
        this.registrations = List.of(entries.clone());
        this.definitions = BuiltinItemRegistry.create(this.registrations, resolveBlock);
        this.ids = this.definitions.definitions().stream().collect(Collectors.toUnmodifiableMap(
                NativeItemDefinitions.Definition::identifier, NativeItemDefinitions.Definition::id));
        final Map<String, Set<NativeItemDefinitions.Definition<?>>> index = new HashMap<>();
        for (final var definition : this.definitions.ownedDefinitions()) {
            final BaseGameVersion minimum = definition.receiver().minimumBaseGameVersion();
            if (minimum.valid() && baseGameVersion.isLowerThan(minimum)) {
                continue;
            }
            for (final String tag : definition.receiver().tags()) {
                index.computeIfAbsent(tag, ignored -> new HashSet<>()).add(definition);
            }
        }
        this.tagIndex = index.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                entry -> Set.copyOf(entry.getValue())));
    }

    /** Named definitions can share an ID. Numeric lookup selects its own surviving owner. */
    public Map<String, Integer> ids() {
        return this.ids;
    }

    public List<? extends NativeItemDefinitions.Definition<?>> definitions() {
        return this.definitions.definitions();
    }

    /** Raw packet declarations retain their complete data independently of factory selection. */
    public List<ItemEntry> registrations() {
        return this.registrations;
    }

    public NativeItemDefinitions.Definition<?> definition(final String identifier) {
        return this.definitions.exact(identifier);
    }

    public NativeItemDefinitions.Definition<?> definition(final int id) {
        return this.definitions.numeric(id);
    }

    /** Raw snapshots select the numeric owner; constructed stacks retain their selected receiver. */
    public NativeItemDefinitions.Definition<?> definition(final BedrockItem item) {
        if (item == null) {
            return null;
        }
        return item.definition() != null ? item.definition() : this.definition(item.identifier());
    }

    public String identifier(final BedrockItem item) {
        final var definition = this.definition(item);
        return definition != null ? definition.identifier() : null;
    }

    /** Tags belong to the selected receiver, including a retained definition after ID collisions. */
    public List<String> tags(final NativeItemDefinitions.Definition<?> definition) {
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).tags() : List.of();
    }

    public List<String> tags(final BedrockItem item) {
        return this.tags(this.definition(item));
    }

    public BaseGameVersion minimumBaseGameVersion(final NativeItemDefinitions.Definition<?> definition) {
        return ((ItemDefinitionProperties) definition.receiver()).minimumBaseGameVersion();
    }

    /** Admission uses this version-filtered index; matching reads the converted receiver's own tags. */
    public Set<NativeItemDefinitions.Definition<?>> tagMembers(final String tag) {
        return tag.isEmpty() ? Set.of() : this.tagIndex.getOrDefault(tag, Set.of());
    }

    public Map<String, Set<NativeItemDefinitions.Definition<?>>> tagIndex() {
        return this.tagIndex;
    }

    /** Occupied-slot merging requires the same native Item object. */
    public boolean sameDefinition(final BedrockItem first, final BedrockItem second) {
        final var definition = this.definition(first);
        return definition != null && definition == this.definition(second);
    }

    /** Full stack queries compare the native Item name and ID independently of pointer identity. */
    public boolean sameItem(final BedrockItem first, final BedrockItem second) {
        final var a = this.definition(first);
        final var b = this.definition(second);
        return a != null && b != null && a.id() == b.id() && a.identifier().equals(b.identifier());
    }

    /** Parse a saved name and select a definition without metadata alias rewriting. */
    public NativeItemDefinitions.Definition<?> directDefinition(final String name) {
        return this.definitions.direct(name);
    }

    /** The caller retains the constructed definition selected by this registry. */
    public String associatedBlock(final NativeItemDefinitions.Definition<?> definition) {
        return ((ItemDefinitionProperties) definition.receiver()).cooking().blockIdentifier();
    }

    public String identifier(final int id) {
        final var definition = this.definitions.numeric(id);
        return definition != null ? definition.identifier() : null;
    }

    /** Actual named lookup, before class-specific ItemStack construction and metadata normalization. */
    public NativeItemDefinitions.Lookup<?> lookup(final String name, final int auxiliary) {
        return this.definitions.lookup(name, auxiliary);
    }

    public NativeItemDefinitions.Lookup<?> lookup(final NativeItemName name) {
        return this.definitions.lookup(name);
    }

    /** Armor admission follows the selected Item receiver and its associated Block definition. */
    public Integer armorSlot(final BedrockItem item) {
        final var definition = this.definition(item);
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).armorSlot() : null;
    }

    public boolean allowsOffhand(final BedrockItem item) {
        final var definition = this.definition(item);
        return definition != null && ((ItemDefinitionProperties) definition.receiver()).offhand();
    }

    public ItemStackingProperties stackingProperties(final BedrockItem item) {
        final var definition = this.definition(item);
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).stacking() : null;
    }

    public ItemAirUseProperties airUseProperties(final NativeItemDefinitions.Definition<?> definition) {
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).airUse() : ItemAirUseProperties.NONE;
    }

    public ItemAirUseProperties airUseProperties(final BedrockItem item) {
        return this.airUseProperties(this.definition(item));
    }

    public ItemStorageProperties storageProperties(final BedrockItem item) {
        final var definition = this.definition(item);
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).storage() : ItemStorageProperties.NONE;
    }

    public NativeStoragePolicy storagePolicy(final BedrockItem item, final NativeRecipeDescriptor.Registry registry,
                                             final Integer molangVersion) {
        final var definition = this.definition(item);
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).storagePolicy(registry, molangVersion) : null;
    }

    public int creativeCategory(final int id) {
        final var definition = this.definitions.numeric(id);
        return definition != null ? definition.receiver().category() : 0;
    }

    /** Creative membership writes to the numeric owner's shared definition. */
    boolean assignCreativeCategory(final int id, final int category) {
        final var definition = this.definitions.numeric(id);
        if (definition == null) {
            return false;
        }
        definition.receiver().category(category);
        return true;
    }

    public boolean hasComplexAlias(final String name) {
        return BuiltinItemAliases.hasComplexAlias(name);
    }

    public List<String> complexAliasMembers(final String name) {
        return BuiltinItemAliases.members(name);
    }

    /** Native fallback rewriting follows the priority-name lookup. */
    public NativeItemName rewriteLegacyName(final NativeItemName query) {
        return BuiltinItemAliases.rewrite(query);
    }

    /** Convert an already constructed native stack with its exact block ownership. */
    public ItemRecipeKey recipeKey(final BedrockItem item, final BlockItemDescriptor block) {
        final ItemRecipeDescriptor descriptor = this.recipeDescriptor(item, block);
        return descriptor != null ? descriptor.key() : null;
    }

    public ItemRecipeDescriptor recipeDescriptor(final BedrockItem item, final BlockItemDescriptor block) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        return ItemRecipeDescriptor.fromDefinition(item.identifier(), item.data(), block, this::numericRecipeDefinition);
    }

    /** Raw metadata reaches associated-block resolution before the native constructor normalizes it. */
    public BedrockItem createNetworkItem(final int identifier, final short metadata, final byte amount,
                                         final ItemStackHeader.Block runtimeBlock,
                                         final BiFunction<NativeItemDefinitions.Definition<?>, Short, ItemStackHeader.Block> associatedBlock) {
        return construct(ItemStackHeader.fromNetwork(identifier, metadata, amount, runtimeBlock, associatedBlock,
                this::definition, this::canonicalDefinition));
    }

    /** Recipe descriptors discard auxiliary data on the selected Item's own Block association. */
    public BedrockItem createRecipeResult(final int identifier, final short metadata, final byte amount,
                                          final ItemStackHeader.Block runtimeBlock,
                                          final BiFunction<NativeItemDefinitions.Definition<?>, Short, ItemStackHeader.Block> associatedBlock) {
        final var selected = this.definition(identifier);
        if (selected == null) {
            return BedrockItem.empty();
        }
        final short auxiliary = this.associatedBlock(selected) != null ? 0 : (short) Math.max(0, metadata);
        return this.createNetworkItem(identifier, auxiliary, amount, runtimeBlock, associatedBlock);
    }

    public BedrockItem createDefinitionItem(final NativeItemDefinitions.Definition<?> definition, final int metadata, final int amount,
                                             final BiFunction<NativeItemDefinitions.Definition<?>, Short, ItemStackHeader.Block> associatedBlock) {
        return construct(ItemStackHeader.fromDefinition(definition, metadata, amount, associatedBlock, this::definition, this::canonicalDefinition));
    }

    public BedrockItem createNamedItem(final String name, final int metadata, final int amount,
                                        final BiFunction<NativeItemDefinitions.Definition<?>, Short, ItemStackHeader.Block> associatedBlock) {
        return construct(ItemStackHeader.fromNamed(this.lookup(name, metadata), amount, associatedBlock, this::definition, this::canonicalDefinition));
    }

    static BedrockItem construct(final ItemStackHeader header) {
        if (header == null) {
            return BedrockItem.empty();
        }
        final BedrockItem item = header.definition() != null
                ? new BedrockItem(header.definition(), header.metadata(), header.amount())
                : new BedrockItem(0, header.metadata(), header.amount());
        if (header.block() != null) {
            item.setBlockRuntimeId(header.block().runtimeId());
        }
        return item;
    }

    NativeItemDefinitions.Definition<?> canonicalDefinition(final NativeItemDefinitions.Definition<?> selected, final Short auxiliary) {
        if (auxiliary == null && this.definitions.priority(selected.identifier()) == null
                && !BuiltinItemAliases.metadataIndependent(selected.identifier())) {
            throw new IllegalArgumentException("Missing native block auxiliary for metadata-dependent Item " + selected.identifier());
        }
        // With no metadata rewrite, the placeholder auxiliary cannot change the selected definition.
        return this.lookup(new NativeItemName(selected.identifier(), auxiliary != null ? auxiliary : 0)).definition();
    }

    private NativeItemDefinitions.Definition<?> numericRecipeDefinition(final int id) {
        final short narrowed = (short) id;
        final var entry = narrowed == 0 || narrowed == -1 ? null : this.definition(narrowed);
        return entry;
    }

    public ItemCookingProperties cookingProperties(final BedrockItem item) {
        final var definition = this.definition(item);
        return definition != null ? ((ItemDefinitionProperties) definition.receiver()).cooking() : ItemCookingProperties.NONE;
    }

    public Map<String, ItemCookingProperties> cookingProperties() {
        return this.definitions.definitions().stream().collect(Collectors.toUnmodifiableMap(
                NativeItemDefinitions.Definition::identifier, definition -> definition.receiver().cooking()));
    }

    public String customName(final String identifier, final CompoundTag data) {
        final var definition = this.definitions.exact(identifier);
        return definition != null ? NativeItemNames.customName(data, definition.receiver().writtenBook()) : null;
    }

    public String componentDescription(final String identifier) {
        final var definition = this.definitions.exact(identifier);
        return definition != null ? definition.receiver().description() : null;
    }

    public String ordinaryNameKey(final String identifier, final Short auxiliaryData, final CompoundTag data,
                                  final ItemNameContext context) {
        final var definition = this.definitions.exact(identifier);
        return definition != null ? definition.receiver().ordinaryName(auxiliaryData, data, context) : null;
    }

    /** Primary text belongs to the stack's selected definition, including retained and zero-count stacks. */
    public String primaryName(final BedrockItem item, final ItemNameContext context,
                              final BiFunction<String, List<String>, String> formatter) {
        final var definition = this.definition(item);
        if (definition == null) {
            return "";
        }
        final var properties = (ItemDefinitionProperties) definition.receiver();
        return NativeItemNames.primary(true, item.tag(), properties.writtenBook(),
                () -> context.translate().apply(properties.ordinaryName(item.data(), item.tag(), context)), context.translate(), formatter);
    }

    /** Native null-stack tests include the selected air definition, independently of its numeric ID. */
    public boolean isEmpty(final BedrockItem item) {
        final var definition = this.definition(item);
        return item == null || item.isEmpty() || definition == null || definition.identifier().equals("minecraft:air");
    }

    /** The retained native receiver selects the secondary producer independently of stack count. */
    public String secondaryDescription(final BedrockItem item, final boolean creative, final ItemDescriptionContext context) {
        final var definition = this.definition(item);
        return definition == null ? "" : BuiltinItemDescriptions.describe(((ItemDefinitionProperties) definition.receiver()).secondaryDescription(),
                definition.identifier(), item, creative, context, this::isEmpty);
    }

    /** Food component updates retain omitted components and resolve through the current registry identity. */
    public Map<String, ItemFoodProperties> foodProperties() {
        return this.definitions.definitions().stream().collect(Collectors.toUnmodifiableMap(
                NativeItemDefinitions.Definition::identifier, definition -> definition.receiver().food()));
    }

    public Set<String> componentItems() {
        return this.definitions.definitions().stream().filter(definition -> definition.receiver().component())
                .map(NativeItemDefinitions.Definition::identifier).collect(Collectors.toUnmodifiableSet());
    }

    public Map<String, ItemStackingProperties> stackingProperties() {
        return this.definitions.definitions().stream().collect(Collectors.toUnmodifiableMap(
                NativeItemDefinitions.Definition::identifier, definition -> definition.receiver().stacking()));
    }

}
