/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model.recipe;

import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;

import java.util.Objects;
import java.util.function.IntFunction;

/** A source descriptor retains the resolved Item receiver independently of its numeric cache key. */
public record ItemRecipeDescriptor(NativeItemDefinitions.Definition<?> definition, short metadata) {

    public ItemRecipeDescriptor {
        Objects.requireNonNull(definition);
        if (metadata < 0) {
            throw new IllegalArgumentException("Resolved descriptor metadata must be nonnegative");
        }
    }

    public ItemRecipeKey key() {
        return new ItemRecipeKey(this.definition.id() & 0xFFFF, this.metadata);
    }

    /** The lookup returns the resolved Item's numeric ID, which can differ from the lookup key. */
    public static ItemRecipeDescriptor fromDefinition(final int identifier, final short metadata,
                                               final BlockItemDescriptor block, final IntFunction<NativeItemDefinitions.Definition<?>> lookup) {
        final int original = identifier & 0xFFFF;
        if (block != null) {
            final NativeItemDefinitions.Definition<?> resolved = lookup.apply(block.numericItemId());
            if (metadata == Short.MAX_VALUE) {
                return resolved != null ? new ItemRecipeDescriptor(resolved, Short.MAX_VALUE) : null;
            }
            if (resolved != null && (resolved.id() & 0xFFFF) == original) {
                return new ItemRecipeDescriptor(resolved, normalize(block.auxiliary()));
            }
            // The native invalid descriptor reports ID 0xFFFF. That comparison
            // can retain the invalid result instead of falling back to the Item.
            if (resolved == null && original == 0xFFFF) {
                return null;
            }
        }
        final NativeItemDefinitions.Definition<?> resolved = lookup.apply(original);
        return resolved != null ? new ItemRecipeDescriptor(resolved, normalize(metadata)) : null;
    }

    private static short normalize(final short metadata) {
        return (short) Math.max(0, metadata);
    }

}
