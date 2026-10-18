/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;

/** ContainerOpen packets that wait for the subchunk at their position, in arrival order. */
final class DeferredContainerOpens {

    private final Map<SubChunk, List<byte[]>> opens = new LinkedHashMap<>();

    void defer(final int chunkX, final int subChunkY, final int chunkZ, final byte[] packet) {
        this.opens.computeIfAbsent(new SubChunk(chunkX, subChunkY, chunkZ), key -> new ArrayList<>()).add(packet);
    }

    /** Removes and returns the opens of this chunk whose subchunk has loaded. */
    List<byte[]> takeLoaded(final int chunkX, final int chunkZ, final IntPredicate loadedSubChunk) {
        if (this.opens.isEmpty()) {
            return List.of();
        }
        final List<byte[]> loaded = new ArrayList<>();
        final var iterator = this.opens.entrySet().iterator();
        while (iterator.hasNext()) {
            final var entry = iterator.next();
            final SubChunk subChunk = entry.getKey();
            if (subChunk.chunkX == chunkX && subChunk.chunkZ == chunkZ && loadedSubChunk.test(subChunk.subChunkY)) {
                loaded.addAll(entry.getValue());
                iterator.remove();
            }
        }
        return loaded;
    }

    /** Native drops a deferred open when its chunk is no longer the one it waited for. */
    void forgetChunk(final int chunkX, final int chunkZ) {
        this.opens.keySet().removeIf(subChunk -> subChunk.chunkX == chunkX && subChunk.chunkZ == chunkZ);
    }

    /** Native erases a queued open when its subchunk reports an unloaded state. */
    void forgetSubChunk(final int chunkX, final int subChunkY, final int chunkZ) {
        this.opens.remove(new SubChunk(chunkX, subChunkY, chunkZ));
    }

    private record SubChunk(int chunkX, int subChunkY, int chunkZ) {
    }

}
