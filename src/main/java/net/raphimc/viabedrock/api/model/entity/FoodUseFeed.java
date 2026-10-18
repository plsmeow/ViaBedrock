/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

/**
 * The native client sends ActorEvent FEED for its own food use on input ticks 8, 12, 16 and so on after the use
 * starts, until the use ends. Servers rebroadcast the event so other clients draw the eating crumbs.
 */
public final class FoodUseFeed {

    static final int FIRST_TICK = 8;
    static final int INTERVAL = 4;

    private int data;
    private int ticks = -1;

    /**
     * Starts a food use.
     *
     * @param data the eaten item as {@code runtime id << 16 | aux}, the FEED event data
     */
    public void start(final int data) {
        this.data = data;
        this.ticks = 0;
    }

    public void stop() {
        this.ticks = -1;
    }

    /** Advances one input tick and returns the FEED data to send on this tick, or null. */
    public Integer tick() {
        if (this.ticks < 0) {
            return null;
        }
        this.ticks++;
        return this.ticks >= FIRST_TICK && this.ticks % INTERVAL == 0 ? this.data : null;
    }

}
