/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import net.raphimc.viabedrock.api.resourcepack.ui.HudToastUi;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Orders ToastRequest toasts like the 1.26.60.5 ToastManager: first in, first out, one popup at a time. A toast
 * slides out once 3 s have passed since it started showing, the default toast duration including the slide-in,
 * and the next toast starts after the 0.4 s slide-out ends.
 */
public final class NativeToastQueue implements StorableObject {

    public static final int DISPLAY_TICKS = 60;
    public static final int SLIDE_OUT_TICKS = 8;
    // The native queue has no limit. This bound only protects the proxy from a server that floods toasts.
    private static final int MAX_QUEUED = 1024;

    private final Deque<Toast> queued = new ArrayDeque<>();
    private Toast current;
    private HudToastUi.Phase phase;
    private int elapsed;

    /** Queues a toast. Returns the toast to show now when no toast is on screen. */
    public Step add(final Toast toast) {
        if (this.queued.size() >= MAX_QUEUED) {
            return null;
        }
        this.queued.addLast(toast);
        return this.current == null ? this.next() : null;
    }

    /** Advances one tick. Returns the phase change to present, or null when the screen keeps its toast. */
    public Step tick() {
        if (this.current == null) {
            return this.next();
        }
        this.elapsed++;
        if (this.phase == HudToastUi.Phase.IN && this.elapsed >= DISPLAY_TICKS) {
            this.phase = HudToastUi.Phase.OUT;
            this.elapsed = 0;
            return new Step(this.current, HudToastUi.Phase.OUT);
        }
        if (this.phase == HudToastUi.Phase.OUT && this.elapsed >= SLIDE_OUT_TICKS) {
            // The native manager takes the next toast on its following update.
            this.current = null;
        }
        return null;
    }

    private Step next() {
        this.current = this.queued.pollFirst();
        if (this.current == null) {
            return null;
        }
        this.phase = HudToastUi.Phase.IN;
        this.elapsed = 0;
        return new Step(this.current, HudToastUi.Phase.IN);
    }

    public record Toast(String title, String content) {
    }

    public record Step(Toast toast, HudToastUi.Phase phase) {

        /** The frontend keeps a scene until core replaces it, so the slide-in scene outlives the deadline. */
        public int ticks() {
            return this.phase == HudToastUi.Phase.IN ? DISPLAY_TICKS + SLIDE_OUT_TICKS : SLIDE_OUT_TICKS;
        }

    }

}
