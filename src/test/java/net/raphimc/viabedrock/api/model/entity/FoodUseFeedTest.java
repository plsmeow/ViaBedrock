/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class FoodUseFeedTest {

    @Test
    void aBreadUseSendsFeedEveryFourTicksFromTheEighth() {
        // A native 1.26.60.5 client eating bread sent FEED 0.39 s after the use and then every 0.2 s, seven times.
        final FoodUseFeed feed = new FoodUseFeed();
        feed.start(0x1050000);
        final List<Integer> ticks = new ArrayList<>();
        for (int tick = 1; tick <= 32; tick++) {
            if (feed.tick() != null) {
                ticks.add(tick);
            }
        }
        assertEquals(List.of(8, 12, 16, 20, 24, 28, 32), ticks);
    }

    @Test
    void releasingTheUseStopsFeed() {
        final FoodUseFeed feed = new FoodUseFeed();
        feed.start(0x1050000);
        for (int tick = 1; tick < 8; tick++) {
            feed.tick();
        }
        feed.stop();
        assertNull(feed.tick());
    }

}
