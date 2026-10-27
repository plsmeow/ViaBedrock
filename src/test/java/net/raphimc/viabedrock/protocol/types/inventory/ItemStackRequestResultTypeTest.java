/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.types.inventory;

import com.viaversion.nbt.tag.CompoundTag;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ItemStackRequestResultTypeTest {

    @Test
    void resultUsesNamedItemDescriptorAndPreservesUserData() {
        final String name = "minecraft:iron_sword";
        final ItemStackRequestResultType type = new ItemStackRequestResultType(id -> id == 42 ? name : null, 0);
        final BedrockItem result = new BedrockItem(42);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("Damage", 5);
        result.setTag(tag);
        final ByteBuf buffer = Unpooled.buffer();
        try {
            type.write(buffer, result);

            assertEquals(1, BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
            assertEquals(1, buffer.readUnsignedByte());
            assertEquals(name, BedrockTypes.STRING.read(buffer));
            assertEquals(0, BedrockTypes.VAR_INT.read(buffer));
            assertEquals(1, buffer.readUnsignedShortLE());
            assertEquals(0, BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
            final ByteBuf userData = buffer.readSlice(BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
            assertEquals(-1, userData.readShortLE());
            assertEquals(1, userData.readUnsignedByte());
            final CompoundTag decoded = (CompoundTag) BedrockTypes.TAG_LE.read(userData);
            assertEquals(5, decoded.getInt("Damage", -1));
            assertEquals(0, BedrockTypes.UTF8_STRING_ARRAY.read(userData).length);
            assertEquals(0, BedrockTypes.UTF8_STRING_ARRAY.read(userData).length);
            assertEquals(0, userData.readableBytes());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

}
