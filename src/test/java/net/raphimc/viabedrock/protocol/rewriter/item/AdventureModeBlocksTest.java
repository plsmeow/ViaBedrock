/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.item;

import com.viaversion.viaversion.api.minecraft.item.data.AdventureModePredicate;
import com.viaversion.viaversion.libs.fastutil.ints.IntCollection;
import com.viaversion.viaversion.libs.fastutil.ints.IntList;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockRegistryNames;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdventureModeBlocksTest {

    private static final BlockRegistryNames NAMES = new BlockRegistryNames(List.of("minecraft:oak_log", "minecraft:spruce_log", "minecraft:stone"));
    // Bedrock stone maps to two Java blocks here to show that every state of a named block is allowed.
    private static final Map<String, IntCollection> JAVA_BLOCKS = Map.of(
            "minecraft:oak_log", IntList.of(40),
            "minecraft:spruce_log", IntList.of(41),
            "minecraft:stone", IntList.of(1, 2));
    private static final Function<String, IntCollection> JAVA_BLOCKS_OF = JAVA_BLOCKS::get;

    @Test
    void legacyGroupsAndPlainNamesAllowEveryMappedJavaBlock() {
        final AdventureModePredicate predicate = AdventureModeBlocks.predicate(new String[]{"log", "STONE"},
                NAMES::restrictionBlocks, JAVA_BLOCKS_OF);

        assertEquals(1, predicate.predicates().length);
        assertArrayEquals(new int[]{1, 2, 40, 41}, predicate.predicates()[0].holderSet().ids());
    }

    @Test
    void listsWithoutRegisteredBlocksAddNoComponent() {
        assertNull(AdventureModeBlocks.predicate(new String[0], NAMES::restrictionBlocks, JAVA_BLOCKS_OF));
        assertNull(AdventureModeBlocks.predicate(new String[]{"missing", "pack:missing"}, NAMES::restrictionBlocks, JAVA_BLOCKS_OF));
    }

    @Test
    void canDestroyNamesAdmitMiningOnlyForTheBlocksTheyResolveTo() {
        assertTrue(AdventureModeBlocks.allows(new String[]{"log"}, "minecraft:spruce_log", NAMES::restrictionBlocks));
        assertFalse(AdventureModeBlocks.allows(new String[]{"log"}, "minecraft:stone", NAMES::restrictionBlocks));
        assertFalse(AdventureModeBlocks.allows(new String[0], "minecraft:stone", NAMES::restrictionBlocks));
        assertFalse(AdventureModeBlocks.allows(new String[]{"stone"}, null, NAMES::restrictionBlocks));
    }

}
