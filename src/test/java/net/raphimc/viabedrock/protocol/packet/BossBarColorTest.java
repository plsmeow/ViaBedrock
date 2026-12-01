/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class BossBarColorTest {

    private static final int JAVA_PINK = 0;
    private static final int JAVA_PURPLE = 5;
    private static final int JAVA_WHITE = 6;

    @Test
    void bedrockPurpleDrawsMagentaLikeTheJavaPinkBar() {
        // BDS 1.26.66.1 sends color 5 for the Ender Dragon; the 1.26.60.5 client draws it (236, 0, 236).
        assertEquals(JAVA_PINK, HudPackets.javaBossBarColor(5));
    }

    @Test
    void rebeccaPurpleKeepsVioletInsteadOfFallingBackToPink() {
        // BDS sends color 6 for the Wither; the native client draws it (94, 47, 142).
        assertEquals(JAVA_PURPLE, HudPackets.javaBossBarColor(6));
    }

    @Test
    void whiteAndUnknownColorsFollowTheNativeMap() {
        assertEquals(JAVA_WHITE, HudPackets.javaBossBarColor(7));
        assertEquals(JAVA_PINK, HudPackets.javaBossBarColor(42));
    }

}
