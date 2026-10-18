/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import net.raphimc.viabedrock.api.util.BedrockTrigonometry;

/** Native odd-tick position/facing cache. Input producers must supply native actor components. */
public final class CameraAimAssistFrame {

    private Sample sample = new Sample(Vector.ZERO, Vector.ZERO, Vector.ZERO, false);

    public Sample sample() {
        return this.sample;
    }

    public void capture(final int tick, final Input input) {
        if ((tick & 1) == 0) {
            return;
        }
        final Vector position = input.position();
        final Vector optionalEye = input.eye(position);
        final Vector eye = optionalEye == null ? position : optionalEye;
        final Rotation rotation = input.rotation();
        final float yaw = wrapped(rotation.current.yaw, rotation.previous.yaw) * -CameraPose.DEGREES - CameraPose.PI;
        final float pitch = wrapped(rotation.current.pitch, rotation.previous.pitch) * -CameraPose.DEGREES;
        final float horizontal = -BedrockTrigonometry.cosine(pitch);
        final var direction = new Vector(horizontal * BedrockTrigonometry.sine(yaw), BedrockTrigonometry.sine(pitch), horizontal * BedrockTrigonometry.cosine(yaw));
        this.sample = new Sample(eye, direction, position, input.liquid(coordinate(eye.x()), coordinate(eye.y()), coordinate(eye.z())));
    }

    /** The native full-step wrapped rotation retains float cancellation against the previous angle. */
    private static float wrapped(final float current, final float previous) {
        float delta = ((current - previous) + 180F) % 360F;
        if (delta < 0) {
            delta += 360F;
        }
        return (delta - 180F) + previous;
    }

    private static int coordinate(final float value) {
        final float floor = (float) Math.floor(value);
        return floor >= -0x1p31F && floor < 0x1p31F ? (int) floor : Integer.MIN_VALUE;
    }

    /** Interaction uses the state-vector origin, independently of the cached eye used to find targets. */
    public static Angles interaction(final Angles current, final Vector origin, final Vector selected) {
        if (selected == null) {
            return current;
        }
        final float dx = selected.x() - origin.x();
        final float dy = selected.y() - origin.y();
        final float dz = selected.z() - origin.z();
        final float horizontal = (float) Math.sqrt(dz * dz + dx * dx);
        final float yaw = (float) Math.atan2(dz, dx) * 57.295776F - 90F;
        final float pitch = (float) Math.atan2(dy, horizontal) * -57.295776F;
        return new Angles(pitch, yaw);
    }

    public interface Input {
        Vector position();

        /** Return null when the native optional eye producer has no result. */
        Vector eye(Vector position);

        Rotation rotation();

        boolean liquid(int x, int y, int z);
    }

    public record Angles(float pitch, float yaw) {
        public Angles {
            if (!Float.isFinite(pitch) || !Float.isFinite(yaw)) {
                throw new IllegalArgumentException("Invalid aim-assist rotation");
            }
        }
    }

    public record Rotation(Angles current, Angles previous) {
    }

    public record Sample(Vector eye, Vector direction, Vector interactionOrigin, boolean inLiquid) {
    }

}
