/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.google.common.collect.HashBiMap;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.chunks.Chunk;
import com.viaversion.viaversion.api.minecraft.chunks.PaletteType;
import com.viaversion.viaversion.libs.fastutil.ints.IntOpenHashSet;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.chunk.BedrockChunk;
import net.raphimc.viabedrock.api.chunk.datapalette.BedrockDataPalette;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSection;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSectionImpl;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.NativeBlockIdentifiers;
import net.raphimc.viabedrock.api.model.NativeBlockSection;
import net.raphimc.viabedrock.api.model.NativeBlockView;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

final class NativeFluidLayersTest {

    @Test
    void bubbleColumnsRemainWetThroughNativeDictionaryTransportAndReplacement() {
        final var blocks = mock(BlockStateRewriter.class, withSettings().stubOnly());
        when(blocks.blockState(100)).thenReturn(BlockState.fromString("minecraft:bubble_column[drag_down=0]"));
        when(blocks.blockState(101)).thenReturn(BlockState.fromString("minecraft:bubble_column[drag_down=1]"));
        when(blocks.javaId(100)).thenReturn(40);
        when(blocks.javaId(101)).thenReturn(41);
        when(blocks.fluidJavaId(anyInt())).thenCallRealMethod();
        final var view = new NativeBlockView();
        view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, 0));
        view.accept(new NativeBlockIdentifiers.Section(0, 0, 4, 0, 0, NativeBlockSection.create(index -> 0)));
        final var buffer = Unpooled.buffer();
        try {
            NativeBlockIdentifiers.TYPE.write(buffer, new NativeBlockIdentifiers.Dictionary(0, List.of(
                    new NativeBlockIdentifiers.Name(100, "minecraft:bubble_column", Map.of("drag_down", "0"), blocks.fluidJavaId(100)),
                    new NativeBlockIdentifiers.Name(101, "minecraft:bubble_column", Map.of("drag_down", "1"), blocks.fluidJavaId(101)))));
            view.accept(NativeBlockIdentifiers.TYPE.read(buffer));
            final var position = new BlockPosition(0, 65, 3);
            view.accept(new NativeBlockIdentifiers.Update(0, position, 0, 100));
            assertEquals(40, view.fluidJavaId(0, 65, 3));
            view.accept(new NativeBlockIdentifiers.Update(0, position, 0, 101));
            assertEquals(41, view.fluidJavaId(0, 65, 3));
            view.accept(new NativeBlockIdentifiers.Update(0, position, 0, 0));
            assertEquals(-1, view.fluidJavaId(0, 65, 3));
        } finally {
            buffer.release();
        }
    }

    @Test
    void keepsSecondaryOnlyFluidSectionsVisibleAndUpdatesTheirCounts() throws Exception {
        final var javaStates = HashBiMap.<BlockState, Integer>create();
        javaStates.put(BlockState.fromString("minecraft:air"), ProtocolConstants.JAVA_AIR_ID);
        for (int depth = 0; depth < 16; depth++) {
            javaStates.put(BlockState.fromString("minecraft:water[level=" + depth + "]"), depth + 1);
            javaStates.put(BlockState.fromString("minecraft:lava[level=" + depth + "]"), depth + 17);
        }
        final var previous = replaceMappings(Map.of(
                "javaBlockStates", javaStates,
                "javaFluidBlockStates", new IntOpenHashSet(IntStream.rangeClosed(1, 32).toArray()),
                "javaHeightMapBlockStates", Map.of("motion_blocking", new IntOpenHashSet()),
                "javaBiomes", HashBiMap.create(Map.of("the_void", 0))));
        try {
            final int air = -128;
            final var nativeStates = new HashMap<Integer, BlockState>();
            final var javaIds = new HashMap<Integer, Integer>();
            javaIds.put(air, ProtocolConstants.JAVA_AIR_ID);
            final var blocks = mock(BlockStateRewriter.class, withSettings().stubOnly());
            when(blocks.blockState(anyInt())).thenAnswer(call -> nativeStates.get(call.<Integer>getArgument(0)));
            when(blocks.javaId(anyInt())).thenAnswer(call -> javaIds.getOrDefault(call.<Integer>getArgument(0), -1));
            when(blocks.fluidJavaId(anyInt())).thenCallRealMethod();
            final var user = mock(UserConnection.class);
            when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
            final var chunks = mock(ChunkTracker.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).stubOnly());
            doReturn(user).when(chunks).user();
            doReturn(air).when(chunks).bedrockAirId();
            final var height = ChunkTracker.class.getDeclaredField("worldHeight");
            height.setAccessible(true);
            height.set(chunks, 16);
            final var remap = ChunkTracker.class.getDeclaredMethod("remapChunk", BedrockChunk.class);
            remap.setAccessible(true);
            int nativeId = 100;
            for (final String identifier : new String[]{"water", "flowing_water", "lava", "flowing_lava"}) {
                for (int depth = 0; depth < 16; depth++, nativeId++) {
                    final int javaId = (identifier.endsWith("water") ? 1 : 17) + depth;
                    nativeStates.put(nativeId, BlockState.fromString("minecraft:" + identifier + "[liquid_depth=" + depth + "]"));
                    javaIds.put(nativeId, javaId);
                    final var section = new BedrockChunkSectionImpl();
                    final var primary = new BedrockDataPalette();
                    primary.addId(air);
                    final var secondary = new BedrockDataPalette();
                    secondary.addId(nativeId);
                    section.addPalette(PaletteType.BLOCKS, primary);
                    section.addPalette(PaletteType.BLOCKS, secondary);
                    final var source = new BedrockChunk(-2, -3, new BedrockChunkSection[]{section});
                    final var full = ((Chunk) remap.invoke(chunks, source)).getSections()[0];
                    assertEquals(4096, full.getNonAirBlocksCount());
                    assertEquals(4096, full.getFluidCount());
                    assertEquals(javaId, full.palette(PaletteType.BLOCKS).idAt(4095));
                    assertEquals(javaId, chunks.getJavaBlockState(section, 3, 7, 11));
                    secondary.setIdAt(3, 7, 11, air);
                    final var changed = ((Chunk) remap.invoke(chunks, source)).getSections()[0];
                    assertEquals(4095, changed.getNonAirBlocksCount());
                    assertEquals(4095, changed.getFluidCount());
                    assertEquals(ProtocolConstants.JAVA_AIR_ID, changed.palette(PaletteType.BLOCKS).idAt(3, 7, 11));
                    assertEquals(ProtocolConstants.JAVA_AIR_ID, chunks.getJavaBlockState(section, 3, 7, 11));
                    assertEquals(javaId, chunks.getJavaBlockState(section, 4, 7, 11));
                }
            }
            nativeStates.put(99, BlockState.fromString("minecraft:bedrock"));
            javaIds.put(99, 33);
            assertEquals(-1, blocks.fluidJavaId(99));
            assertEquals(-1, blocks.fluidJavaId(Integer.MIN_VALUE));
        } finally {
            replaceMappings(previous);
        }
    }

    private static Map<String, Object> replaceMappings(final Map<String, ?> values) throws Exception {
        final Map<String, Object> previous = new HashMap<>();
        for (final var entry : values.entrySet()) {
            final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(entry.getKey());
            field.setAccessible(true);
            previous.put(entry.getKey(), field.get(BedrockProtocol.MAPPINGS));
            field.set(BedrockProtocol.MAPPINGS, entry.getValue());
        }
        return previous;
    }

}
