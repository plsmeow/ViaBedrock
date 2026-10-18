/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Physical previews are independent of the compacted and capacity-limited Java bundle component. */
public record NativeBundleTooltipItems(int identity, int slots, Map<Integer, Preview> entries) {

    public static final String TAG = "preview_items";
    public static final int MAX_BYTES = 1 << 20;
    public static final Type<NativeBundleTooltipItems> TYPE = codec(() -> VersionedTypes.V26_3.item);

    public NativeBundleTooltipItems {
        entries = Map.copyOf(entries);
        if (slots < 0 || slots > 64 || entries.keySet().stream().anyMatch(slot -> slot < 0 || slot >= slots)) {
            throw new IllegalArgumentException("Invalid native bundle preview slots");
        }
    }

    public boolean matches(final NativeBundleTooltipData data) {
        if (data == null || data.identity() != this.identity || data.amounts().size() != this.slots) {
            return false;
        }
        for (int slot = 0; slot < this.slots; slot++) {
            final var entry = this.entries.get(slot);
            if (data.amounts().get(slot) != (entry == null ? 0 : entry.item.amount())) {
                return false;
            }
        }
        return true;
    }

    public byte[] encode() {
        final var buffer = Unpooled.buffer(256, MAX_BYTES);
        try {
            TYPE.write(buffer, this);
            final byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            return bytes;
        } finally {
            buffer.release();
        }
    }

    public static NativeBundleTooltipItems fromTag(final CompoundTag tag) {
        if (tag == null || !(tag.get(TAG) instanceof ByteArrayTag bytes) || bytes.getValue().length > MAX_BYTES) {
            return null;
        }
        return decode(bytes.getValue(), NativeBundleTooltipData.fromTag(tag));
    }

    public static NativeBundleTooltipItems decode(final byte[] bytes, final NativeBundleTooltipData data) {
        if (bytes.length > MAX_BYTES) {
            return null;
        }
        final var buffer = Unpooled.wrappedBuffer(bytes);
        try {
            final var value = TYPE.read(buffer);
            return value.matches(data) ? value : null;
        } catch (final RuntimeException malformed) {
            return null;
        } finally {
            buffer.release();
        }
    }

    static Type<NativeBundleTooltipItems> codec(final Supplier<Type<Item>> itemType) {
        return new Type<>(NativeBundleTooltipItems.class) {
            @Override
            public NativeBundleTooltipItems read(final ByteBuf buffer) {
                if (buffer.readableBytes() > MAX_BYTES || Types.VAR_INT.readPrimitive(buffer) != 1
                        || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                    throw new IllegalArgumentException("Unsupported native bundle previews");
                }
                final int identity = Types.VAR_INT.readPrimitive(buffer);
                final int slots = Types.VAR_INT.readPrimitive(buffer);
                final int count = Types.VAR_INT.readPrimitive(buffer);
                if (slots < 0 || slots > 64 || count < 0 || count > slots) {
                    throw new IllegalArgumentException("Invalid native bundle preview count");
                }
                final Map<Integer, Preview> entries = new HashMap<>();
                for (int entry = 0; entry < count; entry++) {
                    final int slot = Types.VAR_INT.readPrimitive(buffer);
                    if (slot < 0 || slot >= slots || entries.containsKey(slot)) {
                        throw new IllegalArgumentException("Invalid native bundle preview source");
                    }
                    final String name = Types.STRING.read(buffer);
                    final int length = Types.VAR_INT.readPrimitive(buffer);
                    if (length <= 0 || length > buffer.readableBytes()) {
                        throw new IllegalArgumentException("Invalid native bundle preview length");
                    }
                    final var encoded = buffer.readSlice(length);
                    final Item item = itemType.get().read(encoded);
                    if (encoded.isReadable()) {
                        throw new IllegalArgumentException("Trailing native bundle item data");
                    }
                    entries.put(slot, new Preview(name, item));
                }
                if (buffer.isReadable()) {
                    throw new IllegalArgumentException("Trailing native bundle preview data");
                }
                return new NativeBundleTooltipItems(identity, slots, entries);
            }

            @Override
            public void write(final ByteBuf buffer, final NativeBundleTooltipItems value) {
                final var encoded = Unpooled.buffer(256, MAX_BYTES);
                try {
                    Types.VAR_INT.writePrimitive(encoded, 1);
                    Types.VAR_INT.writePrimitive(encoded, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
                    Types.VAR_INT.writePrimitive(encoded, value.identity);
                    Types.VAR_INT.writePrimitive(encoded, value.slots);
                    Types.VAR_INT.writePrimitive(encoded, value.entries.size());
                    for (final var entry : new TreeMap<>(value.entries).entrySet()) {
                        Types.VAR_INT.writePrimitive(encoded, entry.getKey());
                        Types.STRING.write(encoded, entry.getValue().primaryName);
                        final var itemBytes = Unpooled.buffer(256, MAX_BYTES);
                        try {
                            itemType.get().write(itemBytes, entry.getValue().item);
                            Types.VAR_INT.writePrimitive(encoded, itemBytes.readableBytes());
                            encoded.writeBytes(itemBytes);
                        } finally {
                            itemBytes.release();
                        }
                    }
                    buffer.writeBytes(encoded);
                } catch (final IndexOutOfBoundsException oversized) {
                    throw new IllegalArgumentException("Native bundle previews exceed the payload limit", oversized);
                } finally {
                    encoded.release();
                }
            }
        };
    }

    public record Preview(String primaryName, Item item) {
        public Preview {
            if (primaryName == null || !StandardCharsets.UTF_8.newEncoder().canEncode(primaryName)
                    || primaryName.getBytes(StandardCharsets.UTF_8).length > 8192 || item == null || item.isEmpty()
                    || item.amount() <= 0 || item.amount() > 255) {
                throw new IllegalArgumentException("Invalid native bundle item preview");
            }
            item = item.copy();
        }

        @Override
        public Item item() {
            return this.item.copy();
        }
    }

}
