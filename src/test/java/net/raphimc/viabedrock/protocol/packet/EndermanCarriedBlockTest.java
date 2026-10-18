/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.rewriter.EntityMetadataRewriter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EndermanCarriedBlockTest {

    @Test
    void carriesTheHeldBlockStateAndNothingForOtherItems() {
        final BedrockItem grass = new BedrockItem(2, (short) 0, (byte) 1, null, new String[0], new String[0], 0L, 41, null);
        final BedrockItem stick = new BedrockItem(280, (short) 0, (byte) 1, null, new String[0], new String[0], 0L, null, null);
        assertEquals(9, EntityMetadataRewriter.carriedBlockState(grass, id -> id == 41 ? 9 : -1));
        assertEquals(0, EntityMetadataRewriter.carriedBlockState(stick, id -> 9));
        assertEquals(0, EntityMetadataRewriter.carriedBlockState(null, id -> 9));
        assertEquals(0, EntityMetadataRewriter.carriedBlockState(grass, id -> -1), "unmapped blocks carry nothing");
    }

}
