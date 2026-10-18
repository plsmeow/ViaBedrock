/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;

import java.util.List;
import java.util.Set;
import java.util.Objects;

/** Recipe lookup through the connection's constructed definitions and registered block context. */
public final class NativeRecipeRegistry implements NativeRecipeDescriptor.Registry {

    private final ItemRegistry items;
    private final BlockStateRewriter blocks;

    public NativeRecipeRegistry(final ItemRegistry items, final BlockStateRewriter blocks) {
        this.items = Objects.requireNonNull(items);
        this.blocks = Objects.requireNonNull(blocks);
    }

    @Override
    public Set<NativeItemDefinitions.Definition<?>> tagMembers(final String name) {
        return this.items.tagMembers(name);
    }

    @Override
    public List<String> tags(final NativeItemDefinitions.Definition<?> item) {
        return this.items.tags(item);
    }

    @Override
    public boolean hasComplexAlias(final String name) {
        return this.items.hasComplexAlias(name);
    }

    @Override
    public NativeRecipeDescriptor.Lookup lookupItem(final String name, final short auxiliary) {
        final var lookup = this.items.lookup(name, auxiliary);
        return new NativeRecipeDescriptor.Lookup(lookup.definition(), lookup.auxiliary());
    }

    @Override
    public NativeItemDefinitions.Definition<?> fallbackBlockItem(final String name) {
        final Integer id = this.blocks.registeredBlockItemId(name);
        return id != null ? this.items.definition(id) : null;
    }

    @Override
    public boolean hasAssociatedBlock(final NativeItemDefinitions.Definition<?> item) {
        return this.items.associatedBlock(item) != null;
    }

    @Override
    public Object blockState(final NativeItemDefinitions.Definition<?> item, final short auxiliary) {
        final String association = this.items.associatedBlock(item);
        return association != null ? this.blocks.blockItemState(association, auxiliary) : null;
    }

    @Override
    public NativeItemDefinitions.Definition<?> aliasRepresentative(final String name) {
        return this.items.lookup(name, 0).definition();
    }

    @Override
    public List<String> aliasMembers(final String name) {
        return this.items.complexAliasMembers(name);
    }

    @Override
    public NativeItemDefinitions.Definition<?> aliasMember(final String name) {
        return this.items.directDefinition(name);
    }

}
