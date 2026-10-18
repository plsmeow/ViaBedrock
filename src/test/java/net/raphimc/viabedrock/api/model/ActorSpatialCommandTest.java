/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ActorSpatialCommandTest {

    @Test
    void preservesUnsignedDurationAndRejectsTrailingData() {
        final var command = command(UUID.randomUUID(), UUID.randomUUID(), 19, Long.MIN_VALUE);
        final var buffer = Unpooled.buffer();
        try {
            ActorSpatialCommand.TYPE.write(buffer, command);
            assertEquals(command, ActorSpatialCommand.TYPE.read(buffer));
            buffer.clear();
            ActorSpatialCommand.TYPE.write(buffer, command);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> ActorSpatialCommand.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void registryRetiresSourcesAndRejectsLateCommandsFromAnEarlierLifetime() {
        final var registry = new NativeActorStates();
        final UUID uuid = UUID.randomUUID();
        final UUID first = UUID.randomUUID();
        final UUID replacement = UUID.randomUUID();
        registry.apply(snapshot(uuid, first), null);
        registry.apply(command(uuid, first, 1, 3), null);
        assertNotNull(registry.movement(uuid));
        registry.apply(snapshot(uuid, replacement), null);
        assertNull(registry.movement(uuid));
        registry.apply(command(uuid, first, 2, 3), null);
        assertNull(registry.movement(uuid));
        registry.apply(command(uuid, replacement, 0, 3), null);
        final var current = registry.movement(uuid);
        registry.apply(new NativeActorMessage.Remove(uuid, first, false), null);
        assertSame(current, registry.movement(uuid));
        registry.apply(new NativeActorMessage.Remove(uuid, replacement, false), null);
        assertNull(registry.movement(uuid));
        registry.apply(snapshot(uuid, replacement), null);
        registry.apply(command(uuid, replacement, 0, 3), null);
        registry.clear();
        assertNull(registry.movement(uuid));
    }

    private static ActorSpatialCommand command(final UUID uuid, final UUID lifetime, final long revision, final long duration) {
        return new ActorSpatialCommand(ActorSpatialCommand.Action.MOVE, 7, uuid, lifetime, false, revision, new Position3f(1.25F, -2.5F, 3.75F),
                (short) 0xFF, duration, true, false, false, .375F);
    }

    private static NativeActorMessage.Snapshot snapshot(final UUID uuid, final UUID lifetime) {
        return new NativeActorMessage.Snapshot(uuid, lifetime, false, 7, "minecraft:boat", "", 1F, Set.of(), 0, 0, null, Map.of(), 7L);
    }

}
