/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.nbt.tag.StringTag;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.LevelEvent;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Bedrock custom music, as sent by the /music command and the script music API.
 * <p>
 * The server sends LevelEventGenericPacket events 1900 to 1903. The client keeps a queue whose front entry is the
 * current track. {@link Queue} reproduces that queue; the client integration plays its effects on the music channel.
 */
public final class CustomMusic {

    /** The client accepts a stop fade of at most ten seconds. */
    public static final float MAX_STOP_FADE_SECONDS = 10F;

    private CustomMusic() {
    }

    public enum Action {
        QUEUE, PLAY, STOP, SET_VOLUME
    }

    public record Track(String name, float volume, float fadeSeconds, boolean loop) {
    }

    /**
     * One custom music event. {@code track} is present for queue and play, {@code fadeSeconds} for stop and
     * {@code volume} for set volume.
     */
    public record Command(Action action, Track track, float fadeSeconds, float volume) {

        /**
         * Reads the event data like the native client: queue and play need all four values, stop needs the fade and
         * set volume needs the volume. A missing value or a value of another tag type drops the event.
         *
         * @return the command, or {@code null} if the client ignores the event
         */
        public static Command read(final LevelEvent event, final CompoundTag data) {
            final StringTag trackName = data.getStringTag("trackName");
            final FloatTag volume = data.getFloatTag("volume");
            final FloatTag fadeSeconds = data.getFloatTag("fadeSeconds");
            final ByteTag repeatMode = data.getByteTag("repeatMode");
            return switch (event) {
                case QueueCustomMusic, PlayCustomMusic -> {
                    if (trackName == null || volume == null || fadeSeconds == null || repeatMode == null) {
                        yield null;
                    }
                    final Track track = new Track(trackName.getValue(), volume.asFloat(), fadeSeconds.asFloat(), repeatMode.asByte() == 1);
                    yield new Command(event == LevelEvent.QueueCustomMusic ? Action.QUEUE : Action.PLAY, track, track.fadeSeconds(), track.volume());
                }
                case StopCustomMusic -> fadeSeconds == null ? null : new Command(Action.STOP, null, fadeSeconds.asFloat(), 0F);
                case SetMusicVolume -> volume == null ? null : new Command(Action.SET_VOLUME, null, 0F, volume.asFloat());
                default -> null;
            };
        }

    }

    /** Something the music channel must do after a queue change. */
    public sealed interface Effect permits Start, FadeOut, SetVolume {
    }

    /** Start {@code track} after {@code delaySeconds}. */
    public record Start(Track track, float delaySeconds) implements Effect {
    }

    /** Fade the playing music to silence over {@code seconds}, then stop it. */
    public record FadeOut(float seconds) implements Effect {
    }

    /** Set the volume of the playing custom track. */
    public record SetVolume(float volume) implements Effect {
    }

    /** The client's custom music queue. Its first entry is the current track. */
    public static final class Queue {

        private final ArrayDeque<Track> tracks = new ArrayDeque<>();

        /**
         * Applies a command.
         *
         * @param musicPlaying whether any music, custom or ambient, is audible now
         * @return the effects to apply, in order
         */
        public List<Effect> accept(final Command command, final boolean musicPlaying) {
            return switch (command.action()) {
                case QUEUE -> this.queue(command.track(), musicPlaying);
                case PLAY -> {
                    this.tracks.clear();
                    this.tracks.add(command.track());
                    final Start start = new Start(command.track(), 0F);
                    yield musicPlaying ? List.of(new FadeOut(command.track().fadeSeconds()), start) : List.of(start);
                }
                case STOP -> {
                    this.tracks.clear();
                    yield List.of(new FadeOut(Math.clamp(command.fadeSeconds(), 0F, MAX_STOP_FADE_SECONDS)));
                }
                case SET_VOLUME -> List.of(new SetVolume(command.volume()));
            };
        }

        /** Called when the current track ends by itself. A looping track never ends. */
        public List<Effect> finished() {
            final Track current = this.tracks.peekFirst();
            if (current == null) {
                return List.of();
            }
            if (current.loop()) {
                return List.of(new Start(current, 0F));
            }
            this.tracks.removeFirst();
            final Track next = this.tracks.peekFirst();
            return next == null ? List.of() : List.of(new Start(next, next.fadeSeconds()));
        }

        /** Whether custom music owns the music channel. Ambient music must not start while this is true. */
        public boolean active() {
            return !this.tracks.isEmpty();
        }

        public Track current() {
            return this.tracks.peekFirst();
        }

        public void clear() {
            this.tracks.clear();
        }

        private List<Effect> queue(final Track track, final boolean musicPlaying) {
            if (this.tracks.isEmpty()) {
                this.tracks.add(track);
                if (!musicPlaying) {
                    return List.of(new Start(track, 0F));
                }
                return List.of(new FadeOut(track.fadeSeconds()), new Start(track, track.fadeSeconds()));
            }
            // The client refuses to queue after a looping entry, because that entry never finishes.
            if (this.tracks.peekLast().loop()) {
                return List.of();
            }
            this.tracks.add(track);
            return List.of();
        }

    }

}
