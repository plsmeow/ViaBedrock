/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.EnumSet;
import java.util.function.LongSupplier;

/** Tracks block interaction sounds already played by the Java client's prediction. */
public final class BlockInteractionSoundTracker implements StorableObject {

    private static final long MAX_AGE_NANOS = 2_000_000_000L;
    private static final long BREAK_EVENT_AGE_NANOS = 500_000_000L;
    private static final int MAX_PENDING = 8;
    private static final long MINING_HIT_INTERVAL_NANOS = 200_000_000L;

    private final ArrayDeque<PendingSound> pending = new ArrayDeque<>();
    private final ArrayDeque<PendingBreakSound> pendingBreakSounds = new ArrayDeque<>();
    private final LongSupplier clock;
    private BlockPosition miningPosition;
    private boolean miningHitScheduled;
    private long nextMiningHit;

    public BlockInteractionSoundTracker() {
        this(System::nanoTime);
    }

    BlockInteractionSoundTracker(final LongSupplier clock) {
        this.clock = clock;
    }

    public void recordInteraction(final BlockPosition position, final BlockState state) {
        if (state == null) {
            return;
        }
        final String identifier = state.identifier();
        final String event;
        if (identifier.endsWith("_trapdoor") && !identifier.endsWith(":iron_trapdoor") && !identifier.equals("iron_trapdoor")) {
            event = toggledEvent("trapdoor.", state);
        } else if (identifier.endsWith("_door") && !identifier.endsWith(":iron_door") && !identifier.equals("iron_door")) {
            event = toggledEvent("door.", state);
        } else if (identifier.endsWith("_fence_gate")) {
            event = toggledEvent("fence_gate.", state);
        } else if (identifier.endsWith("_button") && state.hasProperty("powered", "false")) {
            event = "button.click_on";
        } else {
            return;
        }
        if (event == null) {
            return;
        }

        final int lowerY = state.hasProperty("half", "upper") ? position.y() - 1 : position.y();
        this.record(new BlockPosition(position.x(), lowerY, position.z()), null, event);
    }

    public void recordPlacement(final BlockPosition clickedPosition, final BlockPosition placedPosition) {
        this.record(placedPosition, clickedPosition.equals(placedPosition) ? null : clickedPosition, "place");
    }

    public void startMining(final BlockPosition position) {
        this.miningPosition = position;
    }

    /**
     * Whether a continued mining tick sends the native Hit sound now. The native game mode keeps one 200 ms deadline
     * for the player and sends only after it has passed. Aborting, changing the target, or finishing a block does not
     * reset it, so the first continued tick of the next block can send at once.
     */
    public boolean takeMiningHit() {
        final long now = this.clock.getAsLong();
        if (this.miningHitScheduled && now - this.nextMiningHit <= 0) {
            return false;
        }
        this.miningHitScheduled = true;
        this.nextMiningHit = now + MINING_HIT_INTERVAL_NANOS;
        return true;
    }

    public void stopMining(final BlockPosition position) {
        if (position.equals(this.miningPosition)) {
            this.miningPosition = null;
        }
    }

    public boolean isLocallyPlayedMiningSound(final String event, final Position3f position,
                                              final long actorUniqueId, final long localPlayerUniqueId) {
        if (this.miningPosition == null || actorUniqueId != 0 && actorUniqueId != -1 && actorUniqueId != localPlayerUniqueId) {
            return false;
        }
        if ("attack.nodamage".equals(event)) {
            return actorUniqueId == localPlayerUniqueId;
        }
        return "hit".equals(event) && position != null && matches(position, this.miningPosition);
    }

    public boolean isDuplicateBreakSound(final Position3f position, final int blockState,
                                         final BreakSoundSource source) {
        if (blockState < 0 || position == null || !Float.isFinite(position.x())
                || !Float.isFinite(position.y()) || !Float.isFinite(position.z())) {
            return false;
        }
        final long now = this.clock.getAsLong();
        while (!this.pendingBreakSounds.isEmpty()
                && now - this.pendingBreakSounds.peekFirst().createdAt() > BREAK_EVENT_AGE_NANOS) {
            this.pendingBreakSounds.removeFirst();
        }
        for (final Iterator<PendingBreakSound> iterator = this.pendingBreakSounds.iterator(); iterator.hasNext(); ) {
            final PendingBreakSound previous = iterator.next();
            if (previous.blockState() == blockState && previous.source() != source
                    && matches(position, previous.position())) {
                iterator.remove();
                return true;
            }
        }
        if (this.pendingBreakSounds.size() == MAX_PENDING) {
            this.pendingBreakSounds.removeFirst();
        }
        this.pendingBreakSounds.addLast(new PendingBreakSound(
                new BlockPosition((int) Math.floor(position.x()), (int) Math.floor(position.y()), (int) Math.floor(position.z())),
                blockState, source, now));
        return false;
    }

    private void record(final BlockPosition position, final BlockPosition alternatePosition, final String event) {
        final long now = this.clock.getAsLong();
        this.removeExpired(now);
        if (this.pending.size() == MAX_PENDING) {
            this.pending.removeFirst();
        }
        this.pending.addLast(new PendingSound(position, alternatePosition, event, now, EnumSet.noneOf(InteractionSoundSource.class)));
    }

    private static String toggledEvent(final String prefix, final BlockState state) {
        if (!state.properties().containsKey("open")) {
            return null;
        }
        return prefix + (state.hasProperty("open", "true") ? "close" : "open");
    }

    public boolean consumeLocallyPlayed(final String event, final Position3f position) {
        return this.consumeLocallyPlayed(event, position, InteractionSoundSource.LEVEL_SOUND_EVENT);
    }

    public boolean consumeLocallyPlayedDoorEvent(final Position3f position) {
        return this.consumeLocallyPlayed(null, position, InteractionSoundSource.LEVEL_EVENT);
    }

    private boolean consumeLocallyPlayed(final String event, final Position3f position, final InteractionSoundSource source) {
        if (position == null || !Float.isFinite(position.x()) || !Float.isFinite(position.y()) || !Float.isFinite(position.z())) {
            return false;
        }
        this.removeExpired(this.clock.getAsLong());
        for (final Iterator<PendingSound> iterator = this.pending.iterator(); iterator.hasNext(); ) {
            final PendingSound sound = iterator.next();
            final boolean closeable = sound.event().startsWith("door.") || sound.event().startsWith("trapdoor.")
                    || sound.event().startsWith("fence_gate.");
            if ((event == null ? closeable : sound.event().equals(event))
                    && (matches(position, sound.position())
                    || sound.alternatePosition() != null && matches(position, sound.alternatePosition()))
                    && sound.consumedSources().add(source)) {
                // Both Bedrock packet forms can echo the same predicted action, in either order.
                if (!closeable || sound.consumedSources().size() == InteractionSoundSource.values().length) {
                    iterator.remove();
                }
                return true;
            }
        }
        return false;
    }

    private static boolean matches(final Position3f soundPosition, final BlockPosition blockPosition) {
        return Math.abs(soundPosition.x() - (blockPosition.x() + 0.5F)) <= 0.75F
                && Math.abs(soundPosition.y() - (blockPosition.y() + 0.5F)) <= 1.25F
                && Math.abs(soundPosition.z() - (blockPosition.z() + 0.5F)) <= 0.75F;
    }

    private void removeExpired(final long now) {
        while (!this.pending.isEmpty() && now - this.pending.peekFirst().createdAt() > MAX_AGE_NANOS) {
            this.pending.removeFirst();
        }
    }

    private record PendingSound(BlockPosition position, BlockPosition alternatePosition, String event, long createdAt,
                                EnumSet<InteractionSoundSource> consumedSources) {
    }

    private enum InteractionSoundSource {
        LEVEL_EVENT,
        LEVEL_SOUND_EVENT
    }

    private record PendingBreakSound(BlockPosition position, int blockState, BreakSoundSource source, long createdAt) {
    }

    public enum BreakSoundSource {
        LEVEL_EVENT,
        LEVEL_SOUND_EVENT
    }

}
