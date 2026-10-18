/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class NativeBlockViewTest {

    @Test
    void preservesEveryCellAcrossBitWidthsAndPaletteExpansion() {
        final Random random = new Random(2193);
        for (final int cardinality : new int[]{1, 2, 3, 17, 257, 4096}) {
            final int[] expected = new int[4096];
            for (int index = 0; index < expected.length; index++) {
                expected[index] = index % cardinality + Integer.MIN_VALUE;
            }
            NativeBlockSection section = NativeBlockSection.create(index -> expected[index]);
            for (int step = 0; step < 24; step++) {
                final int cell = random.nextInt(4096);
                final int state = random.nextInt();
                expected[cell] = state;
                final NativeBlockSection old = section;
                section = section.with(cell, state);
                assertNotEquals(old.state(cell), section.state(cell));
                for (int index = 0; index < expected.length; index++) {
                    assertEquals(expected[index], section.state(index));
                }
            }
            final int[] palette = section.palette();
            final long[] data = section.data();
            palette[0] = 0;
            if (data.length > 0) {
                data[0] = 0;
            }
            assertEquals(expected[0], section.state(0));
        }
    }

    @Test
    void mirrorsNegativeCoordinatesChangesUnknownStatesAndDimensionLifecycles() {
        final NativeBlockView view = new NativeBlockView();
        assertNull(view.block(-31, -63, -47));
        view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, 0));
        view.accept(new NativeBlockIdentifiers.Dictionary(0, List.of(
                new NativeBlockIdentifiers.Name(1, "test:native_carrier_a", Map.of("variant", "a"), -1),
                new NativeBlockIdentifiers.Name(2, "test:native_carrier_b", Map.of("variant", "b"), -1))));
        view.accept(new NativeBlockIdentifiers.Section(0, -2, -4, -3, 0, NativeBlockSection.create(index -> 1)));
        final BlockPosition position = new BlockPosition(-31, -63, -47);
        view.accept(new NativeBlockIdentifiers.Update(1, position, 0, 2));
        assertEquals("test:native_carrier_a", view.block(-31, -63, -47));
        view.accept(new NativeBlockIdentifiers.Update(0, position, 0, 2));
        assertEquals("test:native_carrier_b", view.block(-31, -63, -47));
        assertEquals("test:native_carrier_a", view.block(-32, -64, -48));
        view.accept(new NativeBlockIdentifiers.Update(0, position, 0, 3));
        assertNull(view.block(-31, -63, -47));
        assertEquals("minecraft:air", view.block(-31, Integer.MAX_VALUE, -47));
        assertEquals("minecraft:air", view.block(-31, Integer.MIN_VALUE, -47));
        view.accept(new NativeBlockIdentifiers.Forget(0, -2, -3));
        assertEquals("minecraft:air", view.block(-31, -63, -47));
        view.accept(new NativeBlockIdentifiers.Reset(1, 0, 256, 0));
        view.accept(new NativeBlockIdentifiers.Section(0, -2, 0, -3, 0, NativeBlockSection.create(index -> 1)));
        assertEquals("minecraft:air", view.block(-31, 1, -47));
        view.accept(new NativeBlockIdentifiers.Section(1, -2, 0, -3, 0, NativeBlockSection.create(index -> 1)));
        assertNull(view.block(-31, 1, -47));
        view.clear();
        assertFalse(view.ready());
    }

    @Test
    void worldSettingsTravelTogetherAndCannotSurviveWorldReplacementOrDisconnect() {
        final var view = new NativeBlockView();
        assertNull(view.world());
        assertNull(view.baseGameVersion());
        final var buffer = Unpooled.buffer();
        try {
            final var previous = new NativeBlockIdentifiers.Reset(0, -64, 384, 0, "*", 0);
            for (final var reset : List.of(previous,
                    new NativeBlockIdentifiers.Reset(0, -64, 384, 0, "1.21.89", 1),
                    new NativeBlockIdentifiers.Reset(1, 0, 256, 0, "invalid-version", 2),
                    new NativeBlockIdentifiers.Reset(0, -64, 384, 0, "1.21.90-pre+world", Integer.MAX_VALUE))) {
                NativeBlockIdentifiers.TYPE.write(buffer, reset);
                view.accept(NativeBlockIdentifiers.TYPE.read(buffer));
                assertEquals(reset, view.world());
                assertEquals(reset.baseGameVersion(), view.baseGameVersion());
                view.accept(new NativeBlockIdentifiers.Forget(reset.dimension(), 2, 3));
                assertEquals(reset, view.world());
                assertFalse(buffer.isReadable());
                buffer.clear();
            }
            assertEquals(0, previous.generator());
            assertEquals("*", previous.baseGameVersion());
            view.clear();
            assertNull(view.world());
            assertNull(view.baseGameVersion());
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsOlderResetWithoutGenerator() {
        final var buffer = Unpooled.buffer();
        try {
            Types.VAR_INT.writePrimitive(buffer, 5);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            buffer.writeByte(0);
            Types.VAR_INT.writePrimitive(buffer, 0);
            buffer.writeInt(-64).writeInt(384).writeInt(0);
            Types.STRING.write(buffer, "*");
            assertThrows(IllegalArgumentException.class, () -> NativeBlockIdentifiers.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundtripsAllMessagesWithoutConsumingFollowingFields() {
        final var section = NativeBlockSection.create(index -> index * 17 - 4096);
        final List<NativeBlockIdentifiers> messages = List.of(
                new NativeBlockIdentifiers.Reset(0, -64, 384, 0, "1.21.90-pre+world"),
                new NativeBlockIdentifiers.Dictionary(0, List.of(new NativeBlockIdentifiers.Name(Integer.MIN_VALUE, "test:custom", Map.of("test:mode", "mixed_α"), 1234))),
                new NativeBlockIdentifiers.Section(0, -5, -4, 7, 1, section),
                new NativeBlockIdentifiers.Update(0, new BlockPosition(-79, -62, 115), 1, Integer.MAX_VALUE),
                new NativeBlockIdentifiers.Forget(0, -5, 7));
        for (final var expected : messages) {
            final var buffer = Unpooled.buffer();
            try {
                NativeBlockIdentifiers.TYPE.write(buffer, expected);
                buffer.writeInt(0x78563412);
                final var actual = NativeBlockIdentifiers.TYPE.read(buffer);
                if (expected instanceof NativeBlockIdentifiers.Section left) {
                    final var right = (NativeBlockIdentifiers.Section) actual;
                    assertEquals(left.chunkX(), right.chunkX());
                    assertEquals(left.sectionY(), right.sectionY());
                    assertEquals(left.chunkZ(), right.chunkZ());
                    assertEquals(left.layer(), right.layer());
                    assertArrayEquals(left.blocks().palette(), right.blocks().palette());
                    assertArrayEquals(left.blocks().data(), right.blocks().data());
                } else {
                    assertEquals(expected, actual);
                }
                assertEquals(0x78563412, buffer.readInt());
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void keepsLayersAndSameNamedStatesIndependentAcrossSnapshotsAndChanges() {
        final var view = new NativeBlockView();
        final var primary = new NativeBlockIdentifiers.Name(-17, "test:state", Map.of("variant", "primary"), -1);
        final var extra = new NativeBlockIdentifiers.Name(41, "test:state", Map.of("variant", "extra", "liquid_depth", "0"), -1);
        final var changed = new NativeBlockIdentifiers.Name(43, "test:state", Map.of("variant", "changed"), -1);
        final var position = new BlockPosition(-31, -63, -47);
        view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, Integer.MIN_VALUE));
        view.accept(new NativeBlockIdentifiers.Dictionary(0, List.of(primary, extra, changed)));
        view.accept(new NativeBlockIdentifiers.Section(0, -2, -4, -3, 0, NativeBlockSection.create(index -> -17)));
        assertEquals(Integer.MIN_VALUE, view.state(-31, -63, -47, 1).state());
        // An extra-layer update also works when its all-air section has no explicit palette yet.
        view.accept(new NativeBlockIdentifiers.Update(0, position, 1, 41));
        assertEquals(primary, view.state(-31, -63, -47, 0));
        assertEquals(extra, view.state(-31, -63, -47, 1));
        assertEquals(Integer.MIN_VALUE, view.state(-32, -64, -48, 1).state());
        view.accept(new NativeBlockIdentifiers.Section(0, -2, -4, -3, 1, NativeBlockSection.create(index -> 41)));
        view.accept(new NativeBlockIdentifiers.Update(0, position, 0, 43));
        assertEquals(changed, view.state(-31, -63, -47, 0));
        assertEquals(extra, view.state(-31, -63, -47, 1));
        assertEquals(primary.identifier(), view.block(-31, -63, -47));
        view.accept(new NativeBlockIdentifiers.Update(1, position, 1, 43));
        assertEquals(extra, view.state(-31, -63, -47, 1));
        view.accept(new NativeBlockIdentifiers.Forget(0, -2, -3));
        for (int layer = 0; layer < 2; layer++) {
            assertEquals(Integer.MIN_VALUE, view.state(-31, -63, -47, layer).state());
        }
        view.accept(new NativeBlockIdentifiers.Reset(1, -64, 384, 19));
        view.accept(new NativeBlockIdentifiers.Section(1, -2, -4, -3, 1, NativeBlockSection.create(index -> 41)));
        assertNull(view.state(-31, -63, -47, 1));
        assertEquals(19, view.state(-31, -63, -47, 0).state());
    }

    @Test
    void selectsTheNativeFluidLayerWithoutInferringFromTheJavaCarrier() {
        final var view = new NativeBlockView();
        final var position = new BlockPosition(-17, -1, -33);
        final var definitions = List.of(
                new NativeBlockIdentifiers.Name(0, "minecraft:air", Map.of(), -1),
                new NativeBlockIdentifiers.Name(1, "minecraft:bedrock", Map.of(), -1),
                new NativeBlockIdentifiers.Name(2, "minecraft:water", Map.of("liquid_depth", "0"), 100),
                new NativeBlockIdentifiers.Name(3, "minecraft:flowing_water", Map.of("liquid_depth", "5"), 105),
                new NativeBlockIdentifiers.Name(4, "minecraft:lava", Map.of("liquid_depth", "8"), 208),
                new NativeBlockIdentifiers.Name(5, "minecraft:snow_layer", Map.of(), -1),
                new NativeBlockIdentifiers.Name(6, "minecraft:air", Map.of(), -1));
        assertNull(view.fluidJavaId(position.x(), position.y(), position.z()));
        view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, 0));
        view.accept(new NativeBlockIdentifiers.Dictionary(0, definitions));
        view.accept(new NativeBlockIdentifiers.Section(0, -2, -1, -3, 0, NativeBlockSection.create(index -> 0)));
        for (final var primary : definitions) {
            for (final var secondary : definitions) {
                view.accept(new NativeBlockIdentifiers.Update(0, position, 0, primary.state()));
                view.accept(new NativeBlockIdentifiers.Update(0, position, 1, secondary.state()));
                final var selected = secondary.identifier().equals("minecraft:air") ? primary : secondary;
                assertEquals(selected.fluidJavaId(), view.fluidJavaId(position.x(), position.y(), position.z()));
                assertEquals(-1, view.fluidJavaId(position.x(), -65, position.z()));
                assertEquals(-1, view.fluidJavaId(position.x(), 320, position.z()));
                assertEquals(-1, view.fluidJavaId(0, position.y(), 0));
            }
        }
        view.accept(new NativeBlockIdentifiers.Update(0, position, 1, Integer.MIN_VALUE));
        assertNull(view.fluidJavaId(position.x(), position.y(), position.z()));
        view.accept(new NativeBlockIdentifiers.Dictionary(0, List.of(
                new NativeBlockIdentifiers.Name(Integer.MIN_VALUE, "", Map.of(), -1))));
        assertNull(view.fluidJavaId(position.x(), position.y(), position.z()));
        view.accept(new NativeBlockIdentifiers.Forget(0, -2, -3));
        assertEquals(-1, view.fluidJavaId(position.x(), position.y(), position.z()));
        view.clear();
        assertNull(view.fluidJavaId(position.x(), position.y(), position.z()));
    }

    @Test
    void boundsDictionaryBytesAndCopiesStateProperties() {
        final Map<String, String> properties = new HashMap<>();
        for (int index = 0; index < 64; index++) {
            properties.put("€".repeat(250) + index, "€".repeat(256));
        }
        final var name = new NativeBlockIdentifiers.Name(17, "test:block", properties, -1);
        properties.clear();
        assertEquals(64, name.properties().size());
        final var buffer = Unpooled.buffer();
        try {
            final var accepted = new NativeBlockIdentifiers.Dictionary(0, List.of(name, name));
            NativeBlockIdentifiers.TYPE.write(buffer, accepted);
            assertEquals(accepted, NativeBlockIdentifiers.TYPE.read(buffer));
            assertTrue(name.encodedSize() * 3 > NativeBlockIdentifiers.MAX_DICTIONARY_BYTES);
            assertThrows(IllegalArgumentException.class, () -> new NativeBlockIdentifiers.Dictionary(0, List.of(name, name, name)));
            buffer.clear();
            Types.VAR_INT.writePrimitive(buffer, 7);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            buffer.writeByte(4);
            Types.VAR_INT.writePrimitive(buffer, 0);
            Types.VAR_INT.writePrimitive(buffer, 1);
            buffer.writeInt(17);
            Types.STRING.write(buffer, "test:block");
            buffer.writeInt(-1);
            Types.VAR_INT.writePrimitive(buffer, 65);
            assertThrows(IllegalArgumentException.class, () -> NativeBlockIdentifiers.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsInvalidPackedIndexesDimensionsAndUnboundedWireCounts() {
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockSection(new int[0], new long[0]));
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockSection(new int[]{1, 2}, new long[0]));
        final long[] invalid = new long[128];
        invalid[0] = 3;
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockSection(new int[]{1, 2, 3}, invalid));
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockIdentifiers.Reset(0, -63, 384, 0));
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockIdentifiers.Reset(0, -64, 4097, 0));
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockIdentifiers.Section(0, 0, 0, 0, 2,
                NativeBlockSection.create(index -> 0)));
        assertThrows(IllegalArgumentException.class, () -> new NativeBlockIdentifiers.Update(0, new BlockPosition(0, 0, 0), -1, 0));
        final var buffer = Unpooled.buffer();
        try {
            Types.VAR_INT.writePrimitive(buffer, 7);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION + 1);
            assertThrows(IllegalArgumentException.class, () -> NativeBlockIdentifiers.TYPE.read(buffer));
            buffer.clear();
            Types.VAR_INT.writePrimitive(buffer, 7);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            buffer.writeByte(1);
            Types.VAR_INT.writePrimitive(buffer, 0);
            buffer.writeInt(0).writeInt(0).writeInt(0).writeByte(0);
            Types.VAR_INT.writePrimitive(buffer, 4097);
            assertThrows(IllegalArgumentException.class, () -> NativeBlockIdentifiers.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
