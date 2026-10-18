/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.api.model.CameraPose.Vector;

/** Fixed-boom orientation and attachment space, independent of orbit input and actor yaw. */
final class CameraFixedBoom {

    private CameraFixedBoom() {
    }

    static Vector offset(final float radius, final float pitch, final float yaw) {
        // Native uses a stored upper-pitch polar constant and computes the lower boundary separately.
        final float polar = pitch > 89.9F ? .0017453432083129883F
                : -(Math.max(pitch, -89.9F) * CameraPose.DEGREES - CameraPose.PI * .5F);
        final float azimuth = yaw * CameraPose.DEGREES;
        final float sine = (float) Math.sin(polar);
        return new Vector((float) Math.cos(azimuth) * radius * sine,
                (float) Math.cos(polar) * radius, (float) Math.sin(azimuth) * radius * sine);
    }

    static float attachmentYaw(final float yaw) {
        float wrapped = ((yaw + 90F) + 180F) % 360F;
        if (wrapped < 0) {
            wrapped += 360F;
        }
        return wrapped - 180F;
    }

}
