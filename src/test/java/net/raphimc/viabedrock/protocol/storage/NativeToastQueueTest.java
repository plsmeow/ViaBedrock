/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import net.raphimc.viabedrock.api.resourcepack.ui.HudToastUi;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NativeToastQueueTest {

    @Test
    void toastsShowInOrderForThreeSecondsEachAndThenSlideOut() {
        final NativeToastQueue queue = new NativeToastQueue();
        final var first = new NativeToastQueue.Toast("first", "");
        final var second = new NativeToastQueue.Toast("second", "body");

        assertEquals(new NativeToastQueue.Step(first, HudToastUi.Phase.IN), queue.add(first));
        assertNull(queue.add(second), "a second toast waits for the first");
        for (int tick = 1; tick < 60; tick++) {
            assertNull(queue.tick());
        }
        assertEquals(new NativeToastQueue.Step(first, HudToastUi.Phase.OUT), queue.tick());
        for (int tick = 1; tick <= 8; tick++) {
            assertNull(queue.tick(), "the slide-out finishes before the next toast");
        }
        assertEquals(new NativeToastQueue.Step(second, HudToastUi.Phase.IN), queue.tick());
    }

}
