/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.NativeCraftingContext;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipeContextTest {

    @Test
    void usesCurrentWorkbenchComponentForGridMatchingAndOutputCandidateContexts() throws Exception {
        final var context = NativeRecipeOutputIndexTest.context(new ItemRegistry(new ItemEntry[]{
            new ItemEntry("test:input", 30001, false, ItemVersion.Legacy, null),
            new ItemEntry("test:result", 30000, false, ItemVersion.Legacy, null)
        }));
        final var blocks = context.user().get(BlockStateRewriter.class);
        final Map<BedrockBlockState, CompoundTag> contexts = new IdentityHashMap<>();
        for (int id = 1; id <= 3; id++) {
            final var tag = new CompoundTag();
            tag.putString("name", "test:block");
            final var properties = new CompoundTag();
            properties.putInt("test:mode", id);
            tag.put("states", properties);
            final var state = BedrockBlockState.fromNbt(tag);
            final var components = new CompoundTag();
            final var crafting = new CompoundTag();
            final List<String> tags = switch (id) {
                case 1 -> List.of("custom");
                case 2 -> List.of();
                default -> List.of("second", "second", "custom");
            };
            crafting.put("crafting_tags", new ListTag<>(tags.stream().map(StringTag::new).toList()));
            components.put("minecraft:crafting_table", crafting);
            contexts.put(state, components);
            doReturn(state).when(blocks).blockState(id);
        }
        final var field = BlockStateRewriter.class.getDeclaredField("customBlockComponents");
        field.setAccessible(true);
        field.set(blocks, contexts);
        doReturn(null).when(blocks).blockState(4);
        final var position = new BlockPosition(10, 64, -3);
        final var owner = mock(CraftingTableContainer.class);
        when(owner.position()).thenReturn(position);
        when(owner.bedrockSlot(anyInt())).thenAnswer(call -> (int) call.getArgument(0) + 31);
        when(owner.getItem(anyInt())).thenAnswer(call -> (int) call.getArgument(0) == 32 ? new BedrockItem(30001) : BedrockItem.empty());
        final var chunks = mock(ChunkTracker.class);
        when(context.user().get(ChunkTracker.class)).thenReturn(chunks);
        final int[] current = {1};
        when(chunks.getBlockState(position)).thenAnswer(_ -> current[0]);
        final var tracker = context.tracker();
        final var fallback = recipe(1, "crafting_table", -10);
        final var custom = recipe(2, "custom", 0);
        final var second = recipe(3, "second", 1);
        tracker.updateCraftingDataList(List.of(fallback, custom, second), true);
        assertSame(custom, tracker.getRecipeMatch(owner).data());
        assertSame(custom, tracker.getRecipeData(owner, "crafting_table"));
        current[0] = 2;
        assertNull(tracker.getRecipeMatch(owner));
        assertTrue(tracker.outputCandidates(new BedrockItem(30000), tracker.recipeContexts(owner)).isEmpty());
        current[0] = 3;
        assertSame(custom, tracker.getRecipeMatch(owner).data());
        assertEquals(List.of(second, custom), tracker.outputCandidates(new BedrockItem(30000), tracker.recipeContexts(owner)));
        current[0] = 4;
        assertSame(fallback, tracker.getRecipeMatch(owner).data());
        assertSame(NativeCraftingContext.DEFAULT_TAGS, tracker.recipeContexts(mock(InventoryContainer.class)));
    }

    private static CraftingDataStorage recipe(final int id, final String station, final int priority) {
        return new CraftingDataStorage(RecipeType.SHAPED, id,
                new ShapedRecipe("test:" + id, new UUID(0, id), station, priority, 1, 1,
                        List.of(new ItemDescriptor.ItemNameDescriptor("test:input", 0)), List.of(new BedrockItem(30000)), false), true);
    }

}
