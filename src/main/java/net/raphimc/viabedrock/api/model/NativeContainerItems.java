/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

/**
 * Java items for the slots of one logical container presentation. A Java menu holds at most 54 container slots, so
 * a logical container keeps every slot here, keyed by its full Bedrock slot index. A reset message empties every slot
 * it does not list; later messages change only the listed slots.
 */
public record NativeContainerItems(int menuId, long sequence, int containerSlots, boolean reset, List<Entry> entries) {

    public static final String CHANNEL = "viabedrock:native_container_items_v1";
    public static final int MAX_PAYLOAD_BYTES = 1 << 20;
    private static final int HEADER_RESERVE = 64;
    public static final Type<NativeContainerItems> TYPE = new Type<>(NativeContainerItems.class) {
        @Override
        public NativeContainerItems read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_PAYLOAD_BYTES || Types.VAR_INT.readPrimitive(buffer) != 1
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported native container items");
            }
            final int menuId = Types.VAR_INT.readPrimitive(buffer);
            final long sequence = Types.VAR_LONG.readPrimitive(buffer);
            final int containerSlots = Types.VAR_INT.readPrimitive(buffer);
            final boolean reset = buffer.readBoolean();
            final int count = Types.VAR_INT.readPrimitive(buffer);
            if (count < 0 || count > containerSlots || count > ContainerUi.Kind.MAX_LOGICAL_SLOTS) {
                throw new IllegalArgumentException("Invalid native container item count");
            }
            final List<Entry> entries = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                entries.add(new Entry(Types.VAR_INT.readPrimitive(buffer), VersionedTypes.V26_3.item.read(buffer)));
            }
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Trailing native container items");
            }
            return new NativeContainerItems(menuId, sequence, containerSlots, reset, entries);
        }

        @Override
        public void write(final ByteBuf buffer, final NativeContainerItems value) {
            Types.VAR_INT.writePrimitive(buffer, 1);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_INT.writePrimitive(buffer, value.menuId);
            Types.VAR_LONG.writePrimitive(buffer, value.sequence);
            Types.VAR_INT.writePrimitive(buffer, value.containerSlots);
            buffer.writeBoolean(value.reset);
            Types.VAR_INT.writePrimitive(buffer, value.entries.size());
            for (final Entry entry : value.entries) {
                writeEntry(buffer, entry);
            }
        }
    };

    public NativeContainerItems {
        if (menuId < 0 || menuId > 255 || sequence <= 0 || entries == null) {
            throw new IllegalArgumentException("Invalid native container items identity");
        }
        ContainerUi.Kind.LOGICAL_CHEST.validateContainerSlots(containerSlots);
        entries = List.copyOf(entries);
        int previous = -1;
        for (final Entry entry : entries) {
            if (entry.slot <= previous || entry.slot >= containerSlots) {
                throw new IllegalArgumentException("Native container item slots must increase within the container");
            }
            previous = entry.slot;
        }
    }

    /**
     * Splits one update into messages within the payload limit. Only the first message of a reset clears slots, so
     * applying the messages in order gives the complete state.
     */
    public static List<NativeContainerItems> messages(final int menuId, final long sequence, final int containerSlots,
                                                      final boolean reset, final List<Entry> entries) {
        final List<NativeContainerItems> messages = new ArrayList<>();
        final List<Entry> current = new ArrayList<>();
        int bytes = HEADER_RESERVE;
        for (final Entry entry : entries) {
            final int size = encodedSize(entry);
            if (size > MAX_PAYLOAD_BYTES - HEADER_RESERVE) {
                throw new IllegalArgumentException("Native container item exceeds the payload limit");
            }
            if (bytes + size > MAX_PAYLOAD_BYTES && !current.isEmpty()) {
                messages.add(new NativeContainerItems(menuId, sequence, containerSlots, reset && messages.isEmpty(), current));
                current.clear();
                bytes = HEADER_RESERVE;
            }
            current.add(entry);
            bytes += size;
        }
        if (!current.isEmpty() || messages.isEmpty() && reset) {
            messages.add(new NativeContainerItems(menuId, sequence, containerSlots, reset && messages.isEmpty(), current));
        }
        return List.copyOf(messages);
    }

    private static int encodedSize(final Entry entry) {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            writeEntry(buffer, entry);
            return buffer.readableBytes();
        } finally {
            buffer.release();
        }
    }

    private static void writeEntry(final ByteBuf buffer, final Entry entry) {
        Types.VAR_INT.writePrimitive(buffer, entry.slot);
        VersionedTypes.V26_3.item.write(buffer, entry.item == null ? StructuredItem.empty() : entry.item);
    }

    /** A null item is written as an empty Java item. */
    public record Entry(int slot, Item item) {
    }

}
