/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.model.Position3f;

/** Native 1.26.51 geyser movement using the player's current block column. */
public final class GeyserMovement {

    private static final float[] SPEED_LIMITS = {0.4F, 0.5F, 0.6F, 0.7F};

    /** Native sulfur ticker admission uses actor overlap, independently of the body-center lift query. */
    public static boolean admits(final Position3f minimum, final Position3f maximum, final int x, final int y,
                                 final int z, final BlockAccess blocks) {
        if (!blocks.cell(x, y, z).erupting()) {
            return false;
        }
        final int depth = waterDepth(x, y, z, blocks);
        return depth != 0 && maximum.x() > (float) x && minimum.x() < (float) (x + 1)
                && maximum.y() > (float) y && minimum.y() < (float) (y + depth * 6)
                && maximum.z() > (float) z && minimum.z() < (float) (z + 1);
    }

    public static float calculate(final Position3f minimum, final Position3f maximum, final float verticalMotion,
                                  final boolean boosted, final boolean flying, final BlockAccess blocks) {
        if (!boosted || flying) {
            return verticalMotion;
        }
        final int x = coordinate((maximum.x() - minimum.x()) * 0.5F + minimum.x());
        int y = coordinate(minimum.y());
        final int z = coordinate((maximum.z() - minimum.z()) * 0.5F + minimum.z());
        // Native queries 24 cells, then considers the following cell even when none collided.
        for (int distance = 0; distance < 24; distance++) {
            if (blocks.cell(x, y, z).colliding()) {
                break;
            }
            y--;
        }
        if (!blocks.cell(x, y, z).erupting()) {
            return verticalMotion;
        }
        final int depth = waterDepth(x, y, z, blocks);
        if (depth != 0 && minimum.y() < (float) (y + depth * 6 + 1) && verticalMotion < SPEED_LIMITS[depth - 1]) {
            // The cap is checked before addition; native can overshoot it by this increment.
            return verticalMotion + 0.2F;
        }
        return verticalMotion;
    }

    private static int waterDepth(final int x, final int y, final int z, final BlockAccess blocks) {
        int depth = 0;
        for (int offset = 1; offset <= 4; offset++) {
            final Cell cell = blocks.cell(x, y + offset, z);
            if (!cell.mainSourceWater() && !(cell.extraSourceWater() && !cell.colliding())) {
                break;
            }
            depth = offset;
        }
        final Cell top = blocks.cell(x, y + depth + 1, z);
        // Any source liquid rejects the cap, including lava. Flowing liquid does not.
        if (depth == 0 || top.sourceLiquid() || top.colliding()) {
            return 0;
        }
        return depth;
    }

    private static int coordinate(final float value) {
        final float floor = (float) Math.floor(value);
        // Match the x64 float-to-int conversion rather than Java's saturating conversion.
        return !Float.isFinite(floor) || floor >= 0x1p31F || floor < -0x1p31F ? Integer.MIN_VALUE : (int) floor;
    }

    private GeyserMovement() {
    }

    @FunctionalInterface
    public interface BlockAccess {
        Cell cell(int x, int y, int z);
    }

    public record Cell(boolean colliding, boolean erupting, boolean mainSourceWater, boolean extraSourceWater, boolean sourceLiquid) {
    }

}
