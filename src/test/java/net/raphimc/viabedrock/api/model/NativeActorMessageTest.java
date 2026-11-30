/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NativeActorMessageTest {

    @Test
    void colorCodecRetainsUnsignedIndicesAndPreservesOlderStateBytes() {
        for (final int primary : new int[]{0, 15, 128, 255}) {
            final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 91,
                    "minecraft:cat", "", .4F, Set.of(ActorFlags.BABY), 0, 0, null, Map.of(), -7L, 0L,
                    Map.of(ActorDataIds.SKIN_ID, 3), new NativeActorMessage.Colors(primary, 255 - primary));
            final var bytes = Unpooled.buffer();
            try {
                NativeActorMessage.COLOR_TYPE.write(bytes, snapshot);
                assertEquals(snapshot, NativeActorMessage.COLOR_TYPE.read(bytes));
                final int size = bytes.writerIndex();
                for (final int length : new int[]{size - 2, size - 1}) {
                    final var truncated = bytes.copy(0, length);
                    try {
                        assertThrows(RuntimeException.class, () -> NativeActorMessage.COLOR_TYPE.read(truncated));
                    } finally {
                        truncated.release();
                    }
                }
                for (final var legacy : List.of(NativeActorMessage.TYPE, NativeActorMessage.CURRENT_TYPE,
                        NativeActorMessage.QUERY_TYPE, NativeActorMessage.METADATA_TYPE)) {
                    bytes.clear();
                    legacy.write(bytes, snapshot);
                    final var previous = (NativeActorMessage.Snapshot) legacy.read(bytes);
                    assertNull(previous.colors());
                    final var original = bytes.copy(0, bytes.writerIndex());
                    try {
                        bytes.clear();
                        legacy.write(bytes, previous);
                        assertEquals(original, bytes);
                    } finally {
                        original.release();
                    }
                    bytes.clear();
                    assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.COLOR_TYPE.write(bytes, previous));
                    assertEquals(0, bytes.writerIndex());
                }
            } finally {
                bytes.release();
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new NativeActorMessage.Colors(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new NativeActorMessage.Colors(0, 256));
    }

    @Test
    void dataCodecRetainsByteShortLongAndFloatActorDataAndRejectsSnapshotsWithoutIt() {
        final var colors = new NativeActorMessage.Colors(0, 0);
        final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 91,
                "minecraft:wither", "", 1F, Set.of(), 0, 0, null, Map.of(), -7L, 0L, Map.of(), colors,
                Map.of(ActorDataIds.AERIAL_ATTACK, (short) -2, ActorDataIds.OWNER, -1L, ActorDataIds.SITTING_AMOUNT, Float.NaN,
                        ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION, (byte) 1));
        final var bytes = Unpooled.buffer();
        try {
            NativeActorMessage.DATA_TYPE.write(bytes, snapshot);
            final var decoded = (NativeActorMessage.Snapshot) NativeActorMessage.DATA_TYPE.read(bytes);
            assertEquals((short) -2, decoded.numericMetadata().get(ActorDataIds.AERIAL_ATTACK));
            assertEquals(-1L, decoded.numericMetadata().get(ActorDataIds.OWNER));
            assertTrue(Float.isNaN((Float) decoded.numericMetadata().get(ActorDataIds.SITTING_AMOUNT)));
            assertEquals((byte) 1, decoded.numericMetadata().get(ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION));
            bytes.clear();
            NativeActorMessage.COLOR_TYPE.write(bytes, snapshot);
            final var older = (NativeActorMessage.Snapshot) NativeActorMessage.COLOR_TYPE.read(bytes);
            assertNull(older.numericMetadata());
            bytes.clear();
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.DATA_TYPE.write(bytes, older));
        } finally {
            bytes.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                false, 1, "", "", 1F, Set.of(), 0, 0, null, Map.of(), 0L, 0L, Map.of(), colors, Map.of(ActorDataIds.OWNER, 1)));
    }

    @Test
    void metadataCodecRetainsRawIntegersAndLegacyAvailabilityWithoutChangingLegacyBytes() {
        final Map<ActorDataIds, Integer> metadata = new HashMap<>(Map.of(ActorDataIds.SKIN_ID, Integer.MIN_VALUE,
                ActorDataIds.TRADE_TIER, Integer.MAX_VALUE, ActorDataIds.VARIANT, 17));
        final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 91,
                "minecraft:villager_v2", "", 1F, Set.of(), 17, 0, null, Map.of(), -7L, 0L, metadata);
        metadata.clear();
        final var bytes = Unpooled.buffer();
        try {
            NativeActorMessage.METADATA_TYPE.write(bytes, snapshot);
            final var decoded = (NativeActorMessage.Snapshot) NativeActorMessage.METADATA_TYPE.read(bytes);
            assertEquals(snapshot, decoded);
            assertThrows(UnsupportedOperationException.class, () -> decoded.integerMetadata().clear());
            final byte[] encoded = new byte[bytes.writerIndex()];
            bytes.getBytes(0, encoded);
            for (int length = 0; length < encoded.length; length++) {
                final var truncated = Unpooled.wrappedBuffer(encoded, 0, length);
                try {
                    assertThrows(RuntimeException.class, () -> NativeActorMessage.METADATA_TYPE.read(truncated));
                } finally {
                    truncated.release();
                }
            }
            for (final var legacy : List.of(NativeActorMessage.TYPE, NativeActorMessage.CURRENT_TYPE, NativeActorMessage.QUERY_TYPE)) {
                bytes.clear();
                legacy.write(bytes, snapshot);
                final var old = (NativeActorMessage.Snapshot) legacy.read(bytes);
                assertNull(old.integerMetadata());
                final var original = bytes.copy(0, bytes.writerIndex());
                try {
                    bytes.clear();
                    legacy.write(bytes, old);
                    assertEquals(original, bytes);
                } finally {
                    original.release();
                }
                bytes.clear();
                assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.METADATA_TYPE.write(bytes, old));
                assertEquals(0, bytes.writerIndex());
            }
        } finally {
            bytes.release();
        }
    }

    @Test
    void rejectsInvalidIntegerMetadataEntriesAndKeepsRemovalRevisionSpecific() {
        final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 7,
                "minecraft:villager_v2", "", 1F, Set.of(), 0, 0, null, Map.of(), 7L, 0L, Map.of());
        final var buffer = Unpooled.buffer();
        try {
            NativeActorMessage.QUERY_TYPE.write(buffer, snapshot);
            final int start = buffer.writerIndex();
            buffer.clear();
            NativeActorMessage.METADATA_TYPE.write(buffer, snapshot);
            final byte[] valid = new byte[buffer.writerIndex()];
            buffer.getBytes(0, valid);
            for (int count : new int[]{-1, ActorDataIds.values().length + 1}) {
                buffer.clear().writeBytes(valid, 0, start);
                Types.VAR_INT.writePrimitive(buffer, count);
                assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.METADATA_TYPE.read(buffer));
            }
            buffer.clear().writeBytes(valid, 0, start);
            Types.VAR_INT.writePrimitive(buffer, 1);
            Types.VAR_INT.writePrimitive(buffer, -1);
            buffer.writeInt(3);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.METADATA_TYPE.read(buffer));
            buffer.clear().writeBytes(valid, 0, start);
            Types.VAR_INT.writePrimitive(buffer, 2);
            for (int i = 0; i < 2; i++) {
                Types.VAR_INT.writePrimitive(buffer, ActorDataIds.SKIN_ID.getValue());
                buffer.writeInt(i);
            }
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.METADATA_TYPE.read(buffer));
            buffer.clear().writeBytes(valid).writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.METADATA_TYPE.read(buffer));
            final var remove = new NativeActorMessage.Remove(snapshot.uuid(), snapshot.lifetime(), false);
            for (final String channel : NativeActorMessage.CHANNELS) {
                buffer.clear();
                final var codec = NativeActorMessage.type(channel);
                codec.write(buffer, remove);
                assertEquals(remove, codec.read(buffer));
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void selectsAndWithdrawsEveryStateRevisionWithoutLosingIdentityEligibility() {
        final var registered = new HashSet<String>();
        assertNull(NativeActorMessage.preferredChannel(registered::contains));
        assertFalse(NativeActorMessage.hasIdentityChannel(registered::contains));
        for (final String channel : NativeActorMessage.CHANNELS.reversed()) {
            registered.add(channel);
            assertEquals(channel, NativeActorMessage.preferredChannel(registered::contains));
            assertTrue(NativeActorMessage.hasStateChannel(registered::contains));
            assertEquals(!channel.equals(NativeActorMessage.CHANNEL), NativeActorMessage.hasIdentityChannel(registered::contains));
        }
        for (final String channel : NativeActorMessage.CHANNELS) {
            assertEquals(channel, NativeActorMessage.preferredChannel(registered::contains));
            registered.remove(channel);
        }
        assertFalse(NativeActorMessage.hasStateChannel(registered::contains));
        assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.type("unknown"));
    }

    @Test
    void queryCodecPreservesSignedTargetMetadataAndBothLegacyRepresentations() {
        for (long target : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
            final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 91,
                    "minecraft:guardian", "", 1F, Set.of(), 0, 0, null, Map.of(), -7L, target);
            final var encoded = Unpooled.buffer();
            try {
                NativeActorMessage.QUERY_TYPE.write(encoded, snapshot);
                assertEquals(snapshot, NativeActorMessage.QUERY_TYPE.read(encoded));
                final byte[] bytes = new byte[encoded.writerIndex()];
                encoded.getBytes(0, bytes);
                for (int length = 0; length < bytes.length; length++) {
                    final var truncated = Unpooled.wrappedBuffer(bytes, 0, length);
                    try {
                        assertThrows(RuntimeException.class, () -> NativeActorMessage.QUERY_TYPE.read(truncated));
                    } finally {
                        truncated.release();
                    }
                }
                for (var legacy : List.of(NativeActorMessage.TYPE, NativeActorMessage.CURRENT_TYPE)) {
                    encoded.clear();
                    legacy.write(encoded, snapshot);
                    final var decoded = (NativeActorMessage.Snapshot) legacy.read(encoded);
                    assertNull(decoded.targetId());
                    assertEquals(snapshot.runtimeId(), decoded.runtimeId());
                    assertEquals(legacy == NativeActorMessage.TYPE ? null : snapshot.uniqueId(), decoded.uniqueId());
                    encoded.clear();
                    legacy.write(encoded, decoded);
                    final var expected = Unpooled.buffer();
                    try {
                        legacy.write(expected, snapshot);
                        assertEquals(expected, encoded);
                    } finally {
                        expected.release();
                    }
                }
                encoded.clear();
                final var identityOnly = new NativeActorMessage.Snapshot(snapshot.uuid(), snapshot.lifetime(), false, 91,
                        snapshot.identifier(), "", 1F, Set.of(), 0, 0, null, Map.of(), -7L);
                assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.QUERY_TYPE.write(encoded, identityOnly));
                assertEquals(0, encoded.writerIndex());
                final var remove = new NativeActorMessage.Remove(snapshot.uuid(), snapshot.lifetime(), false);
                NativeActorMessage.QUERY_TYPE.write(encoded, remove);
                assertEquals(remove, NativeActorMessage.QUERY_TYPE.read(encoded));
            } finally {
                encoded.release();
            }
        }
    }

    @Test
    void currentCodecCarriesSignedUniqueIdentityWithoutChangingLegacyBytes() {
        final var legacy = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 91,
                "minecraft:player", "", 1F, Set.of(), 0, 0, null, Map.of());
        for (long uniqueId : new long[]{Long.MIN_VALUE, -1, 0, Long.MAX_VALUE}) {
            final var current = new NativeActorMessage.Snapshot(legacy.uuid(), legacy.lifetime(), false, 91,
                    legacy.identifier(), legacy.name(), legacy.scale(), legacy.flags(), 0, 0, null, Map.of(), uniqueId);
            final var oldBytes = Unpooled.buffer();
            final var downgraded = Unpooled.buffer();
            final var newBytes = Unpooled.buffer();
            try {
                NativeActorMessage.TYPE.write(oldBytes, legacy);
                NativeActorMessage.TYPE.write(downgraded, current);
                assertEquals(oldBytes, downgraded);
                assertNull(((NativeActorMessage.Snapshot) NativeActorMessage.TYPE.read(downgraded)).uniqueId());
                NativeActorMessage.CURRENT_TYPE.write(newBytes, current);
                assertEquals(oldBytes.writerIndex() + Long.BYTES, newBytes.writerIndex());
                assertEquals(current, NativeActorMessage.CURRENT_TYPE.read(newBytes));
                newBytes.readerIndex(0);
                assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(newBytes));
                oldBytes.readerIndex(0);
                assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.CURRENT_TYPE.read(oldBytes));
            } finally {
                oldBytes.release();
                downgraded.release();
                newBytes.release();
            }
        }
        final var buffer = Unpooled.buffer();
        try {
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.CURRENT_TYPE.write(buffer, legacy));
            buffer.clear();
            final var remove = new NativeActorMessage.Remove(legacy.uuid(), legacy.lifetime(), false);
            NativeActorMessage.CURRENT_TYPE.write(buffer, remove);
            assertEquals(remove, NativeActorMessage.CURRENT_TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void retainsAllInputTypesIdentityAndOptionalColorWithoutCoercion() {
        final Map<String, Object> properties = new HashMap<>(Map.of(
                "enum", "MixedCase", "bool", true, "int", Integer.MIN_VALUE, "long", Long.MIN_VALUE,
                "float", -0F, "double", .125D));
        final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), true,
                Long.MIN_VALUE, "fixture:player", "§aDinnerbone", -2F, Set.of(ActorFlags.CHARGING, ActorFlags.USINGITEM),
                -17, 43, 0x89ABCDEF, properties);
        properties.clear();
        final var decoded = (NativeActorMessage.Snapshot) roundTrip(snapshot);
        assertEquals(snapshot, decoded);
        assertInstanceOf(Float.class, decoded.properties().get("float"));
        assertEquals(Float.floatToRawIntBits(-0F), Float.floatToRawIntBits((Float) decoded.properties().get("float")));
        assertThrows(UnsupportedOperationException.class, () -> decoded.properties().clear());
        assertThrows(UnsupportedOperationException.class, () -> decoded.flags().clear());
        final var absent = new NativeActorMessage.Snapshot(snapshot.uuid(), snapshot.lifetime(), false, 2,
                "fixture:actor", "", 0F, Set.of(), 0, 0, null, Map.of());
        assertEquals(absent, roundTrip(absent));
        assertEquals(new NativeActorMessage.Remove(snapshot.uuid(), snapshot.lifetime(), true),
                roundTrip(new NativeActorMessage.Remove(snapshot.uuid(), snapshot.lifetime(), true)));
    }

    @Test
    void rejectsUnknownKindsVersionsTruncationAndTrailingData() {
        final var buffer = Unpooled.buffer();
        try {
            NativeActorMessage.TYPE.write(buffer, new NativeActorMessage.Remove(UUID.randomUUID(), UUID.randomUUID(), false));
            final byte[] valid = new byte[buffer.readableBytes()];
            buffer.getBytes(0, valid);
            buffer.setByte(0, 3);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(buffer));
            buffer.clear().writeBytes(valid).setByte(1, 0);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(buffer));
            buffer.clear().writeBytes(valid).setByte(3, 99);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(buffer));
            buffer.clear().writeBytes(valid).writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(buffer));
            buffer.clear().writeBytes(valid).writerIndex(valid.length - 1);
            assertThrows(IndexOutOfBoundsException.class, () -> NativeActorMessage.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsDuplicatePropertiesAndUnknownPropertyTypes() {
        final var buffer = Unpooled.buffer();
        try {
            final var snapshot = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 1,
                    "fixture:actor", "", 1F, Set.of(), 0, 0, null, Map.of());
            for (int tag : new int[]{2, 99}) {
                buffer.clear();
                NativeActorMessage.TYPE.write(buffer, snapshot);
                buffer.writerIndex(buffer.writerIndex() - 1);
                Types.VAR_INT.writePrimitive(buffer, 2);
                for (int i = 0; i < 2; i++) {
                    Types.STRING.write(buffer, "property");
                    buffer.writeByte(tag).writeInt(i);
                }
                assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(buffer));
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void boundsPropertyCountsBytesAndMutableValues() {
        final var buffer = Unpooled.buffer();
        try {
            final Map<String, Object> properties = new HashMap<>();
            for (int i = 0; i <= NativeActorMessage.MAX_PROPERTIES; i++) {
                properties.put("key" + i, 1);
            }
            final var tooMany = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 1,
                    "fixture:actor", "", 1F, Set.of(), 0, 0, null, properties);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.write(buffer, tooMany));
            properties.clear();
            for (int i = 0; i < 300; i++) {
                properties.put("key" + i, "x".repeat(4096));
            }
            final var tooLarge = new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 1,
                    "fixture:actor", "", 1F, Set.of(), 0, 0, null, properties);
            buffer.clear();
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.write(buffer, tooLarge));
            buffer.clear().writeZero(NativeActorMessage.MAX_PAYLOAD_BYTES + 1);
            assertThrows(IllegalArgumentException.class, () -> NativeActorMessage.TYPE.read(buffer));
            assertThrows(IllegalArgumentException.class, () -> new NativeActorMessage.Snapshot(UUID.randomUUID(), UUID.randomUUID(), false, 1,
                    "fixture:actor", "", 1F, Set.of(), 0, 0, null, Map.of("mutable", new int[]{1})));
        } finally {
            buffer.release();
        }
    }

    private static NativeActorMessage roundTrip(final NativeActorMessage message) {
        final var buffer = Unpooled.buffer();
        try {
            NativeActorMessage.TYPE.write(buffer, message);
            return NativeActorMessage.TYPE.read(buffer);
        } finally {
            buffer.release();
        }
    }

}
