/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.types.item;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public class BedrockItemType extends Type<BedrockItem> {

    private final int blockingId;
    private final NetworkItemStackContext context;
    private final boolean writeItemNetId;

    public BedrockItemType(final int blockingId, final boolean writeItemNetId, final NetworkItemStackContext context) {
        super(BedrockItem.class);

        this.blockingId = blockingId;
        this.context = context;
        this.writeItemNetId = writeItemNetId;
    }

    @Override
    public BedrockItem read(final ByteBuf buffer) {
        final int id = BedrockTypes.VAR_INT.read(buffer);
        if (id == 0 || id == -1) {
            return BedrockItem.empty();
        }

        final byte amount = (byte) Math.max(0, buffer.readShortLE());
        final short metadata = BedrockTypes.UNSIGNED_VAR_INT.read(buffer).shortValue();
        final int runtimeId = BedrockTypes.VAR_INT.read(buffer);
        final BedrockItem item = this.context.createNetworkItem(id, metadata, amount, runtimeId);

        final ByteBuf userData = buffer.readSlice(BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
        if (!item.isEmpty()) {
            readUserData(userData, item, this.blockingId);
        }

        return item;
    }

    public static void readUserData(final ByteBuf userData, final BedrockItem item, final int blockingId) {
        try {
            final short marker = userData.readShortLE();
            if (marker != 0) {
                if (marker != -1) {
                    throw new IllegalStateException("Expected -1 marker but got " + marker);
                }
                if (userData.readByte() != 1) {
                    return;
                }
                item.setTag((CompoundTag) BedrockTypes.TAG_LE.read(userData));
            }
            item.setCanPlace(BedrockTypes.UTF8_STRING_ARRAY.read(userData));
            item.setCanBreak(BedrockTypes.UTF8_STRING_ARRAY.read(userData));
            if (item.identifier() == blockingId) {
                item.setBlockingTicks(userData.readLongLE());
            }
        } catch (final IndexOutOfBoundsException ignored) {
            // Bedrock client stops reading at whatever point and loads whatever it has read successfully
        }
    }

    @Override
    public void write(final ByteBuf buffer, final BedrockItem value) {
        final var descriptor = this.context.recipeKey(value);
        if (descriptor == null) {
            BedrockTypes.VAR_INT.write(buffer, 0);
            return;
        }

        BedrockTypes.VAR_INT.write(buffer, (int) (short) descriptor.identifier());
        buffer.writeShortLE(value.amount());
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, (int) descriptor.metadata());
        if (this.writeItemNetId) {
            buffer.writeBoolean(value.netId() != null);
            if (value.netId() != null) {
                BedrockTypes.VAR_INT.write(buffer, value.netId());
            }
        } else {
            buffer.writeBoolean(false);
        }
        BedrockTypes.VAR_INT.write(buffer, value.blockRuntimeId());

        final ByteBuf userData = buffer.alloc().buffer();
        if (value.tag() != null) {
            userData.writeShortLE(-1);
            userData.writeByte(1);
            BedrockTypes.TAG_LE.write(userData, value.tag());
        } else {
            userData.writeShortLE(0);
        }
        BedrockTypes.UTF8_STRING_ARRAY.write(userData, value.canPlace());
        BedrockTypes.UTF8_STRING_ARRAY.write(userData, value.canBreak());
        if (value.identifier() == this.blockingId) {
            userData.writeLongLE(value.blockingTicks());
        }

        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, userData.readableBytes());
        buffer.writeBytes(userData);
        userData.release();
    }

}
