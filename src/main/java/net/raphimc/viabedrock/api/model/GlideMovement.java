/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.api.util.BedrockTrigonometry;
import net.raphimc.viabedrock.api.util.MoLangMath;
import net.raphimc.viabedrock.protocol.model.Position3f;

/** Native glide travel before collision resolution, with confirmed rocket boosts. */
public final class GlideMovement {

    private static final float RADIANS = (float) Math.PI / 180F;

    private GlideMovement() {
    }

    public static Position3f calculate(final Position3f motion, final float pitch, final float yaw,
                                      final float previousPitch, final float previousYaw, final boolean slowFalling, final boolean glideBoost) {
        final float viewYaw = (MoLangMath.minAngle(yaw - previousYaw) + previousYaw) * -RADIANS - (float) Math.PI;
        final float viewPitch = (MoLangMath.minAngle(pitch - previousPitch) + previousPitch) * -RADIANS;
        final float pitchCosine = -BedrockTrigonometry.cosine(viewPitch);
        final float lookX = BedrockTrigonometry.sine(viewYaw) * pitchCosine;
        final float lookY = BedrockTrigonometry.sine(viewPitch);
        final float lookZ = BedrockTrigonometry.cosine(viewYaw) * pitchCosine;
        final float horizontalLookSquared = lookX * lookX + lookZ * lookZ;
        final float horizontalLook = (float) Math.sqrt(horizontalLookSquared);
        final float horizontalSpeed = (float) Math.sqrt(motion.x() * motion.x() + motion.z() * motion.z());
        final float radians = pitch * RADIANS;
        final float cosine = BedrockTrigonometry.cosine(radians);
        final float lift = Math.min(1F, (float) Math.sqrt(lookY * lookY + lookX * lookX + lookZ * lookZ) / 0.4F) * cosine * cosine;
        float x = motion.x();
        float y = motion.y() - (0.75F * lift - 1F) * (slowFalling ? -0.01F : -0.08F);
        float z = motion.z();
        if (horizontalLookSquared > 0F && y < 0F) {
            // Native multiplies the vertical speed before lift; reversing these
            // float operations changes the result even with confirmed rocket boosts.
            final float descent = lift * (-0.1F * y);
            x += lookX * descent / horizontalLook;
            y += descent;
            z += lookZ * descent / horizontalLook;
        }
        if (radians < 0F) {
            final float ascent = BedrockTrigonometry.sine(radians) * horizontalSpeed * -0.04F;
            x -= ascent * lookX / horizontalLook;
            y += 3.2F * ascent;
            z -= ascent * lookZ / horizontalLook;
        }
        if (horizontalLookSquared > 0F) {
            x += (lookX / horizontalLook * horizontalSpeed - x) * 0.1F;
            z += (lookZ / horizontalLook * horizontalSpeed - z) * 0.1F;
        }
        if (glideBoost) {
            // Native sums the complete impulse before adding the entering motion.
            x += (1.5F * lookX - x) * 0.5F + lookX * 0.1F;
            y += (lookY * 1.5F - y) * 0.5F + lookY * 0.1F;
            z += (lookZ * 1.5F - z) * 0.5F + lookZ * 0.1F;
        }
        return new Position3f(x * 0.99F, y * 0.98F, z * 0.99F);
    }

}
