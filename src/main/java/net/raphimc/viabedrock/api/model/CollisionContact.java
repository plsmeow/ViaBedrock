/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.List;

/** Native separated-axis contact clipping and bounded ActorMove overlap recovery. */
public final class CollisionContact {

    private static final float CONTACT_EPSILON = 0.000001F;

    private CollisionContact() {
    }

    /**
     * Resolves Y, X, then Z using native float stores when an initial overlap fits the supplied per-axis allowance.
     * Returns null otherwise so a caller can retain its ordinary contact path and its precise face boundaries.
     */
    public static Position3f recover(final Box body, final Position3f requested, final List<Box> obstacles,
                                     final Position3f allowance) {
        boolean admitted = false;
        for (final Box obstacle : obstacles) {
            final Overlap overlap = overlap(obstacle, body);
            if (overlap != null && overlap.depth <= component(allowance, overlap.axis)) {
                admitted = true;
                break;
            }
        }
        if (!admitted) {
            return null;
        }
        Box moving = body;
        Position3f result = Position3f.ZERO;
        for (final int axis : new int[]{1, 0, 2}) {
            Position3f motion = with(Position3f.ZERO, axis, component(requested, axis));
            // Native 0x14332bb10 visits the captured collider vector backwards on every axis pass.
            for (int i = obstacles.size() - 1; i >= 0; i--) {
                final Box obstacle = obstacles.get(i);
                final Overlap overlap = overlap(obstacle, moving);
                if (overlap == null || overlap.depth > component(allowance, overlap.axis)) {
                    motion = clip(obstacle, moving, motion);
                } else {
                    final float current = component(motion, overlap.axis);
                    motion = with(motion, overlap.axis, overlap.amount > 0F
                            ? Math.max(current, overlap.amount) : Math.min(current, overlap.amount));
                }
            }
            result = new Position3f(result.x() + motion.x(), result.y() + motion.y(), result.z() + motion.z());
            moving = new Box(moving.minX + motion.x(), moving.minY + motion.y(), moving.minZ + motion.z(),
                    moving.maxX + motion.x(), moving.maxY + motion.y(), moving.maxZ + motion.z());
        }
        return result;
    }

    private static Overlap overlap(final Box obstacle, final Box moving) {
        int selectedAxis = -1;
        float depth = Float.MAX_VALUE;
        float amount = 0F;
        for (int axis = 0; axis < 3; axis++) {
            if (obstacle.max(axis) <= obstacle.min(axis)) {
                return null;
            }
            final float lower = contactDistance(moving.max(axis) - obstacle.min(axis));
            final float upper = contactDistance(obstacle.max(axis) - moving.min(axis));
            if (lower <= 0F || upper <= 0F) {
                return null;
            }
            final float candidate = Math.min(lower, upper);
            // Equal axis depths prefer X, then Y, then Z. Equal opposing faces prefer the positive side.
            if (candidate < depth) {
                selectedAxis = axis;
                depth = candidate;
                amount = upper <= lower ? upper : -lower;
            }
        }
        return new Overlap(selectedAxis, depth, amount);
    }

    private static float component(final Position3f vector, final int axis) {
        return switch (axis) {
            case 0 -> vector.x();
            case 1 -> vector.y();
            default -> vector.z();
        };
    }

    private static Position3f with(final Position3f vector, final int axis, final float value) {
        return switch (axis) {
            case 0 -> new Position3f(value, vector.y(), vector.z());
            case 1 -> new Position3f(vector.x(), value, vector.z());
            default -> new Position3f(vector.x(), vector.y(), value);
        };
    }

    public static Position3f clip(final Box obstacle, final Box moving, final Position3f requested) {
        int separatedAxis = -1;
        float gap = 0F;
        float direction = 0F;
        for (int axis = 0; axis < 3; axis++) {
            if (obstacle.max(axis) <= obstacle.min(axis)) {
                return requested;
            }
            final float lower = contactDistance(moving.max(axis) - obstacle.min(axis));
            final float upper = contactDistance(obstacle.max(axis) - moving.min(axis));
            if (lower <= 0F || upper <= 0F) {
                if (separatedAxis != -1) {
                    return requested;
                }
                separatedAxis = axis;
                gap = lower <= 0F ? lower : upper;
                direction = lower <= 0F ? -1F : 1F;
            }
        }
        if (separatedAxis == -1) {
            return requested;
        }
        final float speed = switch (separatedAxis) {
            case 0 -> requested.x();
            case 1 -> requested.y();
            default -> requested.z();
        };
        if (gap - speed * direction <= 0F) {
            return requested;
        }
        final float clipped = gap * direction;
        return switch (separatedAxis) {
            case 0 -> new Position3f(clipped, requested.y(), requested.z());
            case 1 -> new Position3f(requested.x(), clipped, requested.z());
            default -> new Position3f(requested.x(), requested.y(), clipped);
        };
    }

    private static float contactDistance(final float distance) {
        return Math.abs(distance) > CONTACT_EPSILON ? distance : 0F;
    }

    private record Overlap(int axis, float depth, float amount) { }

    public record Box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {

        private float min(final int axis) {
            return switch (axis) {
                case 0 -> this.minX;
                case 1 -> this.minY;
                default -> this.minZ;
            };
        }

        private float max(final int axis) {
            return switch (axis) {
                case 0 -> this.maxX;
                case 1 -> this.maxY;
                default -> this.maxZ;
            };
        }

    }

}
