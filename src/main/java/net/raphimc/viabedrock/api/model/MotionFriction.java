/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

/** Native post-collision motion cutoff, before the retained friction is applied. */
public final class MotionFriction {

    private MotionFriction() {
    }

    public static boolean belowCutoff(final float velocity) {
        return Math.abs(velocity) <= 0x1.0p-23F;
    }

    public static float apply(final float velocity, final float friction) {
        // Select the multiplier first, retaining the native signed zero and NaN behavior.
        return (belowCutoff(velocity) ? 0F : friction) * velocity;
    }

}
