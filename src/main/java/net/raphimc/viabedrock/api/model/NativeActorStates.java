/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Client-thread registry with native lifetime checks and local Java identity resolution. */
public final class NativeActorStates {

    private final Map<UUID, NativeActorMessage.Snapshot> actors = new HashMap<>();
    private final Map<Long, UUID> runtimeIds = new HashMap<>();
    private final Map<Long, UUID> uniqueIds = new HashMap<>();
    private final Map<UUID, NativeShieldBlockingState> blocking = new HashMap<>();
    private final Map<UUID, NativeActorBoundsMessage> bounds = new HashMap<>();
    private final Map<UUID, NativeMovementSources> movement = new HashMap<>();
    private long tick;
    private final Map<UUID, NativeAnimationControllers> animations = new HashMap<>();

    public void apply(final NativeActorMessage message, final UUID localPlayer) {
        final UUID uuid = message.localPlayer() ? java.util.Objects.requireNonNull(localPlayer) : message.uuid();
        if (message instanceof NativeActorMessage.Snapshot snapshot) {
            final var previous = this.actors.put(uuid, snapshot);
            if (previous != null) {
                if (previous.localPlayer() != snapshot.localPlayer()) {
                    this.movement.remove(uuid);
                }
                this.runtimeIds.remove(previous.runtimeId(), uuid);
                if (previous.uniqueId() != null) {
                    this.uniqueIds.remove(previous.uniqueId(), uuid);
                }
                if (!previous.lifetime().equals(snapshot.lifetime()) || previous.localPlayer() != snapshot.localPlayer()) {
                    this.blocking.remove(uuid);
                    this.bounds.remove(uuid);
                }
                if (!previous.lifetime().equals(snapshot.lifetime())) {
                    this.movement.remove(uuid);
                    this.animations.remove(uuid);
                }
            }
            if ("minecraft:player".equals(snapshot.identifier())) {
                this.blocking.putIfAbsent(uuid, NativeShieldBlockingState.EMPTY);
            } else {
                this.blocking.remove(uuid);
            }
            final UUID previousUuid = this.runtimeIds.put(snapshot.runtimeId(), uuid);
            if (previousUuid != null && !previousUuid.equals(uuid)) {
                this.retire(previousUuid);
            }
            if (snapshot.uniqueId() != null) {
                final UUID previousUnique = this.uniqueIds.put(snapshot.uniqueId(), uuid);
                if (previousUnique != null && !previousUnique.equals(uuid)) {
                    this.retire(previousUnique);
                }
            }
        } else if (message instanceof NativeActorMessage.Remove remove) {
            final var current = this.actors.get(uuid);
            if (current != null && current.lifetime().equals(remove.lifetime())) {
                this.retire(uuid);
            }
        }
    }

    private void retire(final UUID uuid) {
        final var actor = this.actors.remove(uuid);
        if (actor != null) {
            this.runtimeIds.remove(actor.runtimeId(), uuid);
            if (actor.uniqueId() != null) {
                this.uniqueIds.remove(actor.uniqueId(), uuid);
            }
        }
        this.blocking.remove(uuid);
        this.animations.remove(uuid);
        this.bounds.remove(uuid);
        this.movement.remove(uuid);
    }

    public void apply(final ActorSpatialCommand message, final UUID localPlayer) {
        final UUID uuid = message.localPlayer() ? java.util.Objects.requireNonNull(localPlayer) : message.uuid();
        final var actor = this.actors.get(uuid);
        if (actor == null || !actor.lifetime().equals(message.lifetime()) || actor.localPlayer() != message.localPlayer()) {
            return;
        }
        final var current = this.movement.get(uuid);
        if (current == null) {
            this.movement.put(uuid, new NativeMovementSources(message));
        } else {
            current.apply(message);
        }
    }

    public NativeMovementSources movement(final UUID uuid) {
        return this.movement.get(uuid);
    }

    public void forEachMovement(final BiConsumer<UUID, NativeMovementSources> action) {
        this.movement.forEach(action);
    }

    public void apply(final NativeActorBoundsMessage message, final UUID localPlayer) {
        final UUID uuid = message.localPlayer() ? java.util.Objects.requireNonNull(localPlayer) : message.uuid();
        final var actor = this.actors.get(uuid);
        if (actor != null && actor.lifetime().equals(message.lifetime()) && actor.localPlayer() == message.localPlayer()) {
            this.bounds.put(uuid, message);
        }
    }

    public NativeActorBoundsMessage bounds(final UUID uuid) {
        return this.bounds.get(uuid);
    }

    /** Resolve the local Java UUID, which can differ from the transmitted player UUID. */
    public UUID uuidByUniqueId(final long uniqueId) {
        return this.uniqueIds.get(uniqueId);
    }

    public NativeActorMessage.Snapshot get(final UUID uuid) {
        return this.actors.get(uuid);
    }

    public void apply(final NativeAnimationMessage message, final UUID localPlayer) {
        for (final var target : message.targets()) {
            final UUID uuid = target.localPlayer() ? java.util.Objects.requireNonNull(localPlayer) : target.uuid();
            final var actor = this.actors.get(uuid);
            if (actor != null && actor.lifetime().equals(target.lifetime())) {
                this.animations.computeIfAbsent(uuid, _ -> new NativeAnimationControllers()).apply(message.command());
            }
        }
    }

    public NativeAnimationControllers animations(final UUID uuid) {
        return this.animations.get(uuid);
    }

    public NativeActorMessage.Snapshot getByRuntimeId(final long runtimeId) {
        return this.actors.get(this.runtimeIds.get(runtimeId));
    }

    public void tick() {
        this.tick++;
        for (var entry : this.blocking.entrySet()) {
            final var actor = this.actors.get(entry.getKey());
            entry.setValue(entry.getValue().advance(actor.flags(), this.tick, actor.localPlayer()));
        }
    }

    public float shieldBlockingBob(final UUID uuid, final float frameAlpha) {
        final var state = this.blocking.get(uuid);
        final var actor = this.actors.get(uuid);
        return state == null || actor == null ? 0F : state.bob(actor.flags().contains(ActorFlags.BLOCKING), this.tick, frameAlpha);
    }

    public void clear() {
        this.actors.clear();
        this.runtimeIds.clear();
        this.uniqueIds.clear();
        this.blocking.clear();
        this.bounds.clear();
        this.movement.clear();
        this.tick = 0;
        this.animations.clear();
    }

}
