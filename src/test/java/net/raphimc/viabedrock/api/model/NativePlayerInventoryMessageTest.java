/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.data.MappingData;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.type.types.item.ItemType1_20_5;
import com.viaversion.viaversion.api.type.types.item.StructuredDataType;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.util.GsonUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.resourcepack.ui.PlayerInventoryUi;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativePlayerInventoryMessageTest {

    private static NativePlayerInventoryMessage message() {
        final var state = new PlayerInventoryUi.State(false, false, 2, 0, 5, 2, true, "oak", "Recipes", "Crafting",
                List.of(1, 0, 0, 0), List.of(), "", -1);
        return new NativePlayerInventoryMessage(1, 0, 1L << 40, 0, 1L << 48,
                GsonUtil.getGson().toJson(state), Map.of());
    }

    @Test
    void compressedSnapshotsRetainPendingOpeningAndRejectTrailingOrTruncatedFrames() {
        final var value = message();
        final var wire = Unpooled.buffer();
        try {
            NativePlayerInventoryMessage.TYPE.write(wire, value);
            final byte[] encoded = new byte[wire.readableBytes()];
            wire.getBytes(0, encoded);
            final var decoded = NativePlayerInventoryMessage.TYPE.read(wire);
            assertEquals(value, decoded);
            assertFalse(wire.isReadable());
            assertTrue(encoded.length < value.snapshot().length());
            for (final int size : new int[]{1, encoded.length / 2, encoded.length - 1}) {
                final var truncated = Unpooled.wrappedBuffer(encoded, 0, size);
                try {
                    assertThrows(RuntimeException.class, () -> NativePlayerInventoryMessage.TYPE.read(truncated));
                } finally {
                    truncated.release();
                }
            }
            final var trailing = Unpooled.buffer();
            try {
                trailing.writeBytes(encoded).writeByte(0);
                assertThrows(IllegalArgumentException.class, () -> NativePlayerInventoryMessage.TYPE.read(trailing));
            } finally {
                trailing.release();
            }
            final var oversized = Unpooled.buffer();
            try {
                Types.VAR_INT.writePrimitive(oversized, 1);
                Types.VAR_INT.writePrimitive(oversized, 2225);
                Types.VAR_INT.writePrimitive(oversized, NativePlayerInventoryMessage.MAX_STATE_BYTES + 1);
                assertThrows(IllegalArgumentException.class, () -> NativePlayerInventoryMessage.TYPE.read(oversized));
            } finally {
                oversized.release();
            }
        } finally {
            wire.release();
        }
    }

    @Test
    void compressedPreviewsRetainComponentDataWithoutSharingMutableStacks() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
        final var serializers = mock(FullMappings.class);
        when(serializers.mappedSize()).thenReturn(1);
        when(serializers.mappedId(anyString())).thenReturn(0);
        final var mappings = mock(MappingData.class);
        when(mappings.getDataComponentSerializerMappings()).thenReturn(serializers);
        final var protocol = mock(Protocol.class);
        when(protocol.getMappingData()).thenReturn(mappings);
        final var components = new StructuredDataType();
        components.filler(protocol).add(StructuredDataKey.CUSTOM_DATA);
        final var codec = NativePlayerInventoryMessage.codec(() -> new ItemType1_20_5(components));
        final var tag = new CompoundTag();
        tag.putInt("variant", 17);
        final var stack = new StructuredItem(320, 255, new StructuredDataContainer(new StructuredData<?>[]{
                StructuredData.of(StructuredDataKey.CUSTOM_DATA, tag, 0)}));
        final var source = message();
        final var previous = source.state();
        final var state = new PlayerInventoryUi.State(false, false, 2, 0, 5, 2, true, "oak", "Recipes", "Crafting",
                previous.categoryCounts(), List.of(new PlayerInventoryUi.Cell(0, -1, -1, 0, 1, 44, false, false, "", Map.of())), "", -1);
        final var output = stack.copy();
        output.setAmount(4);
        final var ingredient = stack.copy();
        ingredient.setAmount(1);
        final var message = new NativePlayerInventoryMessage(1, 0, source.opening(), 2, 1, GsonUtil.getGson().toJson(state),
                Map.of(0, stack), Map.of(0, output, 1, ingredient));
        tag.putInt("variant", 29);
        message.items().get(0).setAmount(1);
        output.setAmount(99);
        message.craftingPreview().get(0).setAmount(99);
        final var wire = Unpooled.buffer();
        try {
            codec.write(wire, message);
            final var decoded = codec.read(wire);
            assertEquals(255, decoded.items().get(0).amount());
            assertEquals(17, decoded.items().get(0).dataContainer().get(StructuredDataKey.CUSTOM_DATA).getInt("variant"));
            assertEquals(4, decoded.craftingPreview().get(0).amount());
            assertEquals(1, decoded.craftingPreview().get(1).amount());
            assertEquals(17, decoded.craftingPreview().get(0).dataContainer().get(StructuredDataKey.CUSTOM_DATA).getInt("variant"));
            assertFalse(wire.isReadable());
        } finally {
            wire.release();
        }
    }

    @Test
    void commandsCannotCrossMenuZeroOpeningsAcknowledgementsOrSnapshotRevisions() {
        final var message = message();
        final var action = new NativePlayerInventoryAction(0, message.opening(), 0, message.revision(), 1,
                NativePlayerInventoryAction.Kind.SEARCH, -1, "birch", null);
        assertTrue(action.belongsTo(message, 0));
        assertFalse(action.belongsTo(message, 1));
        for (final var replacement : List.of(
                new NativePlayerInventoryMessage(1, 0, message.opening() + 1, 0, message.revision(), message.snapshot(), Map.of()),
                new NativePlayerInventoryMessage(1, 0, message.opening(), 1, message.revision(), message.snapshot(), Map.of()),
                new NativePlayerInventoryMessage(1, 0, message.opening(), 0, message.revision() + 1, message.snapshot(), Map.of()))) {
            assertFalse(action.belongsTo(replacement, 0));
        }
        final var wire = Unpooled.buffer();
        try {
            NativePlayerInventoryAction.TYPE.write(wire, action);
            assertEquals(action, NativePlayerInventoryAction.TYPE.read(wire));
            assertFalse(wire.isReadable());
        } finally {
            wire.release();
        }
    }

    @Test
    void hotbarDestroyRoundTripsOnlyPermanentJavaHotbarSlots() {
        for (final int target : List.of(36, 44)) {
            final var action = new NativePlayerInventoryAction(0, 1, 2, 3, 4, NativePlayerInventoryAction.Kind.AUTO_DESTROY, target, "", null);
            final var wire = Unpooled.buffer();
            try {
                NativePlayerInventoryAction.TYPE.write(wire, action);
                assertEquals(action, NativePlayerInventoryAction.TYPE.read(wire));
                assertFalse(wire.isReadable());
            } finally {
                wire.release();
            }
        }
        for (final int target : List.of(-1, 0, 35, 45)) {
            assertThrows(IllegalArgumentException.class, () -> new NativePlayerInventoryAction(0, 1, 2, 3, 4,
                    NativePlayerInventoryAction.Kind.AUTO_DESTROY, target, "", null));
        }
    }

    @Test
    void coercedStateAndCrossFamilyOpeningsCannotBecomePresentations() {
        final var value = message();
        for (final String name : List.of("creative", "leftTab", "query")) {
            final var state = JsonParser.parseString(value.snapshot()).getAsJsonObject();
            state.addProperty(name, name.equals("leftTab") ? "5" : "true");
            if (name.equals("query")) {
                state.addProperty(name, 1);
            }
            assertThrows(IllegalArgumentException.class, () -> new NativePlayerInventoryMessage(1, 0, value.opening(), 0, 1, state.toString(), Map.of()));
        }
        assertThrows(IllegalArgumentException.class, () -> new NativePlayerInventoryMessage(1, 0, 0, 1, 1, value.snapshot(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new NativePlayerInventoryMessage(1, 0, 1, 1, 1, value.snapshot(), Map.of(0, StructuredItem.empty())));
        final var preview = new StructuredItem(1, 4, new StructuredDataContainer());
        for (final var slots : List.of(Map.<Integer, Item>of(0, preview, 5, preview), Map.<Integer, Item>of(1, preview))) {
            assertThrows(IllegalArgumentException.class, () -> new NativePlayerInventoryMessage(1, 0, 1, 1, 1, value.snapshot(), Map.of(), slots));
        }
        assertThrows(IllegalArgumentException.class, () -> new NativePlayerInventoryMessage(1, 0, 1, 0, 1, value.snapshot(), Map.of(), Map.of(0, preview)));
    }

    @Test
    void decodedStateIsRetainedAndValueEqualityRemainsIntact() {
        final var value = message();
        assertSame(value.state(), value.state());
        final var copy = new NativePlayerInventoryMessage(value.context(), value.menuId(), value.opening(),
                value.generation(), value.revision(), value.snapshot(), value.items(), value.craftingPreview());
        assertEquals(value, copy);
        assertEquals(value.hashCode(), copy.hashCode());
    }

}
