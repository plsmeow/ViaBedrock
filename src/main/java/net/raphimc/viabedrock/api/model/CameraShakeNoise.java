/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import java.util.Random;

/** Two-dimensional simplex noise with independent shuffled axes. */
final class CameraShakeNoise {

    private static final float SKEW = (float) ((Math.sqrt(3) - 1) / 2);
    private static final float UNSKEW = (float) ((3 - Math.sqrt(3)) / 6);
    private static final int[][] GRADIENTS = {
        {1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {1, 0}, {-1, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1},
        {0, 1}, {0, -1}
    };
    private final int[][] permutations = new int[3][512];

    CameraShakeNoise(final long seed) {
        final Random random = new Random(seed);
        for (final int[] p : this.permutations) {
            for (int i = 0; i < 256; i++) {
                p[i] = i;
            }
            for (int i = 0; i < 256; i++) {
                final int j = i + random.nextInt(256 - i);
                final int old = p[i];
                p[i] = p[j];
                p[j] = old;
                p[i + 256] = p[i];
            }
        }
    }

    float sample(final int axis, final float x, final float y) {
        return sample(this.permutations[axis], x, y);
    }

    static float sample(final int[] permutation, final float x, final float y) {
        final float skew = (x + y) * SKEW;
        final int i = floor(x + skew);
        final int j = floor(y + skew);
        final float unskew = (i + j) * UNSKEW;
        final float x0 = x - (i - unskew);
        final float y0 = y - (j - unskew);
        final int i1 = x0 > y0 ? 1 : 0;
        final int j1 = 1 - i1;
        final int ii = i & 255;
        final int jj = j & 255;
        return (corner(permutation[ii + permutation[jj]], x0, y0)
                        + corner(
                                permutation[ii + i1 + permutation[jj + j1]],
                                (x0 - i1) + UNSKEW,
                                (y0 - j1) + UNSKEW)
                        + corner(
                                permutation[ii + 1 + permutation[jj + 1]],
                                x0 - 1 + UNSKEW + UNSKEW,
                                y0 - 1 + UNSKEW + UNSKEW))
                * 70;
    }

    private static int floor(final float value) {
        return (int) value - (value <= 0 ? 1 : 0);
    }

    private static float corner(final int gradient, final float x, final float y) {
        final float weight = (.5F - x * x) - y * y;
        if (weight < 0) {
            return 0;
        }
        final int[] g = GRADIENTS[gradient % GRADIENTS.length];
        return (y * g[1] + x * g[0]) * weight * weight * weight * weight;
    }

}
