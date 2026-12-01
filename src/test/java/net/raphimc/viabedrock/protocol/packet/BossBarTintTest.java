/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.raphimc.viabedrock.api.model.NativeBossBarTints;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class BossBarTintTest {

    @Test
    void tintsReproduceTheNativeDragonAndWitherBars() {
        // The native gray bar's top row is 236; the 1.26.60.5 client drew (236, 0, 236) and (94, 47, 142).
        assertEquals(0xFF00FF, HudPackets.nativeBossBarTint(5));
        assertEquals(0x663399, HudPackets.nativeBossBarTint(6));
        assertEquals(0xF38BAA, HudPackets.nativeBossBarTint(0));
        assertEquals(0xFF00FF, HudPackets.nativeBossBarTint(42));
    }

    @Test
    void payloadKeepsEachBarTintByJavaId() {
        final NativeBossBarTints tints = new NativeBossBarTints(List.of(
                new NativeBossBarTints.Bar(new UUID(1, 2), 0xFF00FF),
                new NativeBossBarTints.Bar(new UUID(3, 4), 0x663399)));
        final ByteBuf buffer = Unpooled.buffer();
        NativeBossBarTints.TYPE.write(buffer, tints);
        assertEquals(tints, NativeBossBarTints.TYPE.read(buffer));
    }

    @Test
    void payloadRejectsAnAlphaChannel() {
        assertThrows(IllegalArgumentException.class, () -> new NativeBossBarTints.Bar(new UUID(1, 2), 0xFF000000));
    }

}
