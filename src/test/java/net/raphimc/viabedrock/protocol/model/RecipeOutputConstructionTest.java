/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecipeOutputConstructionTest {

    @Test
    void outputBucketsDistinguishRetainedDefinitionsSharingAnId() throws Exception {
        final var registry = new ItemRegistry(new ItemEntry[]{
            new ItemEntry("test:first", 4, false, ItemVersion.Legacy, null),
            new ItemEntry("test:second", 4, false, ItemVersion.Legacy, null)
        });
        final var items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        final var field = ItemRewriter.class.getDeclaredField("registry");
        field.setAccessible(true);
        field.set(items, registry);
        final var first = new BedrockItem(registry.definition("test:first"), (short) 0, (byte) 1);
        final var second = new BedrockItem(registry.definition("test:second"), (short) 0, (byte) 1);
        assertEquals(first.identifier(), second.identifier());
        assertNotEquals(items.recipeOutputKey(first), items.recipeOutputKey(second));
        assertEquals(items.recipeOutputKey(first), items.recipeOutputKey(first.copy()));
    }

    @Test
    void registrationConstructsFromTheOutputDefinitionBeforeNumericSelection() throws Exception {
        final var components = new CompoundTag();
        components.putString("minecraft:block", "minecraft:stone");
        final var data = new CompoundTag();
        data.put("components", components);
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("test:block_collision", 4, false, ItemVersion.Legacy, data)});
        final var user = mock(UserConnection.class);
        final var items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        final var field = ItemRewriter.class.getDeclaredField("registry");
        field.setAccessible(true);
        field.set(items, registry);
        doReturn(user).when(items).user();
        final var blocks = mock(BlockStateRewriter.class);
        when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        final var state = mock(BedrockBlockState.class);
        when(blocks.blockItemState(eq("minecraft:stone"), anyShort())).thenReturn(state);
        when(blocks.registeredRuntimeId(state)).thenReturn(11);
        when(blocks.blockItemNumericId(11)).thenReturn(1);
        when(blocks.blockItemRecipeDescriptor(11)).thenReturn(new BlockItemDescriptor(1, (short) 0));
        final var source = registry.definition("test:block_collision");
        final var output = new BedrockItem(source, (short) 0, (byte) 9);
        assertSame(source, items.recipeOutputKey(output).definition());
        final var registered = items.recipeOutputRegistrationKey(output);
        assertSame(registry.definition(1), registered.definition());
        assertEquals(0, registered.metadata());
        assertSame(source, output.definition());
        assertEquals(9, output.amount());
    }

}
