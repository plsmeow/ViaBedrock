/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.channel.embedded.EmbeddedChannel;
import net.raphimc.viabedrock.api.model.NativeSkinChange;
import net.raphimc.viabedrock.api.model.NativeSkinFragment;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SkinChangeStorageTest {

    @Test
    void sendsOnlyCompleteAppearanceForTheSpawnedNativeActorAndWaitsForItsEcho() {
        try (Fixture fixture = new Fixture()) {
            final SkinData skin = skin();
            final var fragments = fragments(skin);
            fixture.storage.accept(fragments.getFirst());
            assertTrue(fixture.skins.isEmpty());
            for (final var fragment : fragments.subList(1, fragments.size())) {
                fixture.storage.accept(fragment);
            }
            assertEquals(List.of(fixture.nativePlayer), fixture.players);
            assertArrayEquals(NativeSkinFragment.encode(skin), NativeSkinFragment.encode(fixture.skins.getFirst()));
            assertTrue(fixture.results.isEmpty());
            fixture.storage.confirm(fixture.javaPlayer, skin);
            fixture.storage.confirm(fixture.nativePlayer, skin("other", 0, "profile", "True"));
            assertTrue(fixture.results.isEmpty());
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0xFF123456, "profile", "True"));
            assertTrue(fixture.results.isEmpty());
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "False"));
            assertEquals(List.of(new NativeSkinChange.Result(fragments.getFirst().request(), true)), fixture.results);
            fixture.storage.confirm(fixture.nativePlayer, skin);
            fixture.advance(40);
            assertEquals(1, fixture.results.size());
        }
    }

    @Test
    void acceptsServerJsonFormattingButRejectsChangedGeometryAndProfileHash() {
        try (Fixture fixture = new Fixture()) {
            fragments(skin("skin", 0, "profile", "False", "{\"value\":0.5,\"bones\":[1,2]}")).forEach(fixture.storage::accept);
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "changed", "True", "{\"value\":0.50,\"bones\":[1,2]}"));
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "True", "{\"value\":0.51,\"bones\":[1,2]}"));
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "True", "{\"value\":0.5,\"bones\":[2,1]}"));
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "True", "{"));
            assertTrue(fixture.results.isEmpty());
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "true", "{ \"bones\" : [1.0,2.0], \"value\" : 0.50 }"));
            assertTrue(fixture.results.getFirst().confirmed());
            fixture.skins.clear();
            fragments(skin("skin", 0, "profile", "False", "[".repeat(129) + "0" + "]".repeat(129))).forEach(fixture.storage::accept);
            assertTrue(fixture.skins.isEmpty());
            assertFalse(fixture.results.getLast().confirmed());
        }
    }

    @Test
    void confirmsMeshSkinThatTheServerReprintsWithSixteenDigits() {
        try (Fixture fixture = new Fixture()) {
            // Values from a Bedrock Dedicated Server 1.26.60.6 echo of a 4D skin's poly_mesh normals.
            fragments(skin("skin", 0, "profile", "False", "{\"normals\":[[-2.1279686279740417e-07,0.276165]]}")).forEach(fixture.storage::accept);
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "true", "{\"normals\":[[-2.1279686279740417e-06,0.2761650]]}"));
            assertTrue(fixture.results.isEmpty());
            fixture.storage.confirm(fixture.nativePlayer, skin("skin", 0, "profile", "true", "{\"normals\":[[-2.127968627974042e-07,0.2761650]]}"));
            assertTrue(fixture.results.getFirst().confirmed());
        }
    }

    @Test
    void rejectsReplacementSkippedFragmentsAndInvalidSkinWithoutAffectingUnrelatedUpload() {
        try (Fixture fixture = new Fixture()) {
            final var first = fragments(skin());
            final var next = fragments(skin());
            fixture.storage.accept(first.getFirst());
            fixture.storage.accept(next.getFirst());
            fixture.storage.accept(first.get(1));
            for (final var fragment : next.subList(1, next.size())) {
                fixture.storage.accept(fragment);
            }
            assertEquals(1, fixture.skins.size());
            assertFalse(fixture.results.stream().anyMatch(NativeSkinChange.Result::confirmed));
            fixture.storage.accept(first.getFirst());
            fixture.storage.accept(first.get(2));
            assertEquals(1, fixture.skins.size());
            fixture.storage.accept(new NativeSkinChange(UUID.randomUUID(), 1, 0, new byte[]{0}));
            assertEquals(1, fixture.skins.size());
            assertFalse(fixture.results.stream().anyMatch(NativeSkinChange.Result::confirmed));
        }
    }

    @Test
    void timesOutBothPartialUploadsAndUnconfirmedNativeRequests() {
        try (Fixture fixture = new Fixture()) {
            final var first = fragments(skin());
            fixture.storage.accept(first.getFirst());
            fixture.advance(31);
            assertEquals(List.of(new NativeSkinChange.Result(first.getFirst().request(), false)), fixture.results);
            fixture.storage.accept(first.get(1));
            assertTrue(fixture.skins.isEmpty());
            final var next = fragments(skin());
            next.forEach(fixture.storage::accept);
            fixture.advance(11);
            fixture.storage.confirm(fixture.nativePlayer, skin());
            assertEquals(new NativeSkinChange.Result(next.getFirst().request(), false), fixture.results.getLast());
            assertFalse(fixture.results.stream().anyMatch(NativeSkinChange.Result::confirmed));
        }
    }

    @Test
    void blocksUnspawnedUnnegotiatedAndRetiredConnectionsAndCancelsOnWithdrawal() {
        try (Fixture fixture = new Fixture()) {
            final var fragments = fragments(skin());
            when(fixture.actor.isInitiallySpawned()).thenReturn(false);
            fragments.forEach(fixture.storage::accept);
            assertTrue(fixture.skins.isEmpty());
            when(fixture.actor.isInitiallySpawned()).thenReturn(true);
            fixture.storage.accept(fragments.getFirst());
            fixture.channels.removeChannels(List.of(NativeSkinFragment.CHANNEL));
            fixture.storage.onRemove();
            fragments.forEach(fixture.storage::accept);
            fixture.storage.confirm(fixture.nativePlayer, skin());
            assertTrue(fixture.skins.isEmpty());
            assertFalse(fixture.results.stream().anyMatch(NativeSkinChange.Result::confirmed));
            fixture.channels.addChannels(List.of(NativeSkinFragment.CHANNEL));
            when(fixture.user.get(SkinChangeStorage.class)).thenReturn(null);
            fragments.forEach(fixture.storage::accept);
            assertTrue(fixture.skins.isEmpty());
        }
    }

    @Test
    void rejectsFailedNativeSendWithoutPendingConfirmation() {
        try (Fixture fixture = new Fixture()) {
            final SkinChangeStorage failing = new SkinChangeStorage(fixture.user, (_, _) -> {
                throw new IllegalStateException();
            }, fixture.results::add);
            when(fixture.user.get(SkinChangeStorage.class)).thenReturn(failing);
            final var fragments = fragments(skin());
            fragments.forEach(failing::accept);
            failing.confirm(fixture.nativePlayer, skin());
            assertEquals(List.of(new NativeSkinChange.Result(fragments.getFirst().request(), false)), fixture.results);
        }
    }

    @Test
    void advertisesRequestsOnlyWhenBothReplyChannelsAreRegisteredInPlay() {
        try (Fixture fixture = new Fixture();
             var packets = mockStatic(PacketWrapper.class)) {
            final PacketWrapper packet = mock(PacketWrapper.class);
            packets.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, fixture.user)).thenReturn(packet);
            when(fixture.user.get(SkinChangeStorage.class)).thenReturn(null);
            when(fixture.user.has(SkinChangeStorage.class)).thenReturn(false);
            when(fixture.user.getProtocolInfo().getClientState()).thenReturn(State.CONFIGURATION);
            SkinChangeStorage.refreshCapability(fixture.user);
            verifyNoInteractions(packet);
            when(fixture.user.getProtocolInfo().getClientState()).thenReturn(State.PLAY);
            fixture.channels.removeChannels(List.of(NativeSkinChange.Result.CHANNEL));
            SkinChangeStorage.refreshCapability(fixture.user);
            verifyNoInteractions(packet);
            fixture.channels.addChannels(List.of(NativeSkinChange.Result.CHANNEL));
            SkinChangeStorage.refreshCapability(fixture.user);
            verify(fixture.user).put(any(SkinChangeStorage.class));
            verify(packet).write(Types.STRING, "minecraft:register");
            clearInvocations(packet);
            when(fixture.user.has(SkinChangeStorage.class)).thenReturn(true);
            fixture.channels.removeChannels(List.of(NativeSkinFragment.CHANNEL));
            SkinChangeStorage.refreshCapability(fixture.user);
            verify(fixture.user).remove(SkinChangeStorage.class);
            verify(packet).write(Types.STRING, "minecraft:unregister");
        }
    }

    private static SkinData skin() {
        return skin("skin", 0, "profile", "True");
    }

    private static SkinData skin(final String id, final int pixel, final String profileHash, final String trusted) {
        return skin(id, pixel, profileHash, trusted, "{}");
    }

    private static SkinData skin(final String id, final int pixel, final String profileHash, final String trusted, final String geometry) {
        final var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, pixel);
        return new SkinData(id, "{}", image,
                List.of(), new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB), geometry, "1.14.0", "{}",
                true, true, false, true, "cape", "full", "Slim", "#00112233",
                List.of(new SkinData.PersonaPieceData("piece", "Hair", "00000000-0000-0000-0000-000000000001", false, "product")),
                List.of(new SkinData.PersonaPieceTintData("Hair", List.of("#00112233", "#00112233", "#00112233", "#00112233"))), true, trusted, profileHash);
    }

    private static List<NativeSkinChange> fragments(final SkinData skin) {
        final List<NativeSkinChange> fragments = new ArrayList<>();
        NativeSkinChange.split(UUID.randomUUID(), NativeSkinFragment.encode(skin), fragments::add);
        return fragments;
    }

    private static final class Fixture implements AutoCloseable {
        final UserConnection user = mock(UserConnection.class);
        final EmbeddedChannel channel = new EmbeddedChannel();
        final ChannelStorage channels = new ChannelStorage();
        final UUID nativePlayer = UUID.randomUUID();
        final UUID javaPlayer = UUID.randomUUID();
        final ClientPlayerEntity actor = mock(ClientPlayerEntity.class);
        final List<UUID> players = new ArrayList<>();
        final List<SkinData> skins = new ArrayList<>();
        final List<NativeSkinChange.Result> results = new ArrayList<>();
        final SkinChangeStorage storage;

        Fixture() {
            when(this.user.getChannel()).thenReturn(this.channel);
            when(this.user.getProtocolInfo()).thenReturn(mock(ProtocolInfo.class));
            when(this.user.getProtocolInfo().getClientState()).thenReturn(State.PLAY);
            when(this.user.getProtocolInfo().getUuid()).thenReturn(this.javaPlayer);
            this.channels.addChannels(List.of(NativeSkinFragment.CHANNEL, NativeSkinChange.Result.CHANNEL));
            when(this.user.get(ChannelStorage.class)).thenReturn(this.channels);
            final EntityTracker entities = mock(EntityTracker.class);
            when(this.user.get(EntityTracker.class)).thenReturn(entities);
            when(entities.getClientPlayer()).thenReturn(this.actor);
            when(this.actor.isInitiallySpawned()).thenReturn(true);
            when(this.actor.uniqueId()).thenReturn(-42L);
            final PlayerListStorage list = new PlayerListStorage();
            list.addPlayer(this.nativePlayer, -42L, "Native");
            list.addPlayer(this.javaPlayer, -43L, "Java");
            when(this.user.get(PlayerListStorage.class)).thenReturn(list);
            this.storage = new SkinChangeStorage(this.user, (player, skin) -> {
                this.players.add(player);
                this.skins.add(skin);
            }, this.results::add);
            when(this.user.get(SkinChangeStorage.class)).thenReturn(this.storage);
        }

        void advance(final int seconds) {
            this.channel.advanceTimeBy(seconds, TimeUnit.SECONDS);
            this.channel.runScheduledPendingTasks();
        }

        @Override
        public void close() {
            this.storage.onRemove();
            this.channel.finishAndReleaseAll();
        }
    }

}
