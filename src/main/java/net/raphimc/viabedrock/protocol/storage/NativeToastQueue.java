/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import net.raphimc.viabedrock.api.resourcepack.ui.HudToastUi;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Orders toasts like the 1.26.60.5 ToastManager: first in, first out, one popup at a time. A toast
 * slides out once its display time has passed since it started showing, and the next toast starts after the
 * 0.4 s slide-out ends. A ToastRequest toast shows for the 3 s default duration including the slide-in.
 */
public final class NativeToastQueue implements StorableObject {

    public static final int DISPLAY_TICKS = 60;
    public static final int SLIDE_OUT_TICKS = 8;
    // The native queue has no limit. This bound only protects the proxy from a server that floods toasts.
    private static final int MAX_QUEUED = 1024;

    private final Deque<Request> queued = new ArrayDeque<>();
    private Request current;
    private HudToastUi.Phase phase;
    private int elapsed;
    private int sceneAge;
    private int displayTicks;
    private int cycleElapsed;

    /** Queues a toast. Returns the toast to show now, or an update of the shown toast after a merge. */
    public Step add(final Request request) {
        if (request instanceof RecipeUnlock recipes) {
            // ToastManager::push (0x140fa39a0) merges into the shown recipe toast unless it is sliding out,
            // then into the first queued one.
            if (this.current instanceof RecipeUnlock shown && this.phase == HudToastUi.Phase.IN) {
                shown.append(recipes);
                this.elapsed = 0;
                this.cycleElapsed = 0;
                this.displayTicks = shown.restart();
                return this.update();
            }
            for (final Request waiting : this.queued) {
                if (waiting instanceof RecipeUnlock queuedRecipes) {
                    queuedRecipes.append(recipes);
                    return null;
                }
            }
        }
        if (this.queued.size() >= MAX_QUEUED) {
            return null;
        }
        this.queued.addLast(request);
        return this.current == null ? this.next() : null;
    }

    /** Advances one tick. Returns the change to present, or null when the screen keeps its toast. */
    public Step tick() {
        if (this.current == null) {
            return this.next();
        }
        this.elapsed++;
        this.sceneAge++;
        if (this.phase == HudToastUi.Phase.IN && this.elapsed >= this.displayTicks) {
            this.phase = HudToastUi.Phase.OUT;
            this.elapsed = 0;
            return new Step(this.current, HudToastUi.Phase.OUT);
        }
        if (this.phase == HudToastUi.Phase.IN && this.current instanceof RecipeUnlock recipes
                && ++this.cycleElapsed * 50 > recipes.intervalMillis()) {
            this.cycleElapsed = 0;
            if (recipes.advance()) {
                return this.update();
            }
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
        this.sceneAge = 0;
        this.cycleElapsed = 0;
        this.displayTicks = this.current instanceof RecipeUnlock recipes ? recipes.restart() : DISPLAY_TICKS;
        return new Step(this.current, HudToastUi.Phase.IN, false, this.displayTicks + SLIDE_OUT_TICKS);
    }

    /** The frontend counts a replaced scene's lifetime from its slide-in, so updates keep that origin. */
    private Step update() {
        return new Step(this.current, HudToastUi.Phase.IN, true, this.sceneAge + this.displayTicks - this.elapsed + SLIDE_OUT_TICKS);
    }

    public sealed interface Request permits Toast, RecipeUnlock {
    }

    public record Toast(String title, String content) implements Request {
    }

    /**
     * A toast type 13 recipe toast. The 1.26.60.5 recipe toast data (0x140fa14bc) cycles one entry every 800 ms,
     * or every 400 ms for more than 4 entries, through at most 30 entries, then stops on the 31st. It shows for
     * the entries' cycle time, at least 3195 ms. A cycle longer than 12 s shows for 13.5 s instead (0x140f99b50).
     */
    public static final class RecipeUnlock implements Request {

        public static final int SHOWN_ENTRIES = 30;

        private final List<String> items = new ArrayList<>();
        private int index;

        public RecipeUnlock(final List<String> items) {
            this.items.addAll(items);
        }

        /** The Java item id of each entry's first recipe result, in unlock order. */
        public List<String> items() {
            return List.copyOf(this.items);
        }

        public int index() {
            return this.index;
        }

        /** The number of entries left out of the cycle, shown as "+N more recipes" on the last cycle entry. */
        public int moreRecipes() {
            return this.index == SHOWN_ENTRIES && this.items.size() > SHOWN_ENTRIES ? this.items.size() - SHOWN_ENTRIES : 0;
        }

        int intervalMillis() {
            return this.items.size() > 4 ? 400 : 800;
        }

        private void append(final RecipeUnlock recipes) {
            this.items.addAll(recipes.items);
        }

        private int restart() {
            this.index = 0;
            return this.displayTicks();
        }

        private int displayTicks() {
            final long cycle = (long) this.items.size() * this.intervalMillis();
            final long millis = cycle < 3195 ? 3195 : cycle > 12000 ? 13500 : cycle;
            // The native manager hides the toast on the first update after its deadline.
            return (int) (millis / 50 + 1);
        }

        private boolean advance() {
            if (this.items.size() > SHOWN_ENTRIES && this.index == SHOWN_ENTRIES || this.items.size() < 2) {
                return false;
            }
            this.index = (this.index + 1) % this.items.size();
            return true;
        }

    }

    /** One scene to present. An update replaces the shown scene without restarting its slide-in. */
    public record Step(Request toast, HudToastUi.Phase phase, boolean update, int ticks) {

        public Step(final Request toast, final HudToastUi.Phase phase) {
            this(toast, phase, false, phase == HudToastUi.Phase.IN ? DISPLAY_TICKS + SLIDE_OUT_TICKS : SLIDE_OUT_TICKS);
        }

    }

}
