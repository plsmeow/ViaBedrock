/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.recipe;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.connection.ProtocolInfoImpl;
import com.viaversion.viaversion.exception.InformativeException;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.item.BedrockRecipeResultType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import net.raphimc.viabedrock.protocol.model.recipe.MultiRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.UUID;
import java.util.List;

import static org.mockito.Mockito.*;
import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftingDataReaderTest {

    @Test
    void retainsKnownDynamicRecipeIdsAndSkipsUnknownFactoriesWithoutConsumingFollowingArrays() {
        // Target protocol 2193: three cartography switches plus an unknown unsigned network ID.
        final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(
                "00000443457282ed852d445dd0de908f41f1a69825"
                        + "3c4829188c26368bf2a856713b99f1a09a25"
                        + "5343c1cae43422604b0270ffebb1b78b9b25"
                        + "00112233445566778899aabbccddeeff98f5f2f60f"
                        + "000000000001020406080a0c0000015a"));
        try {
            final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, connection()));
            final UUID[] ids = {
                UUID.fromString("442d85ed-8272-4543-a6f1-418f90ded05d"),
                UUID.fromString("8b36268c-1829-483c-a0f1-993b7156a8f2"),
                UUID.fromString("602234e4-cac1-4353-8bb7-b1ebff70024b")
            };
            final int[] networkIds = {4760, 4762, 4763};
            assertEquals(ids.length, data.recipes().size());
            for (int index = 0; index < ids.length; index++) {
                final var recipe = data.recipes().get(index);
                assertEquals(RecipeType.MULTI, recipe.type());
                assertEquals(networkIds[index], recipe.networkId());
                assertEquals(ids[index], assertInstanceOf(MultiRecipe.class, recipe.recipe()).getRecipeId());
            }
            assertTrue(data.clearRecipes());
            assertEquals(0x5A, buffer.readUnsignedByte());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsIncompleteDynamicRecipeBeforeReadingLaterArrays() {
        final var buffer = Unpooled.wrappedBuffer(new byte[]{0, 0, 1, 1, 2, 3});
        try {
            assertThrows(InformativeException.class, () -> CraftingDataReader.read(
                    new PacketWrapperImpl(0, buffer, connection())));
        } finally {
            buffer.release();
        }
    }

    @Test
    void invalidOutputsCannotReserveRegistrationKeysAndResultCountsClamp() {
        final var items = mock(ItemRewriter.class);
        final var type = new BedrockRecipeResultType(0, NetworkItemStackFixtures.CONTEXT::createNetworkItem);
        when(items.recipeResultArrayType()).thenReturn(new ArrayType<>(type, BedrockTypes.UNSIGNED_VAR_INT));
        when(items.itemIdentifier(any(BedrockItem.class))).thenAnswer(call -> switch (((BedrockItem) call.getArgument(0)).identifier()) {
            case 1 -> "probe:output";
            case 999 -> "minecraft:air";
            default -> null;
        });
        final var user = mock(UserConnection.class);
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 0); // shaped
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 7); // shapeless
            writeRecipe(buffer, "first", 1, new Output(42, 1));
            writeRecipe(buffer, "first", 1, new Output(1, 128));
            writeRecipe(buffer, "second", 2, new Output(1, 1), new Output(999, 1));
            writeRecipe(buffer, "second", 2, new Output(1, 255));
            writeRecipe(buffer, "third", 3, new Output(1, 256));
            writeRecipe(buffer, "third", 3, new Output(1, 32769));
            writeRecipe(buffer, "third", 3, new Output(1, 32767));
            for (int array = 0; array < 9; array++) {
                BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 0);
            }
            buffer.writeBoolean(true);
            buffer.writeByte(0x5A);
            final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, user));
            assertEquals(List.of(64, 64, 64, 1, 64), data.recipes().stream()
                    .map(recipe -> ((ShapelessRecipe) recipe.recipe()).getResults().getFirst().amount()).toList());
            final var tracker = new CraftingDataTracker(user);
            tracker.updateCraftingDataList(data.recipes(), data.clearRecipes());
            assertEquals(List.of(1, 2, 3), tracker.getCraftingDataList().stream().map(recipe -> recipe.networkId()).toList());
            assertEquals(0x5A, buffer.readUnsignedByte());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    private static void writeRecipe(final ByteBuf buffer, final String name, final int networkId, final Output... outputs) {
        BedrockTypes.STRING.write(buffer, name);
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 1);
        new NetworkItemDescriptorType().write(buffer, new ItemDescriptor.ItemNameDescriptor("probe:input", 0));
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, outputs.length);
        for (final Output output : outputs) {
            BedrockTypes.VAR_INT.write(buffer, output.id);
            buffer.writeShortLE(output.count);
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 0);
            BedrockTypes.VAR_INT.write(buffer, 0);
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 2);
            buffer.writeShortLE(0);
        }
        BedrockTypes.UUID.write(buffer, new UUID(0, networkId));
        BedrockTypes.STRING.write(buffer, "furnace");
        BedrockTypes.VAR_INT.write(buffer, 0);
        buffer.writeBoolean(false);
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, networkId);
    }

    private static UserConnection connection() {
        // These packets have no item descriptors or item results, so no item rewriter is required.
        return (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, arguments) -> {
                    return switch (method.getName()) {
                        case "get" -> null;
                        case "getProtocolInfo" -> new ProtocolInfoImpl();
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    private record Output(int id, int count) { }

}
