/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.model.Position3f;

/** Retained network position and interpolation inputs used by the native solid-shape refresh. */
public final class NativeMovementSources {

    private ActorSpatialCommand command;
    private Position3f historyPosition;
    private Interpolation interpolation = Interpolation.EMPTY;
    private QueuedTarget queued;
    private boolean disabled;

    public NativeMovementSources(final ActorSpatialCommand command) {
        this.command = command;
        this.historyPosition = command.predictionComponent() ? command.position() : null;
        if (command.revision() != 0) {
            this.receive(command);
        }
    }

    public void apply(final ActorSpatialCommand next) {
        if (next.entityId() != this.command.entityId() || !next.lifetime().equals(this.command.lifetime())) {
            throw new IllegalArgumentException("Spatial command belongs to another actor");
        }
        if (next.revision() < this.command.revision()) {
            return;
        }
        final boolean movement = next.revision() != this.command.revision();
        this.command = next;
        if (movement) {
            this.receive(next);
        }
    }

    private void receive(final ActorSpatialCommand next) {
        if (next.action() == ActorSpatialCommand.Action.CLEAR_INTERPOLATION) {
            this.interpolation = Interpolation.EMPTY;
            return;
        }
        if (next.predictionComponent() && !this.disabled) {
            this.historyPosition = next.position();
            return;
        }
        final int steps = Long.compareUnsigned(next.duration(), 3) < 0 ? 3 : (int) next.duration();
        final boolean forced = (next.flags() & 8) != 0;
        var current = this.interpolation;
        if (!forced && current.mustComplete && current.positionSteps != 0) {
            this.queued = new QueuedTarget(next.position(), steps);
        } else {
            current = new Interpolation(next.position(), steps, steps, 0, forced);
            this.queued = null;
        }
        if (next.headRotation()) {
            current = new Interpolation(current.target, current.positionSteps, 3, 3, current.mustComplete);
        }
        this.interpolation = current;
    }

    /** Normal interpolation, queued target and prediction-input phases, before collision gathering. */
    public void beforePhysics(final Position3f position) {
        final var current = this.interpolation;
        this.interpolation = new Interpolation(current.target, decrement(current.positionSteps),
                decrement(current.rotationSteps), decrement(current.headSteps), current.mustComplete);
        if (this.queued != null) {
            if (this.interpolation.mustComplete && this.interpolation.positionSteps != 0) {
                this.queued = new QueuedTarget(this.queued.target, Math.max(2, this.queued.steps) - 1);
            } else {
                this.interpolation = new Interpolation(this.queued.target, this.queued.steps, this.queued.steps, 0, false);
                this.queued = null;
            }
        }
        if (this.command.predictionComponent()) {
            if (this.command.clientPredicted()) {
                this.disabled = true;
                this.historyPosition = null;
                this.interpolation = Interpolation.EMPTY;
                this.queued = null;
            } else {
                if (this.disabled) {
                    this.historyPosition = position;
                }
                this.disabled = false;
            }
        }
    }

    public ActorSpatialCommand command() {
        return this.command;
    }

    public Interpolation interpolation() {
        return this.interpolation;
    }

    public Position3f position(final Interpolation historical) {
        return select(this.historyPosition, this.command.predictionComponent() && !this.disabled, historical);
    }

    public static Position3f select(final Position3f history, final boolean historyEligible, final Interpolation interpolation) {
        return historyEligible && history != null ? history : interpolation.active() ? interpolation.target : null;
    }

    /** All operations round as native floats before the box normalizes its extrema. */
    public static CollisionContact.Box bounds(final Position3f point, final float width, final float height, final float originOffset) {
        final float half = width * .5F;
        final float minX = point.x() - half;
        final float maxX = point.x() + half;
        final float minY = point.y() - originOffset;
        final float maxY = minY + height;
        final float minZ = point.z() - half;
        final float maxZ = point.z() + half;
        return new CollisionContact.Box(maxX >= minX ? minX : maxX, maxY >= minY ? minY : maxY, maxZ >= minZ ? minZ : maxZ,
                maxX <= minX ? minX : maxX, maxY <= minY ? minY : maxY, maxZ <= minZ ? minZ : maxZ);
    }

    private static int decrement(final int value) {
        return value > 0 ? value - 1 : value;
    }

    public record Interpolation(Position3f target, int positionSteps, int rotationSteps, int headSteps, boolean mustComplete) {
        public static final Interpolation EMPTY = new Interpolation(Position3f.ZERO, 0, 0, 0, false);

        public boolean active() {
            return this.positionSteps != 0 || this.rotationSteps != 0 || this.headSteps != 0;
        }
    }

    private record QueuedTarget(Position3f target, int steps) {
    }

}
