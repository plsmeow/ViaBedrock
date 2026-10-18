/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.chunks.PaletteType;
import net.raphimc.viabedrock.api.chunk.datapalette.BedrockDataPalette;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSectionImpl;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkTrackerTest {

    @Test
    void ignoresRepeatedSubChunkAfterApplyingPendingUpdates() {
        final BedrockChunkSectionImpl section = new BedrockChunkSectionImpl();
        section.addPendingBlockUpdate(0, 0, 0, 0, 3);

        assertTrue(ChunkTracker.mergeSectionIfPending(section, sectionWithBlock(1), 0));
        assertEquals(3, section.palette(PaletteType.BLOCKS).idAt(0));

        assertFalse(ChunkTracker.mergeSectionIfPending(section, sectionWithBlock(2), 0));
        assertEquals(3, section.palette(PaletteType.BLOCKS).idAt(0));
    }

    private static BedrockChunkSectionImpl sectionWithBlock(final int blockId) {
        final BedrockChunkSectionImpl section = new BedrockChunkSectionImpl();
        final BedrockDataPalette palette = new BedrockDataPalette();
        palette.addId(blockId);
        section.addPalette(PaletteType.BLOCKS, palette);
        return section;
    }

}
