/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NativeActorPickingMessageTest {

    @Test
    void roundTripsMultipartSnapshotsEmptyFallbackAndLifetimeRemoval() {
        final UUID owner = UUID.randomUUID();
        final UUID lifetime = UUID.randomUUID();
        final var parts = List.of(new NativeActorPickingMessage.Part(UUID.randomUUID(), 1F, 2F, .25F),
                new NativeActorPickingMessage.Part(UUID.randomUUID(), 0F, 0F, 2F));
        for (var message : List.of(new NativeActorPickingMessage.Snapshot(owner, lifetime, 0F, parts),
                new NativeActorPickingMessage.Snapshot(owner, lifetime, .1F, List.of(
                        new NativeActorPickingMessage.Part(UUID.randomUUID(), .7F, 2.175F, .7F))),
                new NativeActorPickingMessage.Snapshot(owner, lifetime, 0F, List.of()), new NativeActorPickingMessage.Remove(owner, lifetime))) {
            final var buffer = Unpooled.buffer();
            try {
                NativeActorPickingMessage.TYPE.write(buffer, message);
                assertEquals(message, NativeActorPickingMessage.TYPE.read(buffer));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void rejectsNonfiniteDimensionsDuplicatePartsAndOwnerAlias() {
        final UUID owner = UUID.randomUUID();
        final UUID lifetime = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Part(UUID.randomUUID(), Float.NaN, 1F, 1F));
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Part(UUID.randomUUID(), 1F, -1F, 1F));
        final var part = new NativeActorPickingMessage.Part(UUID.randomUUID(), 1F, 2F, 1F);
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Snapshot(owner, lifetime, Float.NaN, List.of(part)));
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Snapshot(owner, lifetime, .6F, List.of(part)));
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Snapshot(owner, lifetime, 0F, List.of(part, part)));
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Snapshot(owner, lifetime, 0F,
                List.of(new NativeActorPickingMessage.Part(owner, 1F, 2F, 1F))));
        assertThrows(IllegalArgumentException.class, () -> new NativeActorPickingMessage.Snapshot(owner, lifetime, 0F,
                Collections.nCopies(NativeActorHitboxes.MAX_BOXES + 1, part)));
    }

    @Test
    void rejectsTruncatedTrailingAndWrongVersionData() {
        final var source = Unpooled.buffer();
        try {
            NativeActorPickingMessage.TYPE.write(source, new NativeActorPickingMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), 0F,
                    List.of(new NativeActorPickingMessage.Part(UUID.randomUUID(), 1F, 2F, 1F))));
            for (int length = 0; length < source.readableBytes(); length++) {
                final var truncated = source.copy(0, length);
                try {
                    assertThrows(RuntimeException.class, () -> NativeActorPickingMessage.TYPE.read(truncated));
                } finally {
                    truncated.release();
                }
            }
            source.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeActorPickingMessage.TYPE.read(source));
            source.readerIndex(0);
            source.setByte(0, 1);
            assertThrows(IllegalArgumentException.class, () -> NativeActorPickingMessage.TYPE.read(source));
            source.readerIndex(0);
            source.setByte(0, 2);
            source.setByte(1, 0);
            assertThrows(IllegalArgumentException.class, () -> NativeActorPickingMessage.TYPE.read(source));
        } finally {
            source.release();
        }
    }

}
