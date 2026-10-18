/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.model.InventoryOptions;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

/** Protocol 2193: signed VarInt tabs, boolean filtering, then signed VarInt inventory and crafting layouts. */
public final class InventoryOptionsType extends Type<InventoryOptions> {

    public InventoryOptionsType() {
        super(InventoryOptions.class);
    }

    @Override
    public InventoryOptions read(final ByteBuf buffer) {
        return new InventoryOptions(BedrockTypes.VAR_INT.readPrimitive(buffer), BedrockTypes.VAR_INT.readPrimitive(buffer),
                buffer.readBoolean(), BedrockTypes.VAR_INT.readPrimitive(buffer), BedrockTypes.VAR_INT.readPrimitive(buffer));
    }

    @Override
    public void write(final ByteBuf buffer, final InventoryOptions value) {
        BedrockTypes.VAR_INT.writePrimitive(buffer, value.leftTab());
        BedrockTypes.VAR_INT.writePrimitive(buffer, value.rightTab());
        buffer.writeBoolean(value.filtering());
        BedrockTypes.VAR_INT.writePrimitive(buffer, value.inventoryLayout());
        BedrockTypes.VAR_INT.writePrimitive(buffer, value.craftingLayout());
    }

}
