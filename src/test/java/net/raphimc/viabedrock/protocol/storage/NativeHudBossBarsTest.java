/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class NativeHudBossBarsTest {

    // Stands in for an authored boss panel that hides bars presented by a hotbar text control.
    private static final Function<List<String>, List<Boolean>> AUTHORED_PANEL =
            names -> names.stream().map(name -> !name.startsWith("tip*")).toList();

    @Test
    void javaBarsRemainVisibleUntilTheClientCanRenderTheirAuthoredReplacement() {
        final var bars = new NativeHudBossBars();
        bars.add(1, "tip*100Queue", 1F, 0, 0);

        final var fallback = bars.present(false, names -> {
            fail("A client without native HUD support must not evaluate authored bar visibility");
            return List.of();
        });
        assertTrue(fallback.getFirst().added());
        assertTrue(bars.get(1).javaVisible());

        final var admitted = bars.present(true, AUTHORED_PANEL);
        assertTrue(admitted.getFirst().removed(), "Late channel registration transfers presentation to the authored HUD");
        assertFalse(bars.get(1).javaVisible());

        final var restored = bars.present(false, AUTHORED_PANEL);
        assertTrue(restored.getFirst().added());
        assertTrue(bars.get(1).javaVisible());
    }

    @Test
    void javaBarsFollowTheAuthoredPanelAsBossNamesChange() {
        final var bars = new NativeHudBossBars();
        assertTrue(bars.add(1, "tip*100Queue", 1F, 0, 0));
        assertTrue(bars.add(2, "Dragon", .5F, 0, 0));
        assertFalse(bars.add(2, "Duplicate", .5F, 0, 0));

        final var initial = bars.present(true, AUTHORED_PANEL);
        assertEquals(List.of(2L), initial.stream().map(change -> change.bar().uniqueId()).toList());
        assertTrue(initial.getFirst().added());
        assertFalse(bars.get(1).javaVisible());
        assertEquals(List.of("tip*100Queue", "Dragon"), bars.names(), "Hidden bars stay in the native collection");

        bars.get(1).setName("tip*050Fight!");
        assertTrue(bars.present(true, AUTHORED_PANEL).isEmpty(), "A hidden bar has no Java name to update");

        bars.get(1).setName("Event starting");
        bars.get(2).setName("Ender Dragon");
        final var shown = bars.present(true, AUTHORED_PANEL);
        assertTrue(shown.get(0).added());
        assertFalse(shown.get(1).added());
        assertFalse(shown.get(1).removed());
        assertEquals("Dragon", shown.get(1).previousName());

        bars.get(1).setName("tip*100Go");
        final var hidden = bars.present(true, AUTHORED_PANEL);
        assertEquals(1, hidden.size());
        assertTrue(hidden.getFirst().removed());
    }

}
