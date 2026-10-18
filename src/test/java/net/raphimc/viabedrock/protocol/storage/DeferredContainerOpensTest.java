/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeferredContainerOpensTest {

    @Test
    void releasesOnlyOpensWhoseSubchunkLoadedInArrivalOrder() {
        final DeferredContainerOpens opens = new DeferredContainerOpens();
        final byte[] first = {1};
        final byte[] waiting = {2};
        final byte[] second = {3};
        final byte[] otherChunk = {4};
        opens.defer(0, 4, 0, first);
        opens.defer(0, 5, 0, waiting);
        opens.defer(0, 4, 0, second);
        opens.defer(1, 4, 0, otherChunk);

        final List<byte[]> loaded = opens.takeLoaded(0, 0, subChunkY -> subChunkY == 4);
        assertEquals(2, loaded.size());
        assertSame(first, loaded.get(0));
        assertSame(second, loaded.get(1));
        assertTrue(opens.takeLoaded(0, 0, subChunkY -> subChunkY == 4).isEmpty());
        assertSame(waiting, opens.takeLoaded(0, 0, subChunkY -> true).getFirst());
        assertSame(otherChunk, opens.takeLoaded(1, 0, subChunkY -> true).getFirst());
    }

    @Test
    void unloadingTheChunkDropsItsWaitingOpens() {
        final DeferredContainerOpens opens = new DeferredContainerOpens();
        opens.defer(0, 4, 0, new byte[]{1});
        opens.forgetChunk(0, 0);
        assertTrue(opens.takeLoaded(0, 0, subChunkY -> true).isEmpty());
    }

    @Test
    void anUnloadedSubchunkDropsOnlyItsWaitingOpens() {
        final DeferredContainerOpens opens = new DeferredContainerOpens();
        opens.defer(0, 4, 0, new byte[]{1});
        opens.defer(0, 5, 0, new byte[]{2});
        opens.defer(1, 4, 0, new byte[]{3});

        opens.forgetSubChunk(0, 4, 0);
        assertTrue(opens.takeLoaded(0, 0, subChunkY -> subChunkY == 4).isEmpty());
        assertEquals(1, opens.takeLoaded(0, 0, subChunkY -> subChunkY == 5).size());
        assertEquals(1, opens.takeLoaded(1, 0, subChunkY -> subChunkY == 4).size());
    }

}
