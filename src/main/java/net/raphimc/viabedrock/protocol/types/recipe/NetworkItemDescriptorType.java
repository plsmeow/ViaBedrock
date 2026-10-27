/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2025 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.protocol.types.recipe;

import com.viaversion.viaversion.api.type.Type;

import io.netty.buffer.ByteBuf;

import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.MolangVersion;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public class NetworkItemDescriptorType extends Type<ItemDescriptor> {

    public NetworkItemDescriptorType() {
        super(ItemDescriptor.class);
    }

    @Override
    public ItemDescriptor read(final ByteBuf buffer) {
        final long fields = Integer.toUnsignedLong(BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
        String expression = null;
        String name = null;
        String tag = null;
        for (long field = 0; field < fields; field++) {
            final String key = BedrockTypes.STRING.read(buffer);
            final String value = BedrockTypes.STRING.read(buffer);
            switch (key) {
                case "tags" -> expression = value;
                case "name" -> name = value;
                case "item_tag" -> tag = value;
                default -> { }
            }
        }
        final int auxiliary = BedrockTypes.VAR_INT.read(buffer);
        final ItemDescriptor descriptor;
        if (expression != null) {
            descriptor = new ItemDescriptor.MolangDescriptor(expression, MolangVersion.Latest.getValue());
        } else if (name != null) {
            descriptor = new ItemDescriptor.ItemNameDescriptor(name, auxiliary);
        } else if (tag != null) {
            descriptor = new ItemDescriptor.ItemTagDescriptor(tag);
        } else {
            descriptor = new ItemDescriptor.InvalidDescriptor();
        }
        final int amount = BedrockTypes.VAR_INT.read(buffer);
        validateAmount(amount);
        return descriptor.withAmount(amount);
    }

    @Override
    public void write(final ByteBuf buffer, final ItemDescriptor value) {
        validateAmount(value.amount());
        if (value instanceof ItemDescriptor.MolangDescriptor molang
                && molang.molangVersion() != MolangVersion.Latest.getValue()) {
            throw new IllegalArgumentException("CraftingData uses the current Molang version");
        }
        BedrockTypes.UNSIGNED_VAR_INT.write(
                buffer, value instanceof ItemDescriptor.InvalidDescriptor ? 0 : 1);
        switch (value.getType()) {
            case ITEM_NAME -> {
                BedrockTypes.STRING.write(buffer, "name");
                BedrockTypes.STRING.write(buffer, ((ItemDescriptor.ItemNameDescriptor) value).fullName());
            }
            case MOLANG -> {
                BedrockTypes.STRING.write(buffer, "tags");
                BedrockTypes.STRING.write(buffer, ((ItemDescriptor.MolangDescriptor) value).tagExpression());
            }
            case ITEM_TAG -> {
                BedrockTypes.STRING.write(buffer, "item_tag");
                BedrockTypes.STRING.write(buffer, ((ItemDescriptor.ItemTagDescriptor) value).itemTag());
            }
            case INVALID -> { }
        }
        BedrockTypes.VAR_INT.write(buffer,
                value instanceof ItemDescriptor.ItemNameDescriptor named ? named.auxValue() : (int) Short.MAX_VALUE);
        BedrockTypes.VAR_INT.write(buffer, value.amount());
    }

    private static void validateAmount(final int amount) {
        if (amount < 0 || amount > 64) {
            throw new IllegalArgumentException("CraftingData ingredient counts must be between zero and 64");
        }
    }

}
