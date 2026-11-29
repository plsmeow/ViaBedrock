/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.CompoundTag;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.LevelEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class CustomMusicTest {

    private static final CustomMusic.Track CALM = new CustomMusic.Track("music.game", 0.8F, 2F, false);
    private static final CustomMusic.Track BOSS = new CustomMusic.Track("music.map.boss", 1F, 0.5F, true);
    private static final CustomMusic.Track END = new CustomMusic.Track("music.game.end", 1F, 3F, false);

    private static CompoundTag trackData(final String name, final float volume, final float fade, final byte repeatMode) {
        final CompoundTag data = new CompoundTag();
        data.putString("trackName", name);
        data.putFloat("volume", volume);
        data.putFloat("fadeSeconds", fade);
        data.putByte("repeatMode", repeatMode);
        return data;
    }

    private static CustomMusic.Command command(final CustomMusic.Action action, final CustomMusic.Track track) {
        return new CustomMusic.Command(action, track, track.fadeSeconds(), track.volume());
    }

    @Test
    void readsTheCommandLayoutWrittenByTheMusicCommand() {
        final CustomMusic.Command play = CustomMusic.Command.read(LevelEvent.PlayCustomMusic, trackData("music.map.boss", 1F, 0.5F, (byte) 1));
        assertEquals(CustomMusic.Action.PLAY, play.action());
        assertEquals(BOSS, play.track());

        final CompoundTag stop = new CompoundTag();
        stop.putFloat("fadeSeconds", 4F);
        assertEquals(new CustomMusic.Command(CustomMusic.Action.STOP, null, 4F, 0F), CustomMusic.Command.read(LevelEvent.StopCustomMusic, stop));

        final CompoundTag volume = new CompoundTag();
        volume.putFloat("volume", 0.25F);
        assertEquals(new CustomMusic.Command(CustomMusic.Action.SET_VOLUME, null, 0F, 0.25F), CustomMusic.Command.read(LevelEvent.SetMusicVolume, volume));
    }

    @Test
    void dropsEventsWithMissingValuesOrOtherTagTypes() {
        final CompoundTag missingRepeat = trackData("music.game", 1F, 0F, (byte) 0);
        missingRepeat.remove("repeatMode");
        assertNull(CustomMusic.Command.read(LevelEvent.QueueCustomMusic, missingRepeat));

        final CompoundTag intVolume = trackData("music.game", 1F, 0F, (byte) 0);
        intVolume.putInt("volume", 1);
        assertNull(CustomMusic.Command.read(LevelEvent.PlayCustomMusic, intVolume));

        assertNull(CustomMusic.Command.read(LevelEvent.StopCustomMusic, new CompoundTag()));
    }

    @Test
    void musicMessageKeepsTheCommandAndFallback() {
        final var message = new SoundPlaybackMessage.Music(command(CustomMusic.Action.QUEUE, CALM), "minecraft:music.game");
        final var buffer = Unpooled.buffer();
        try {
            SoundPlaybackMessage.TYPE.write(buffer, message);
            assertEquals(message, SoundPlaybackMessage.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void queuedTrackStartsAfterTheCurrentTrackEndsWithItsFadeAsDelay() {
        final CustomMusic.Queue queue = new CustomMusic.Queue();
        assertEquals(List.of(new CustomMusic.Start(CALM, 0F)), queue.accept(command(CustomMusic.Action.QUEUE, CALM), false));
        assertEquals(List.of(), queue.accept(command(CustomMusic.Action.QUEUE, END), true));

        assertEquals(List.of(new CustomMusic.Start(END, 3F)), queue.finished());
        assertEquals(List.of(), queue.finished());
        assertFalse(queue.active());
    }

    @Test
    void queueAfterLoopingEntryIsRefused() {
        final CustomMusic.Queue queue = new CustomMusic.Queue();
        queue.accept(command(CustomMusic.Action.QUEUE, BOSS), false);
        assertEquals(List.of(), queue.accept(command(CustomMusic.Action.QUEUE, END), true));

        assertEquals(List.of(new CustomMusic.Start(BOSS, 0F)), queue.finished());
        assertEquals(BOSS, queue.current());
    }

    @Test
    void queueOverAmbientMusicFadesItOutBeforeStarting() {
        final CustomMusic.Queue queue = new CustomMusic.Queue();
        assertEquals(List.of(new CustomMusic.FadeOut(2F), new CustomMusic.Start(CALM, 2F)),
                queue.accept(command(CustomMusic.Action.QUEUE, CALM), true));
    }

    @Test
    void playReplacesTheQueueAndFadesOutTheCurrentTrack() {
        final CustomMusic.Queue queue = new CustomMusic.Queue();
        queue.accept(command(CustomMusic.Action.QUEUE, CALM), false);
        queue.accept(command(CustomMusic.Action.QUEUE, END), true);

        assertEquals(List.of(new CustomMusic.FadeOut(0.5F), new CustomMusic.Start(BOSS, 0F)),
                queue.accept(command(CustomMusic.Action.PLAY, BOSS), true));
        assertEquals(BOSS, queue.current());
    }

    @Test
    void stopClearsTheQueueAndLimitsTheFadeToTenSeconds() {
        final CustomMusic.Queue queue = new CustomMusic.Queue();
        queue.accept(command(CustomMusic.Action.QUEUE, CALM), false);
        queue.accept(command(CustomMusic.Action.QUEUE, END), true);

        assertEquals(List.of(new CustomMusic.FadeOut(10F)),
                queue.accept(new CustomMusic.Command(CustomMusic.Action.STOP, null, 25F, 0F), true));
        assertFalse(queue.active());
        assertEquals(List.of(), queue.finished());
    }

}
