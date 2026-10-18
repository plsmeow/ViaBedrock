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

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public class NetworkItemStackDescriptorType extends Type<BedrockItem> {

    private final int blockingId;
    private final NetworkItemStackContext context;
    private final boolean writeItemNetId;

    public NetworkItemStackDescriptorType(final int blockingId, final boolean writeItemNetId, final NetworkItemStackContext context) {
        super(BedrockItem.class);

        this.blockingId = blockingId;
        this.context = context;
        this.writeItemNetId = writeItemNetId;
    }

    @Override
    public BedrockItem read(final ByteBuf buffer) {
        final short id = buffer.readShortLE();
        final byte amount = (byte) Math.max(0, buffer.readShortLE());
        final short metadata = BedrockTypes.UNSIGNED_VAR_INT.read(buffer).shortValue();
        final Integer netId = buffer.readBoolean() ? BedrockTypes.VAR_INT.read(buffer) : null;
        final int runtimeId = BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
        final BedrockItem item = this.context.createNetworkItem(id, metadata, amount, runtimeId);
        item.setNetId(netId);

        final ByteBuf userData = buffer.readSlice(BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
        if (!item.isEmpty()) {
            BedrockItemType.readUserData(userData, item, this.blockingId);
        }

        return item;
    }

    @Override
    public void write(final ByteBuf buffer, final BedrockItem value) {
        final var descriptor = this.context.recipeKey(value);
        final BedrockItem item = descriptor != null ? value : BedrockItem.empty();
        buffer.writeShortLE(descriptor != null ? descriptor.identifier() : 0);
        buffer.writeShortLE(item.amount());
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, descriptor != null ? (int) descriptor.metadata() : 0);
        if (this.writeItemNetId) {
            buffer.writeBoolean(value.netId() != null);
            if (value.netId() != null) {
                BedrockTypes.VAR_INT.write(buffer, value.netId());
            }
        } else {
            buffer.writeBoolean(false);
        }
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, item.blockRuntimeId());

        if (descriptor == null) {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 0);
            return;
        }

        final ByteBuf userData = buffer.alloc().buffer();
        if (item.tag() != null) {
            userData.writeShortLE(-1);
            userData.writeByte(1);
            BedrockTypes.TAG_LE.write(userData, item.tag());
        } else {
            userData.writeShortLE(0);
        }
        BedrockTypes.UTF8_STRING_ARRAY.write(userData, item.canPlace());
        BedrockTypes.UTF8_STRING_ARRAY.write(userData, item.canBreak());
        if (item.identifier() == this.blockingId) {
            userData.writeLongLE(item.blockingTicks());
        }

        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, userData.readableBytes());
        buffer.writeBytes(userData);
        userData.release();
    }

}
