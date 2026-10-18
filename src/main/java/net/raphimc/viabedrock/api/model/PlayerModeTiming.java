/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

/** Exact input bindings for a native game-type event, including holes in retained history. */
public record PlayerModeTiming(long tick, long inputTick, long inputFrame, long historyStartTick,
                               long sourceFrame, long followingFrame) {

    public PlayerModeTiming {
        if (tick == 0 || inputFrame < 0 || sourceFrame < -1 || followingFrame < -1
                || sourceFrame > inputFrame || followingFrame > inputFrame
                || Long.compareUnsigned(tick, historyStartTick) < 0) {
            throw new IllegalArgumentException("Invalid player mode input binding");
        }
    }

    public MovementCorrectionTiming.Placement locate(final long oldest, final long completed) {
        if (oldest < 0 || completed < oldest || this.inputFrame > completed) {
            return null;
        }
        final long clock = this.inputTick + completed - this.inputFrame;
        final long firstTick = this.inputTick + oldest - this.inputFrame;
        if (Long.compareUnsigned(this.tick, firstTick) < 0) {
            return null;
        }
        if (this.tick == clock) {
            return completed == Long.MAX_VALUE ? null : new MovementCorrectionTiming.Placement(completed + 1, true, true);
        }
        // Do not invent a snapshot for a missing binding in already emitted auth input.
        long source = this.sourceFrame;
        long following = this.followingFrame;
        if (Long.compareUnsigned(this.tick, this.inputTick) > 0
                && Long.compareUnsigned(this.tick, clock) < 0) {
            source = this.inputFrame + (this.tick - this.inputTick);
            following = source + 1;
        } else if (this.tick == this.inputTick && completed > this.inputFrame) {
            source = this.inputFrame;
            following = source + 1;
        }
        if (source < oldest || source > completed) {
            return new MovementCorrectionTiming.Placement(completed, false, false);
        }
        if (following < oldest || following > completed) {
            return completed == Long.MAX_VALUE ? null : new MovementCorrectionTiming.Placement(completed + 1, true, true);
        }
        return new MovementCorrectionTiming.Placement(following, Long.compareUnsigned(this.tick, clock) < 0, false);
    }

}
