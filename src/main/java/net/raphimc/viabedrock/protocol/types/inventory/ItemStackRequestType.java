/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.types.inventory;

import com.viaversion.viaversion.api.type.Type;

import io.netty.buffer.ByteBuf;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;

public final class ItemStackRequestType extends Type<ItemStackRequestInfo> {

    private final Type<ItemStackRequestAction[]> actions;

    public ItemStackRequestType(final Type<BedrockItem> resultItem) {
        super(ItemStackRequestInfo.class);
        this.actions =
                new ArrayType<>(new ItemStackActionType(resultItem), BedrockTypes.UNSIGNED_VAR_INT);
    }

    @Override
    public ItemStackRequestInfo read(final ByteBuf buffer) {
        throw new UnsupportedOperationException("Item stack requests are serverbound only");
    }

    @Override
    public void write(final ByteBuf buffer, final ItemStackRequestInfo value) {
        BedrockTypes.VAR_INT.write(buffer, value.requestId());
        this.actions.write(buffer, value.actions().toArray(new ItemStackRequestAction[0]));
        BedrockTypes.STRING_ARRAY.write(buffer, value.toFilter().toArray(new String[0]));
        BedrockTypes.INT_LE.write(buffer, value.origin().getValue());
    }

}
