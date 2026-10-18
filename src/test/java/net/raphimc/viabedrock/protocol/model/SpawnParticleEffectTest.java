/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.google.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SpawnParticleEffectTest {

    @Test
    void readsNativeFieldOrderAndPreservesTypedNestedVariables() {
        // Native serializer, with supplied primitive-stream and authored JSON boundaries.
        final byte[] wire = HexFormat.of().parseHex(
                "ffffffffffffffffffff010040f6c200008342000029420b746573743a65666665637401785b7b226e616d65223a227661726961626c652e74657374222c2276616c7565223a7b2274797065223a226d656d6265725f6172726179222c2276616c7565223a5b7b226e616d65223a2278222c2276616c7565223a7b2274797065223a22666c6f6174222c2276616c7565223a2d332e32357d7d5d7d7d5d");
        final ByteBuf input = Unpooled.wrappedBuffer(wire);
        final ByteBuf output = Unpooled.buffer();
        try {
            final var effect = SpawnParticleEffect.TYPE.read(input);
            assertEquals(255, effect.dimension());
            assertEquals(Long.MIN_VALUE, effect.actorUniqueId());
            assertEquals(new Position3f(-123.125F, 65.5F, 42.25F), effect.position());
            final var value = JsonParser.parseString(effect.molangVariables()).getAsJsonArray().get(0)
                    .getAsJsonObject().getAsJsonObject("value").getAsJsonArray("value").get(0)
                    .getAsJsonObject().getAsJsonObject("value");
            assertEquals(-3.25F, value.get("value").getAsFloat());
            assertEquals(0, input.readableBytes());
            SpawnParticleEffect.TYPE.write(output, effect);
            assertEquals(HexFormat.of().formatHex(wire), ByteBufUtil.hexDump(output));
        } finally {
            input.release();
            output.release();
        }
    }

    @Test
    void keepsAbsentAndPresentEmptyVariablesSeparate() {
        for (final String variables : new String[]{null, "", "[]"}) {
            for (final long actor : new long[]{-1, 0, 7, Long.MIN_VALUE, Long.MAX_VALUE}) {
                final var expected = new SpawnParticleEffect(2, actor, new Position3f(0.125F, -2.25F, 3.5F), "", variables);
                final ByteBuf buffer = Unpooled.buffer();
                try {
                    SpawnParticleEffect.TYPE.write(buffer, expected);
                    buffer.writeIntLE(0x78563412);
                    assertEquals(expected, SpawnParticleEffect.TYPE.read(buffer));
                    assertEquals(0x78563412, buffer.readIntLE());
                    assertEquals(0, buffer.readableBytes());
                } finally {
                    buffer.release();
                }
            }
        }
    }

    @Test
    void resolvesAttachedOffsetsWithoutMovingWorldEffects() {
        final Position3f offset = new Position3f(-3.25F, 7.5F, 13.125F);
        final var world = new SpawnParticleEffect(0, -1, offset, "", null);
        final var attached = new SpawnParticleEffect(0, 7, offset, "", null);
        assertEquals(offset, world.resolvePosition(null));
        assertEquals(offset, world.resolvePosition(new Position3f(100, 65, -200)));
        assertNull(attached.resolvePosition(null));
        assertEquals(new Position3f(96.75F, 72.5F, -186.875F), attached.resolvePosition(new Position3f(100, 65, -200)));
        assertEquals(new Position3f(33554428F, 7.5F, 13.125F),
                attached.resolvePosition(new Position3f(33554432F, 0, 0)));
    }

}
