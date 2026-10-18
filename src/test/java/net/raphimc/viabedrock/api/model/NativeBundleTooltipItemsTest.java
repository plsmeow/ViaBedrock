/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.data.MappingData;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.types.item.ItemType1_20_5;
import com.viaversion.viaversion.api.type.types.item.StructuredDataType;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.ArrayList;
import java.util.stream.Collectors;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeBundleTooltipItemsTest {

    @BeforeAll
    static void initializeItemCodecs() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    private static Type<NativeBundleTooltipItems> codec() {
        final var serializers = mock(FullMappings.class);
        when(serializers.mappedSize()).thenReturn(1);
        when(serializers.mappedId(anyString())).thenReturn(0);
        final var mappings = mock(MappingData.class);
        when(mappings.getDataComponentSerializerMappings()).thenReturn(serializers);
        final var protocol = mock(Protocol.class);
        when(protocol.getMappingData()).thenReturn(mappings);
        final var components = new StructuredDataType();
        components.filler(protocol).add(StructuredDataKey.CUSTOM_DATA);
        return NativeBundleTooltipItems.codec(() -> new ItemType1_20_5(components));
    }

    private static Item item(final int id, final int amount, final CompoundTag tag) {
        return new StructuredItem(id, amount, new StructuredDataContainer(new StructuredData<?>[]{
                StructuredData.of(StructuredDataKey.CUSTOM_DATA, tag, 0)}));
    }

    @Test
    void physicalPreviewsRetainSparseOverCapacityItemsNamesAndComponentOwnership() {
        final var tag = new CompoundTag();
        tag.putString("native", "original");
        final var item = item(320, 255, tag);
        final var entries = new HashMap<Integer, NativeBundleTooltipItems.Preview>();
        entries.put(1, new NativeBundleTooltipItems.Preview("§dCustom item", item));
        entries.put(63, new NativeBundleTooltipItems.Preview("Last physical slot", item(7, 2, new CompoundTag())));
        final var preview = new NativeBundleTooltipItems(Integer.MIN_VALUE, 64, entries);
        entries.clear();
        tag.putString("native", "changed");
        preview.entries().get(1).item().setAmount(1);
        final var codec = codec();
        final var wire = Unpooled.buffer();
        try {
            codec.write(wire, preview);
            final var received = codec.read(wire);
            assertFalse(wire.isReadable());
            assertEquals(Map.of(1, "§dCustom item", 63, "Last physical slot"), received.entries().entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().primaryName())));
            assertEquals(255, received.entries().get(1).item().amount());
            assertEquals("original", received.entries().get(1).item().dataContainer().get(StructuredDataKey.CUSTOM_DATA).getStringTag("native").getValue());
            final var counts = new ArrayList<>(Collections.nCopies(64, 0));
            counts.set(1, 255);
            counts.set(63, 2);
            assertTrue(received.matches(new NativeBundleTooltipData(Integer.MIN_VALUE, 12, counts)));
            counts.set(1, 1);
            assertFalse(received.matches(new NativeBundleTooltipData(Integer.MIN_VALUE, 12, counts)));
            assertFalse(received.matches(new NativeBundleTooltipData(7, 12, counts)));
            assertFalse(received.matches(new NativeBundleTooltipData(Integer.MIN_VALUE, 12, List.of(255, 2))));
        } finally {
            wire.release();
        }
    }

    @Test
    void anEmptyPhysicalTableIsAvailableWhileMissingOrMalformedTablesStayUnavailable() {
        final var data = new NativeBundleTooltipData(7, 12, List.of(0, 0, 0, 0));
        final var tag = data.toTag();
        assertNull(NativeBundleTooltipItems.fromTag(tag));
        final var empty = new NativeBundleTooltipItems(7, 4, Map.of());
        tag.put(NativeBundleTooltipItems.TAG, new ByteArrayTag(empty.encode()));
        assertEquals(empty, NativeBundleTooltipItems.fromTag(tag));
        tag.put(NativeBundleTooltipItems.TAG, new ByteArrayTag(new byte[0]));
        assertNull(NativeBundleTooltipItems.fromTag(tag));
    }

    @Test
    void malformedPhysicalTablesCannotBecomeEmptyOrPartiallyDecodedPreviews() {
        final var counts = new NativeBundleTooltipData(7, 12, List.of(0, 2));
        assertNull(NativeBundleTooltipItems.decode(new byte[0], counts));
        assertNull(NativeBundleTooltipItems.decode(new byte[NativeBundleTooltipItems.MAX_BYTES + 1], counts));
        final var codec = codec();
        final var wire = Unpooled.buffer();
        try {
            codec.write(wire, new NativeBundleTooltipItems(7, 2, Map.of(1,
                    new NativeBundleTooltipItems.Preview("Native", item(7, 2, new CompoundTag())))));
            final var truncated = wire.copy(0, wire.writerIndex() - 1);
            try {
                assertThrows(RuntimeException.class, () -> codec.read(truncated));
            } finally {
                truncated.release();
            }
            wire.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> codec.read(wire));
        } finally {
            wire.release();
        }
    }

    @Test
    void oversizedComponentDataDoesNotPartiallyAppendPreviewData() {
        final var tag = new CompoundTag();
        tag.put("large", new ByteArrayTag(new byte[NativeBundleTooltipItems.MAX_BYTES]));
        final var preview = new NativeBundleTooltipItems(7, 1, Map.of(0,
                new NativeBundleTooltipItems.Preview("Native", item(7, 1, tag))));
        final var wire = Unpooled.buffer();
        try {
            wire.writeByte(91);
            assertThrows(IllegalArgumentException.class, () -> codec().write(wire, preview));
            assertEquals(1, wire.readableBytes());
            assertEquals(91, wire.readUnsignedByte());
        } finally {
            wire.release();
        }
    }

}
