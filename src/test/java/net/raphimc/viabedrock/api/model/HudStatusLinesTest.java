/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.storage.WorldClockTracker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HudStatusLinesTest {

    private static final TextDefinitions TEXTS = texts("""
            map.position=Position: %s, %s, %s
            hudScreen.daysPlayed=Days played: %s
            hudScreen.daysPlayed.overflow=Too many to count!
            """);

    @Test
    void positionFloorsEachComponentTowardNegativeInfinity() {
        assertEquals("Position: -1, 64, 12", HudStatusLines.position(TEXTS, -0.25, 64.999, 12.5));
    }

    @Test
    void daysPlayedCountsWholeDaysAndReportsAnOverflowedTime() {
        assertEquals("Days played: 0", HudStatusLines.daysPlayed(TEXTS, 23_999L));
        assertEquals("Days played: 3", HudStatusLines.daysPlayed(TEXTS, 72_000L));
        assertEquals("Days played: Too many to count!", HudStatusLines.daysPlayed(TEXTS, 1L << 31));
    }

    @Test
    void legacyOverworldTimeAdvancesOnlyWhileTheDayCycleRuns() {
        final WorldClockTracker tracker = new WorldClockTracker();
        tracker.setLegacyTime(100L, 30_000L, true);
        assertEquals(30_050L, tracker.overworldTime(150L, 0).orElseThrow());
        tracker.setLegacyTime(150L, 30_050L, false);
        assertEquals(30_050L, tracker.overworldTime(400L, 0).orElseThrow());
    }

    private static TextDefinitions texts(final String lang) {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                + "\",\"version\":[1,0,0],\"name\":\"HUD status texts\"}}");
        content.put("texts/en_US.lang", NbtUtf8.encode(lang));
        return new TextDefinitions(List.of(new ResourcePack(content)));
    }

}
