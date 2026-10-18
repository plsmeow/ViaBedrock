/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.DoubleTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.Unpooled;
import com.google.common.collect.HashBiMap;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.HashMap;
import java.util.logging.Logger;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeBlockFrictionTest {

    @Test
    void transportsPerStateFrictionIntoBothNativeLayersWithoutVisualResources() throws Exception {
        final CompoundTag definition = new CompoundTag();
        final CompoundTag base = components(0.4F);
        base.putString("minecraft:geometry", "test:missing_geometry");
        definition.put("components", base);
        definition.put("menu_category", new CompoundTag());
        final CompoundTag vanilla = new CompoundTag();
        vanilla.putInt("block_id", 1024);
        definition.put("vanilla_block_data", vanilla);
        final CompoundTag property = new CompoundTag();
        property.putString("name", "test:variant");
        property.put("enum", new ListTag<>(List.of(new IntTag(0), new IntTag(1))));
        definition.put("properties", new ListTag<>(List.of(property)));
        final CompoundTag permutation = new CompoundTag();
        permutation.putString("condition", "q.block_state('test:variant') == 1");
        permutation.put("components", components(0.8F));
        definition.put("permutations", new ListTag<>(List.of(permutation)));
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.NETWORK_TAG.write(buffer, definition);
            final CompoundTag decodedDefinition = (CompoundTag) BedrockTypes.NETWORK_TAG.read(buffer);
            final BlockStateRewriter blocks = register(decodedDefinition, false);
            final BlockStateRewriter missingVisuals = register(decodedDefinition, true);
            final int primaryId = blocks.bedrockId(BlockState.fromString("test:block[test:variant=0]"));
            final int secondaryId = blocks.bedrockId(BlockState.fromString("test:block[test:variant=1]"));
            final Float primary = blocks.blockFriction(primaryId);
            final Float secondary = blocks.blockFriction(secondaryId);
            assertEquals(0x3F19999A, Float.floatToRawIntBits(primary));
            assertEquals(0x3E4CCCCC, Float.floatToRawIntBits(secondary));
            assertEquals(primary, missingVisuals.blockFriction(primaryId));
            assertEquals(secondary, missingVisuals.blockFriction(secondaryId));
            assertEquals(blocks.javaId(primaryId), blocks.javaId(secondaryId));
            assertNull(blocks.blockFriction(Integer.MIN_VALUE));
            final var dictionary = new NativeBlockIdentifiers.Dictionary(0, List.of(
                    new NativeBlockIdentifiers.Name(-17, "test:block", Map.of("test:variant", "0"), -1, primary),
                    new NativeBlockIdentifiers.Name(43, "test:block", Map.of("test:variant", "1"), -1, secondary)));
            buffer.clear();
            NativeBlockIdentifiers.TYPE.write(buffer, dictionary);
            final var decoded = NativeBlockIdentifiers.TYPE.read(buffer);
            assertEquals(dictionary, decoded);
            assertFalse(buffer.isReadable());
            final var view = new NativeBlockView();
            view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, 0));
            view.accept(decoded);
            view.accept(new NativeBlockIdentifiers.Section(0, -2, -4, -3, 0, NativeBlockSection.create(index -> -17)));
            final var position = new BlockPosition(-31, -63, -47);
            view.accept(new NativeBlockIdentifiers.Update(0, position, 1, 43));
            assertEquals(primary, view.state(-31, -63, -47, 0).friction());
            assertEquals(secondary, view.state(-31, -63, -47, 1).friction());
            view.accept(new NativeBlockIdentifiers.Reset(1, -64, 384, 0));
            view.accept(new NativeBlockIdentifiers.Section(1, -2, -4, -3, 0, NativeBlockSection.create(index -> -17)));
            assertNull(view.state(-31, -63, -47, 0));
        } finally {
            buffer.release();
        }
    }

    @Test
    void transportsVanillaAndVerifiedBaseCoefficientsWithoutGuessingOtherClasses() throws Exception {
        final CompoundTag definition = new CompoundTag();
        definition.put("components", new CompoundTag());
        definition.put("menu_category", new CompoundTag());
        final CompoundTag vanilla = new CompoundTag();
        vanilla.putInt("block_id", 1024);
        definition.put("vanilla_block_data", vanilla);
        final BlockStateRewriter blocks = register(definition, false, "minecraft:future_stone");
        final var expected = Map.of("air", 0x3F666666, "unknown", 0x3F666666, "stone", 0x3F19999A,
                "ice", 0x3F7AE148, "packed_ice", 0x3F7AE148, "frosted_ice", 0x3F7AE148,
                "blue_ice", 0x3F7D2F1B, "slime", 0x3F4CCCCD, "honey_block", 0x3F4CCCCD);
        final var names = new ArrayList<NativeBlockIdentifiers.Name>();
        for (final var entry : expected.entrySet()) {
            final String identifier = "minecraft:" + entry.getKey();
            final int runtimeId = blocks.bedrockId(BlockState.fromString(identifier));
            final Float coefficient = blocks.blockFriction(runtimeId);
            assertEquals(entry.getValue().intValue(), Float.floatToRawIntBits(coefficient), identifier);
            names.add(new NativeBlockIdentifiers.Name(runtimeId, identifier, Map.of(), -1, coefficient));
        }
        assertEquals(blocks.javaId(blocks.bedrockId(BlockState.fromString("minecraft:stone"))),
                blocks.javaId(blocks.bedrockId(BlockState.fromString("minecraft:ice"))));
        assertEquals(0.6F, blocks.blockFriction(blocks.bedrockId(BlockState.fromString("minecraft:future_stone"))));
        assertNull(blocks.blockFriction(blocks.bedrockId(BlockState.fromString("minecraft:red_shrub"))));
        assertNull(blocks.blockFriction(Integer.MIN_VALUE));
        final var view = new NativeBlockView();
        final var buffer = Unpooled.buffer();
        try {
            view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, 0));
            NativeBlockIdentifiers.TYPE.write(buffer, new NativeBlockIdentifiers.Dictionary(0, names));
            view.accept(NativeBlockIdentifiers.TYPE.read(buffer));
            final int ice = blocks.bedrockId(BlockState.fromString("minecraft:ice"));
            final int stone = blocks.bedrockId(BlockState.fromString("minecraft:stone"));
            view.accept(new NativeBlockIdentifiers.Section(0, 0, 0, 0, 0, NativeBlockSection.create(index -> ice)));
            view.accept(new NativeBlockIdentifiers.Update(0, new BlockPosition(0, 0, 0), 1, stone));
            assertEquals(0x3F7AE148, Float.floatToRawIntBits(view.state(0, 0, 0, 0).friction()));
            assertEquals(0x3F19999A, Float.floatToRawIntBits(view.state(0, 0, 0, 1).friction()));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void preservesUnknownDefaultsAndStrictNativeFloatDecoding() throws Exception {
        final CompoundTag components = new CompoundTag();
        assertNull(NativeBlockFriction.explicit(components));
        final CompoundTag friction = new CompoundTag();
        components.put("minecraft:friction", friction);
        assertEquals(1F, NativeBlockFriction.explicit(components));
        friction.put("value", new DoubleTag(0.4));
        assertEquals(1F, NativeBlockFriction.explicit(components));
        friction.putFloat("value", 1.25F);
        assertEquals(-0.25F, NativeBlockFriction.explicit(components));
        final var buffer = Unpooled.buffer();
        try {
            final var dictionary = new NativeBlockIdentifiers.Dictionary(0, List.of(
                    new NativeBlockIdentifiers.Name(1, "test:unknown", Map.of(), -1),
                    new NativeBlockIdentifiers.Name(2, "test:explicit", Map.of(), -1, -0.25F)));
            NativeBlockIdentifiers.TYPE.write(buffer, dictionary);
            assertEquals(dictionary, NativeBlockIdentifiers.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsOldIdentityMessagesBeforeReadingTheirDictionaryBody() {
        final var buffer = Unpooled.buffer();
        try {
            Types.VAR_INT.writePrimitive(buffer, 4);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            final var failure = assertThrows(IllegalArgumentException.class, () -> NativeBlockIdentifiers.TYPE.read(buffer));
            assertEquals("Unsupported native block identity message", failure.getMessage());
        } finally {
            buffer.release();
        }
    }

    private static BedrockBlockState nativeState(final String identifier) {
        final CompoundTag tag = new CompoundTag();
        tag.putString("name", identifier);
        tag.put("states", new CompoundTag());
        return BedrockBlockState.fromNbt(tag);
    }

    private static BlockStateRewriter register(final CompoundTag definition, final boolean loaded) throws Exception {
        return register(definition, loaded, "test:block");
    }

    private static BlockStateRewriter register(final CompoundTag definition, final boolean loaded, final String identifier) throws Exception {
        final BlockState air = BlockState.fromString("minecraft:air");
        final BlockState stone = BlockState.fromString("minecraft:stone");
        final Set<BedrockBlockState> nativeStates = new HashSet<>();
        final Map<BlockState, BlockState> mappings = new HashMap<>();
        for (final String name : List.of("air", "info_update", "unknown", "stone", "ice", "packed_ice", "frosted_ice",
                "blue_ice", "slime", "honey_block", "red_shrub")) {
            final BedrockBlockState state = nativeState("minecraft:" + name);
            nativeStates.add(state);
            mappings.put(state, name.equals("air") ? air : stone);
        }
        final var replacements = Map.<String, Object>of(
                "javaBlockStates", HashBiMap.create(Map.of(air, 0, stone, 1, BlockState.fromString("minecraft:note_block"), 2)),
                "bedrockBlockStates", nativeStates,
                "bedrockToJavaBlockStates", mappings,
                "bedrockCustomBlockTags", Map.of(), "bedrockLegacyBlocks", HashBiMap.create(),
                "bedrockLegacyBlockStates", new Int2ObjectOpenHashMap<>(), "dataDrivenBedrockBlocks", Set.of("minecraft:red_shrub"));
        final Map<String, Object> previous = new HashMap<>();
        final var platform = ViaBedrock.class.getDeclaredField("platform");
        platform.setAccessible(true);
        final Object oldPlatform = platform.get(null);
        try {
            final var supplied = mock(ViaBedrockPlatform.class);
            when(supplied.getLogger()).thenReturn(Logger.getAnonymousLogger());
            platform.set(null, supplied);
            for (final var entry : replacements.entrySet()) {
                final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(entry.getKey());
                field.setAccessible(true);
                previous.put(entry.getKey(), field.get(BedrockProtocol.MAPPINGS));
                field.set(BedrockProtocol.MAPPINGS, entry.getValue());
            }
            final var resources = new ResourcePackStorage(List.of());
            if (loaded) {
                resources.setLoadedOnJavaClient();
            }
            final var blocks = new BlockStateRewriter(new BlockProperties[]{new BlockProperties(identifier, definition), new BlockProperties("minecraft:red_shrub", definition)}, false, resources);
            assertTrue(resources.getCustomBlockVisuals().isEmpty());
            return blocks;
        } finally {
            for (final var entry : previous.entrySet()) {
                final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(entry.getKey());
                field.setAccessible(true);
                field.set(BedrockProtocol.MAPPINGS, entry.getValue());
            }
            platform.set(null, oldPlatform);
        }
    }

    private static CompoundTag components(final float value) {
        final CompoundTag result = new CompoundTag();
        final CompoundTag friction = new CompoundTag();
        friction.putFloat("value", value);
        result.put("minecraft:friction", friction);
        return result;
    }

}
