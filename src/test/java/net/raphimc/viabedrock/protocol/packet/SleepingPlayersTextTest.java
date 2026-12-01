/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SleepingPlayersTextTest {

    @Test
    void aLonePlayerSkipsTheNightEvenWhenSleepingIsNotPossible() {
        assertEquals("multiplayer.playersSkippingNight", WorldEffectPackets.sleepingPlayersKey(0, 1, false));
        assertEquals("multiplayer.playersSkippingNight", WorldEffectPackets.sleepingPlayersKey(1, 1, true));
    }

    @Test
    void sharedWorldsReportBlockedSleepThenProgressThenSkipping() {
        assertEquals("multiplayer.playersSleepingNotPossible", WorldEffectPackets.sleepingPlayersKey(1, 3, false));
        assertEquals("multiplayer.playersSleeping", WorldEffectPackets.sleepingPlayersKey(1, 3, true));
        assertEquals("multiplayer.playersSkippingNight", WorldEffectPackets.sleepingPlayersKey(3, 3, true));
    }

}
