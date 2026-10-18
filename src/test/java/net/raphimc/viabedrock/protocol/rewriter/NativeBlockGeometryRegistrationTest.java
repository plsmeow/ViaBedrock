/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.google.common.collect.HashBiMap;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.util.BlockStateHasher;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.resourcepack.definition.BlockDefinitions;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeBlockGeometryRegistrationTest {

    @Test
    void retainsBoundsWhenVisualsAreUnavailableAndLeavesRecognizedClassesUnknown() throws Exception {
        final var saved = new LinkedHashMap<Field, Object>();
        final var air = BlockState.fromString("minecraft:air");
        final var update = BlockState.fromString("minecraft:info_update");
        final var stone = nativeState("minecraft:stone");
        final var lectern = nativeState("minecraft:lectern");
        final var poppy = nativeState("minecraft:poppy");
        final var fence = nativeState("minecraft:oak_fence");
        final var lower = nativeState("minecraft:cut_copper_slab", "bottom");
        final var upper = nativeState("minecraft:waxed_oxidized_cut_copper_slab", "top");
        final var doubled = nativeState("minecraft:waxed_weathered_double_cut_copper_slab", "top");
        final var javaStates = HashBiMap.<BlockState, Integer>create();
        javaStates.put(air, 0);
        javaStates.put(update, 1);
        javaStates.put(BlockState.fromString("minecraft:note_block[instrument=harp,note=1,powered=false]"), 2);
        final Map<String, Object> values = Map.of("bedrockBlockStates", Set.of(nativeState("minecraft:air"), nativeState("minecraft:info_update"), lower, upper, doubled, stone, lectern, poppy, fence),
                "dataDrivenBedrockBlocks", Set.of(), "javaBlockStates", javaStates,
                "bedrockToJavaBlockStates", Map.of(BedrockBlockState.AIR, air, BedrockBlockState.INFO_UPDATE, update, lower, update, upper, update, doubled, update, stone, update, lectern, update, poppy, update, fence, update),
                "bedrockCustomBlockTags", Map.of(), "bedrockLegacyBlocks", HashBiMap.<String, Integer>create(),
                "bedrockLegacyBlockStates", new Int2ObjectOpenHashMap<BedrockBlockState>());
        try (var via = mockStatic(ViaBedrock.class)) {
            for (final var entry : values.entrySet()) {
                final Field field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(entry.getKey());
                field.setAccessible(true);
                saved.put(field, field.get(BedrockProtocol.MAPPINGS));
                field.set(BedrockProtocol.MAPPINGS, entry.getValue());
            }
            final var platform = mock(ViaBedrockPlatform.class);
            when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
            via.when(ViaBedrock::getPlatform).thenReturn(platform);
            for (final boolean accepted : new boolean[]{false, true}) {
                final var storage = mock(ResourcePackStorage.class);
                when(storage.isLoadedOnJavaClient()).thenReturn(accepted);
                when(storage.getBlocks()).thenReturn(mock(BlockDefinitions.class));
                final var rewriter = new BlockStateRewriter(new BlockProperties[]{definition("probe:shape", "probe:no_match"),
                        definition("probe:slab", "slab_block")}, true, storage);
                final var physical = rewriter.blockGeometry(rewriter.bedrockId(BlockState.fromString("probe:shape")));
                assertNotNull(physical);
                assertEquals(0.6F, rewriter.blockFriction(rewriter.bedrockId(BlockState.fromString("probe:shape"))));
                assertEquals(new CustomBlockVisual.Box(-16.875, -63.9375, 93.25, -16.625, -63.4375, 93.875),
                        physical.primaryBoundsAt(-17, -64, 93));
                assertNull(rewriter.blockGeometry(rewriter.bedrockId(BlockState.fromString("probe:slab"))));
                assertTrue(rewriter.blockGeometry(rewriter.bedrockId(BedrockBlockState.AIR)).collisionBoxes().isEmpty());
                assertNull(rewriter.blockGeometry(Integer.MAX_VALUE));
                assertNotNull(rewriter.blockGeometry(rewriter.bedrockId(stone)));
                assertEquals(new CustomBlockVisual.Box(-17, -64, 93, -16, -63, 94),
                        rewriter.blockGeometry(rewriter.bedrockId(stone)).primaryBoundsAt(-17, -64, 93));
                assertEquals(0.9F, rewriter.blockGeometry(rewriter.bedrockId(lectern)).primaryBoundsAt(0, 0, 0).maxY());
                assertTrue(rewriter.blockGeometry(rewriter.bedrockId(poppy)).collisionBoxes().isEmpty());
                assertNull(rewriter.blockGeometry(rewriter.bedrockId(fence)));
                assertEquals(new CustomBlockVisual.Box(-17, -64, 93, -16, -63.5, 94),
                        rewriter.blockGeometry(rewriter.bedrockId(lower)).primaryBoundsAt(-17, -64, 93));
                assertEquals(new CustomBlockVisual.Box(-17, -63.5, 93, -16, -63, 94),
                        rewriter.blockGeometry(rewriter.bedrockId(upper)).primaryBoundsAt(-17, -64, 93));
                assertEquals(new CustomBlockVisual.Box(-17, -64, 93, -16, -63, 94),
                        rewriter.blockGeometry(rewriter.bedrockId(doubled)).primaryBoundsAt(-17, -64, 93));
                if (accepted) {
                    verify(storage).setCustomBlockVisuals(Map.of());
                } else {
                    verify(storage, never()).setCustomBlockVisuals(anyMap());
                }
            }
        } finally {
            for (final var entry : saved.entrySet()) {
                entry.getKey().set(BedrockProtocol.MAPPINGS, entry.getValue());
            }
        }
    }

    private static BedrockBlockState nativeState(final String name) {
        return nativeState(name, null);
    }

    private static BedrockBlockState nativeState(final String name, final String half) {
        final var tag = new CompoundTag();
        tag.putString("name", name);
        final var states = new CompoundTag();
        if (half != null) {
            states.putString("minecraft:vertical_half", half);
        }
        tag.put("states", states);
        tag.putInt("network_id", BlockStateHasher.hash(tag));
        return BedrockBlockState.fromNbt(tag);
    }

    private static BlockProperties definition(final String name, final String archetype) {
        final var vanilla = new CompoundTag();
        vanilla.putInt("block_id", 60000);
        final var type = new CompoundTag();
        type.putString("type", archetype);
        vanilla.put("block_archetype", type);
        final var box = new CompoundTag();
        final String[] keys = {"minX", "minY", "minZ", "maxX", "maxY", "maxZ"};
        final float[] values = {2, 1, 4, 6, 9, 14};
        for (int index = 0; index < keys.length; index++) {
            box.putFloat(keys[index], values[index]);
        }
        final var boxes = new ListTag<CompoundTag>(CompoundTag.class);
        boxes.add(box);
        final var collision = new CompoundTag();
        collision.putByte("enabled", (byte) 1);
        collision.put("boxes", boxes);
        final var components = new CompoundTag();
        components.put("minecraft:collision_box", collision);
        final var properties = new CompoundTag();
        properties.put("vanilla_block_data", vanilla);
        properties.put("menu_category", new CompoundTag());
        properties.put("components", components);
        return new BlockProperties(name, properties);
    }

}
