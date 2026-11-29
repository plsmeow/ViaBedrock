/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;

import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * Sounds that the Bedrock client plays itself from synchronized actor data, without a level sound event from the
 * server.
 */
public final class ClientActorSounds {

    /** Level sound event ids that the heartbeat data can name. The id table is append-only below Undefined (615). */
    private static final Map<Integer, String> HEARTBEAT_SOUND_EVENTS = Map.of(376, "heartbeat");
    private static final int UNDEFINED_SOUND_EVENT = 615;
    private static final int MIN_AMBIENT_TICKS = 20;
    private static final float TICKS_PER_SECOND = 20F;

    private final Ambient ambient = new Ambient();
    private final Heartbeat heartbeat = new Heartbeat();

    /**
     * Advances both timers by one client tick and returns the level sound events to play this tick. Actors without the
     * synchronized ambient or heartbeat data have no native component and play neither sound.
     */
    public Sounds tick(final Map<ActorDataIds, EntityData> data, final long tick, final boolean firstTick, final boolean immobile,
                       final IntUnaryOperator nextInt) {
        String ambientSound = null;
        if (data.get(ActorDataIds.AMBIENT_SOUND_INTERVAL) != null
                && this.ambient.tick(floatData(data, ActorDataIds.AMBIENT_SOUND_INTERVAL), floatData(data, ActorDataIds.AMBIENT_SOUND_INTERVAL_RANGE), firstTick, immobile, nextInt)
                && data.get(ActorDataIds.AMBIENT_SOUND_EVENT_NAME) != null && data.get(ActorDataIds.AMBIENT_SOUND_EVENT_NAME).value() instanceof String name && !name.isEmpty()) {
            ambientSound = name;
        }
        String heartbeatSound = null;
        if (data.get(ActorDataIds.HEARTBEAT_SOUND_EVENT) != null) {
            final int soundEvent = this.heartbeat.tick(tick, intData(data, ActorDataIds.HEARTBEAT_INTERVAL_TICKS), intData(data, ActorDataIds.HEARTBEAT_SOUND_EVENT));
            if (soundEvent != UNDEFINED_SOUND_EVENT) {
                heartbeatSound = HEARTBEAT_SOUND_EVENTS.get(soundEvent);
            }
        }
        return new Sounds(ambientSound, heartbeatSound);
    }

    private static float floatData(final Map<ActorDataIds, EntityData> data, final ActorDataIds id) {
        final EntityData field = data.get(id);
        return field != null && field.value() instanceof Number number ? number.floatValue() : 0F;
    }

    private static int intData(final Map<ActorDataIds, EntityData> data, final ActorDataIds id) {
        final EntityData field = data.get(id);
        return field != null && field.value() instanceof Number number ? number.intValue() : 0;
    }

    public record Sounds(String ambient, String heartbeat) {
    }

    /**
     * The native AmbientSoundSystem (REA: 0x147b3b9d0). Changed interval data restarts the countdown at
     * max(20, interval + nextInt(range + 1)) ticks. The countdown skips the actor's first tick and pauses while
     * the mob is immobile. When it runs out, it restarts and the actor plays its ambient sound.
     */
    static final class Ambient {

        private float intervalSeconds = Float.NaN;
        private float rangeSeconds = Float.NaN;
        private int interval;
        private int range;
        private int countdown;

        boolean tick(final float intervalSeconds, final float rangeSeconds, final boolean firstTick, final boolean immobile, final IntUnaryOperator nextInt) {
            if (Float.compare(this.intervalSeconds, intervalSeconds) != 0 || Float.compare(this.rangeSeconds, rangeSeconds) != 0) {
                this.intervalSeconds = intervalSeconds;
                this.rangeSeconds = rangeSeconds;
                this.interval = Math.max(MIN_AMBIENT_TICKS, (int) (intervalSeconds * TICKS_PER_SECOND));
                this.range = Math.max(0, (int) (rangeSeconds * TICKS_PER_SECOND));
                this.countdown = this.nextCountdown(nextInt);
            }
            if (firstTick || immobile || --this.countdown > 0) {
                return false;
            }
            this.countdown = this.nextCountdown(nextInt);
            return true;
        }

        private int nextCountdown(final IntUnaryOperator nextInt) {
            return Math.max(MIN_AMBIENT_TICKS, nextInt.applyAsInt(this.range + 1) + this.interval);
        }

    }

    /**
     * The native HeartbeatClientSystem (REA: 0x146d27200). It plays the heartbeat on the first tick, then once the
     * level tick passes the last beat by more than the interval. Each beat rereads the interval and sound.
     */
    static final class Heartbeat {

        private boolean started;
        private long lastBeat;
        private int interval;
        private int soundEvent = UNDEFINED_SOUND_EVENT;

        int tick(final long tick, final int interval, final int soundEvent) {
            if (this.started && tick <= this.lastBeat + this.interval) {
                return UNDEFINED_SOUND_EVENT;
            }
            this.interval = interval;
            this.soundEvent = soundEvent;
            this.started = true;
            this.lastBeat = tick;
            return this.soundEvent;
        }

    }

}
