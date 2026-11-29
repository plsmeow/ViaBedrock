/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.ParticleType;
import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The client's Border Block animation. Each client tick, the native block animation pass picks
 * {@value #SAMPLES} random blocks near the player and animates each one. A Border Block then adds
 * one to five pairs of border dust particles while the showBorderEffect game rule is on.
 */
public final class BorderBlockAnimation {

    /** The native pass animates only its first 100 samples. */
    public static final int SAMPLES = 100;
    /** Each axis offset is {@code random % RANGE - random % RANGE}. */
    public static final int RANGE = 16;

    private BorderBlockAnimation() {
    }

    /** Returns the particles that one client tick adds around {@code center}. */
    public static List<Particle> tick(final Position3f center, final Random random, final BorderBlocks blocks) {
        final List<Particle> particles = new ArrayList<>();
        for (int i = 0; i < SAMPLES; i++) {
            // The native sample adds the integer offsets to the float position and truncates toward zero.
            final int x = (int) (center.x() + offset(random));
            final int y = (int) (center.y() + offset(random));
            final int z = (int) (center.z() + offset(random));
            if (blocks.isBorderBlock(x, y, z)) {
                animate(x, y, z, random, particles);
            }
        }
        return particles;
    }

    static void animate(final int x, final int y, final int z, final Random random, final List<Particle> particles) {
        final int pairs = random.nextInt(5) + 1;
        for (int i = 0; i < pairs; i++) {
            final float px = x + 0.4F + random.nextFloat() * 0.2F;
            final float py = y + 0.7F + random.nextFloat() * 0.3F;
            final float pz = z + 0.4F + random.nextFloat() * 0.2F;
            particles.add(new Particle(ParticleType.RisingBorderDust, new Position3f(px, py, pz)));
            particles.add(new Particle(ParticleType.FallingBorderDust, new Position3f(px, py - 1F, pz)));
        }
    }

    private static int offset(final Random random) {
        return random.nextInt(RANGE) - random.nextInt(RANGE);
    }

    @FunctionalInterface
    public interface BorderBlocks {

        boolean isBorderBlock(int x, int y, int z);

    }

    /** A native legacy particle. Rising dust moves up and falling dust moves down from one block lower. */
    public record Particle(ParticleType type, Position3f position) {
    }

}
