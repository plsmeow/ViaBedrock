/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.chunks.ChunkSection;
import com.viaversion.viaversion.api.minecraft.chunks.DataPalette;
import com.viaversion.viaversion.api.minecraft.chunks.DataPaletteImpl;
import net.raphimc.viabedrock.api.chunk.datapalette.BedrockDataPalette;
import net.raphimc.viabedrock.api.model.BlockState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectedBlockShapeCandidatesTest {

    private static final List<BlockState> STATES = List.of(
            BlockState.fromString("minecraft:air"),
            BlockState.fromString("minecraft:stone"),
            BlockState.fromString("minecraft:oak_fence[east=false,north=false,south=false,waterlogged=false,west=false]"),
            BlockState.fromString("minecraft:oak_fence[east=false,north=false,south=false,waterlogged=true,west=false]"),
            BlockState.fromString("minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]"),
            BlockState.fromString("minecraft:oak_stairs[facing=west,half=bottom,shape=straight,waterlogged=true]"),
            BlockState.fromString("minecraft:redstone_wire[east=none,north=none,power=0,south=none,west=none]"));

    @Test
    void candidatePassMatchesExhaustivePositionsForBothPaletteOrdersAndEveryBorder() {
        final Random random = new Random(90210);
        for (int sample = 0; sample < 12; sample++) {
            for (final DataPalette palette : List.of(new BedrockDataPalette(), new DataPaletteImpl(ChunkSection.SIZE))) {
                palette.addId(0);
                // Retain unused and repeated palette entries; neither should add candidates.
                palette.addId(6);
                palette.addId(0);
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            palette.setIdAt(x, y, z, random.nextInt(16) == 0 ? random.nextInt(STATES.size()) : 1);
                        }
                    }
                }
                for (final int[] bounds : new int[][]{{0, 16, 0, 16}, {15, 16, 0, 16}, {0, 1, 0, 16}, {0, 16, 15, 16}, {0, 16, 0, 1}}) {
                    final List<Integer> expected = new ArrayList<>();
                    for (int y = 0; y < 16; y++) {
                        for (int z = bounds[2]; z < bounds[3]; z++) {
                            for (int x = bounds[0]; x < bounds[1]; x++) {
                                if (ConnectedBlockShapes.isConnected(STATES.get(palette.idAt(x, y, z)))) {
                                    expected.add((y << 8) | (z << 4) | x);
                                }
                            }
                        }
                    }
                    final List<Integer> actual = new ArrayList<>();
                    ConnectedBlockShapes.forEachCandidate(palette,
                            id -> ConnectedBlockShapes.isConnected(STATES.get(id)),
                            bounds[0], bounds[1], bounds[2], bounds[3], actual::add);
                    assertEquals(expected, actual);
                }
            }
        }
    }

    @Test
    void remappedOutputsMatchExhaustiveShapesWhileUpdatesAppendPaletteEntries() {
        final Random random = new Random(8317);
        for (int sample = 0; sample < 12; sample++) {
            final DataPalette palette = new DataPaletteImpl(ChunkSection.SIZE);
            final int[] original = new int[ChunkSection.SIZE];
            final List<BlockState> states = new ArrayList<>(STATES);
            final Map<BlockState, Integer> ids = new HashMap<>();
            for (int id = 0; id < states.size(); id++) {
                ids.put(states.get(id), id);
            }
            palette.addId(0);
            for (int local = 0; local < original.length; local++) {
                original[local] = random.nextInt(STATES.size());
                palette.setIdAt(local & 15, local >> 8, (local >> 4) & 15, original[local]);
            }
            final int[] expected = original.clone();
            for (int local = 0; local < expected.length; local++) {
                final BlockState state = states.get(original[local]);
                if (!ConnectedBlockShapes.isConnected(state)) {
                    continue;
                }
                final BlockPosition position = new BlockPosition(local & 15, local >> 8, (local >> 4) & 15);
                final BlockState shaped = ConnectedBlockShapes.shape(position, state, adjacent -> {
                    if (adjacent.x() < 0 || adjacent.x() >= 16 || adjacent.y() < 0 || adjacent.y() >= 16
                            || adjacent.z() < 0 || adjacent.z() >= 16) {
                        return STATES.get(0);
                    }
                    return STATES.get(original[(adjacent.y() << 8) | (adjacent.z() << 4) | adjacent.x()]);
                }, adjacent -> "stone".equals(adjacent.identifier()));
                expected[local] = ids.computeIfAbsent(shaped, key -> {
                    states.add(key);
                    return states.size() - 1;
                });
            }
            final int originalPaletteSize = palette.size();
            final AtomicInteger checks = new AtomicInteger();
            ConnectedBlockShapes.forEachCandidate(palette, id -> {
                checks.incrementAndGet();
                return ConnectedBlockShapes.isConnected(states.get(id));
            }, 0, 16, 0, 16, local -> palette.setIdAt(local & 15, local >> 8, (local >> 4) & 15, expected[local]));
            final int[] actual = new int[original.length];
            for (int local = 0; local < actual.length; local++) {
                actual[local] = palette.idAt(local & 15, local >> 8, (local >> 4) & 15);
            }
            assertArrayEquals(expected, actual);
            assertEquals(originalPaletteSize, checks.get());
            assertTrue(palette.size() > originalPaletteSize);
        }
    }

    @Test
    void irrelevantUniformAndMixedSectionsNeverReadBlockCoordinates() {
        final CountingPalette palette = new CountingPalette();
        palette.addId(0);
        final AtomicInteger checks = new AtomicInteger();
        ConnectedBlockShapes.forEachCandidate(palette, id -> {
            checks.incrementAndGet();
            return ConnectedBlockShapes.isConnected(STATES.get(id));
        }, 0, 16, 0, 16, ignored -> {
            throw new AssertionError("Ordinary blocks must not be updated");
        });
        assertEquals(1, checks.get());
        assertEquals(0, palette.coordinateReads);
        palette.setIdAt(3, 7, 11, 1);
        checks.set(0);
        ConnectedBlockShapes.forEachCandidate(palette, id -> {
            checks.incrementAndGet();
            return ConnectedBlockShapes.isConnected(STATES.get(id));
        }, 15, 16, 0, 16, ignored -> {
            throw new AssertionError("Ordinary border blocks must not be updated");
        });
        assertEquals(2, checks.get());
        assertEquals(0, palette.coordinateReads);
    }

    private static final class CountingPalette extends BedrockDataPalette {

        private int coordinateReads;

        @Override
        public int paletteIndexAt(final int coordinate) {
            this.coordinateReads++;
            return super.paletteIndexAt(coordinate);
        }

    }

}
