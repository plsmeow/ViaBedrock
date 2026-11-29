/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.model.PlaySound;
import net.raphimc.viabedrock.protocol.model.SoundUpdate;

/** Ordered server audio commands for a client with native playback support. */
public sealed interface SoundPlaybackMessage permits SoundPlaybackMessage.Play, SoundPlaybackMessage.Update, SoundPlaybackMessage.Stop, SoundPlaybackMessage.Music {

    String CHANNEL = "viabedrock:sound_playback";
    Type<SoundPlaybackMessage> TYPE = new Type<>(SoundPlaybackMessage.class) {
        @Override
        public SoundPlaybackMessage read(final ByteBuf buffer) {
            if (Types.VAR_INT.readPrimitive(buffer) != 1
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported sound playback message");
            }
            return switch (buffer.readUnsignedByte()) {
                case 0 -> new Play(PlaySound.TYPE.read(buffer), Types.STRING.read(buffer), Types.VAR_INT.readPrimitive(buffer));
                case 1 -> new Update(buffer.readLongLE(), SoundUpdate.readEvent(buffer));
                case 2 -> new Stop(Types.STRING.read(buffer), buffer.readBoolean(), buffer.readBoolean());
                case 3 -> readMusic(buffer);
                default -> throw new IllegalArgumentException("Unknown sound playback message");
            };
        }

        @Override
        public void write(final ByteBuf buffer, final SoundPlaybackMessage value) {
            Types.VAR_INT.writePrimitive(buffer, 1);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            buffer.writeByte(value.kind());
            if (value instanceof Play play) {
                PlaySound.TYPE.write(buffer, play.sound);
                Types.STRING.write(buffer, play.fallback);
                Types.VAR_INT.writePrimitive(buffer, play.category);
            } else if (value instanceof Update update) {
                buffer.writeLongLE(update.handle);
                SoundUpdate.writeEvent(buffer, update.event);
            } else if (value instanceof Stop stop) {
                Types.STRING.write(buffer, stop.name);
                buffer.writeBoolean(stop.all).writeBoolean(stop.music);
            } else if (value instanceof Music music) {
                final CustomMusic.Command command = music.command;
                buffer.writeByte(command.action().ordinal());
                buffer.writeBoolean(command.track() != null);
                if (command.track() != null) {
                    Types.STRING.write(buffer, command.track().name());
                    buffer.writeFloat(command.track().volume());
                    buffer.writeFloat(command.track().fadeSeconds());
                    buffer.writeBoolean(command.track().loop());
                }
                buffer.writeFloat(command.fadeSeconds());
                buffer.writeFloat(command.volume());
                Types.STRING.write(buffer, music.fallback);
            }
        }
    };

    private static Music readMusic(final ByteBuf buffer) {
        final CustomMusic.Action[] actions = CustomMusic.Action.values();
        final int action = buffer.readUnsignedByte();
        if (action >= actions.length) {
            throw new IllegalArgumentException("Unknown custom music action");
        }
        final CustomMusic.Track track = buffer.readBoolean()
                ? new CustomMusic.Track(Types.STRING.read(buffer), buffer.readFloat(), buffer.readFloat(), buffer.readBoolean())
                : null;
        if ((track == null) != (actions[action] == CustomMusic.Action.STOP || actions[action] == CustomMusic.Action.SET_VOLUME)) {
            throw new IllegalArgumentException("Invalid custom music track");
        }
        final CustomMusic.Command command = new CustomMusic.Command(actions[action], track, buffer.readFloat(), buffer.readFloat());
        return new Music(command, Types.STRING.read(buffer));
    }

    int kind();

    record Play(PlaySound sound, String fallback, int category) implements SoundPlaybackMessage {
        @Override
        public int kind() {
            return 0;
        }
    }

    record Update(long handle, SoundUpdate.Event event) implements SoundPlaybackMessage {
        @Override
        public int kind() {
            return 1;
        }
    }

    record Stop(String name, boolean all, boolean music) implements SoundPlaybackMessage {
        @Override
        public int kind() {
            return 2;
        }
    }

    /** A custom music event. {@code fallback} names the mapped Java sound for a queued or played track, or is empty. */
    record Music(CustomMusic.Command command, String fallback) implements SoundPlaybackMessage {
        @Override
        public int kind() {
            return 3;
        }
    }

}
