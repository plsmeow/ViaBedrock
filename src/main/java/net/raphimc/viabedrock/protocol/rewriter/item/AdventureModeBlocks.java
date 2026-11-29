/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.item;

import com.viaversion.viaversion.api.minecraft.HolderSet;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.predicate.DataComponentMatchers;
import com.viaversion.viaversion.api.minecraft.data.predicate.DataComponentPredicate;
import com.viaversion.viaversion.api.minecraft.item.data.AdventureModePredicate;
import com.viaversion.viaversion.api.minecraft.item.data.BlockPredicate;
import com.viaversion.viaversion.libs.fastutil.ints.IntCollection;
import com.viaversion.viaversion.libs.fastutil.ints.IntOpenHashSet;
import com.viaversion.viaversion.libs.fastutil.ints.IntSet;

import java.util.Arrays;
import java.util.Set;
import java.util.function.Function;

/**
 * Converts the CanPlaceOn and CanDestroy lists of a Bedrock item into Java adventure mode predicates.
 * The native lists name Block types, so a predicate matches every Java state of the blocks they map to.
 */
public final class AdventureModeBlocks {

    private AdventureModeBlocks() {
    }

    /**
     * Whether a Bedrock list names the block. The native destroy permission check receives the held item, so a
     * CanDestroy entry admits mining when the player lacks the Mine ability, as in Bedrock adventure mode.
     */
    public static boolean allows(final String[] names, final String blockIdentifier, final Function<String[], Set<String>> resolve) {
        return names.length != 0 && blockIdentifier != null && resolve.apply(names).contains(blockIdentifier);
    }

    /**
     * Returns null when no listed name resolves to a Java block. The native hover text omits the section for
     * an empty list, and Java adventure mode restricts an item without the component in the same way.
     *
     * @param names         the item's CanPlaceOn or CanDestroy names
     * @param resolve       native Block lookup, including legacy groups and name normalization
     * @param javaBlocksOf  Java Block registry IDs of every state of one registered Bedrock block
     */
    public static AdventureModePredicate predicate(final String[] names, final Function<String[], Set<String>> resolve,
                                                   final Function<String, IntCollection> javaBlocksOf) {
        if (names.length == 0) {
            return null;
        }
        final IntSet javaBlocks = new IntOpenHashSet();
        for (final String block : resolve.apply(names)) {
            final IntCollection ids = javaBlocksOf.apply(block);
            if (ids != null) {
                javaBlocks.addAll(ids);
            }
        }
        if (javaBlocks.isEmpty()) {
            return null;
        }
        // Sorted IDs keep converted items equal when the same lists arrive in another order.
        final int[] ids = javaBlocks.toIntArray();
        Arrays.sort(ids);
        return new AdventureModePredicate(new BlockPredicate[]{new BlockPredicate(HolderSet.of(ids), null, null,
                new DataComponentMatchers(new StructuredData[0], new DataComponentPredicate[0]))});
    }

}
