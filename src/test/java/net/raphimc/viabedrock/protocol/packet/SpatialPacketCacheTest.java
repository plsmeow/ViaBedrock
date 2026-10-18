/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class SpatialPacketCacheTest {

    private static final long RUNTIME_ID = 0x100000002L;
    private static final Position3f NETWORK_POSITION = new Position3f(10.25F, 20.5F, 30.75F);
    private static final Position3f NETWORK_ROTATION = rotation(12, 200, 254);

    @Test
    void ignoredLocalPacketsRetainTheirStreamBeforePredictionChangesLiveCoordinates() throws Exception {
        final var context = new Context();
        final var player = context.local(new Position3f(100, 200, 300));
        assertTrue(context.absolute().cancelled());
        assertEquals(NETWORK_POSITION, player.lastReceivedPosition());
        assertEquals(NETWORK_ROTATION, player.lastReceivedRotation());
        when(player.position()).thenReturn(new Position3f(400, 500, 600));
        when(player.rotation()).thenReturn(new Position3f(90, 90, 90));
        assertTrue(context.delta(2 | 32, true).cancelled());
        assertEquals(new Position3f(10.25F, -2.5F, 30.75F), player.lastReceivedPosition());
        assertEquals(new Position3f(NETWORK_ROTATION.x(), NETWORK_ROTATION.y(), MathUtil.byte2Float((byte) 45)), player.lastReceivedRotation());
        assertEquals(new Position3f(400, 500, 600), player.position());
        assertEquals(new Position3f(90, 90, 90), player.rotation());
    }

    @Test
    void remoteSparsePacketsUseReceivedCoordinatesAndAnglesInsteadOfLiveActorWrites() throws Exception {
        final var context = new Context();
        final Entity actor = new Entity(context.user, 21, RUNTIME_ID, "minecraft:player", 301,
                UUID.randomUUID(), EntityTypes26_3.PLAYER);
        when(context.tracker.getEntityByRid(RUNTIME_ID)).thenReturn(actor);
        actor.setPosition(new Position3f(1, 2, 3));
        actor.setRotation(new Position3f(4, 5, 6));
        try (var packets = mockStatic(PacketFactory.class)) {
            assertFalse(context.absolute().cancelled());
            actor.setPosition(new Position3f(100, 200, 300));
            actor.setRotation(new Position3f(40, 50, 60));
            final var translated = context.delta(2, true);
            final var expected = new Position3f(10.25F, -2.5F, 30.75F);
            assertEquals(expected, actor.position());
            assertEquals(NETWORK_ROTATION, actor.rotation());
            final ByteBuf output = Unpooled.wrappedBuffer(translated.bytes());
            try {
                assertEquals(ClientboundPackets26_3.ENTITY_POSITION_SYNC.getId(), Types.VAR_INT.read(output));
                assertEquals(actor.javaId(), Types.VAR_INT.read(output));
                assertEquals(1, Types.VAR_INT.read(output));
                assertEquals(1, Types.VAR_INT.read(output));
                assertEquals(expected.x(), Types.DOUBLE.read(output));
                assertEquals(expected.y(), Types.DOUBLE.read(output));
                assertEquals(expected.z(), Types.DOUBLE.read(output));
                assertEquals(3, Types.VAR_INT.read(output));
                assertEquals(NETWORK_ROTATION.y(), Types.FLOAT.read(output));
                assertEquals(NETWORK_ROTATION.x(), Types.FLOAT.read(output));
                assertTrue(Types.BOOLEAN.read(output));
                assertEquals(0, output.readableBytes());
            } finally {
                output.release();
            }
        }
    }

    @Test
    void firstSparseUpdateUsesPackedSpawnAnglesWithoutChangingTheSpawnRotation() throws Exception {
        final var context = new Context();
        final Entity actor = new Entity(context.user, 21, RUNTIME_ID, "minecraft:player", 301,
                UUID.randomUUID(), EntityTypes26_3.PLAYER);
        when(context.tracker.getEntityByRid(RUNTIME_ID)).thenReturn(actor);
        actor.setPosition(NETWORK_POSITION);
        final var spawnRotation = new Position3f(170.25F, -181.125F, 540.5F);
        actor.setRotation(spawnRotation);
        assertEquals(spawnRotation, actor.rotation());
        assertEquals((short) 0xFF, actor.lastReceivedMovementFlags());
        assertEquals(0, actor.lastReceivedInterpolationTicks());
        actor.setPosition(new Position3f(100, 200, 300));
        actor.setRotation(new Position3f(40, 50, 60));
        try (var packets = mockStatic(PacketFactory.class)) {
            assertFalse(context.delta(2 | 32, true).cancelled());
            assertEquals(new Position3f(NETWORK_POSITION.x(), -2.5F, NETWORK_POSITION.z()), actor.position());
            assertEquals(rotation(121, 127, 45), actor.rotation());
            assertEquals(actor.rotation(), actor.lastReceivedRotation());
        }
    }

    @Test
    void ignoredUpdatesRetainForceCompletionAndUnsignedTicksUntilAnAbsolutePacketReplacesThem() throws Exception {
        final var context = new Context();
        final var player = context.local(new Position3f(100, 200, 300));
        assertTrue(context.absolute((short) 8).cancelled());
        assertEquals((short) 8, player.lastReceivedMovementFlags());
        assertEquals(0, player.lastReceivedInterpolationTicks());
        assertTrue(context.delta(0, false, true, Long.MIN_VALUE).cancelled());
        assertEquals((short) 0xF8, player.lastReceivedMovementFlags());
        assertEquals(Long.MIN_VALUE, player.lastReceivedInterpolationTicks());
        assertTrue(context.absolute().cancelled());
        assertEquals((short) 0, player.lastReceivedMovementFlags());
        assertEquals(0, player.lastReceivedInterpolationTicks());
        assertEquals(NETWORK_POSITION, player.lastReceivedPosition());
        assertEquals(NETWORK_ROTATION, player.lastReceivedRotation());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_SPATIAL_METADATA", matches = ".+")
    void matchesNativeCompleteMovementCacheAcrossUnsignedDurationsAndForceCompletion() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_SPATIAL_METADATA")))).getAsJsonObject();
        for (var value : reference.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var context = new Context();
            final float live = row.get("liveCoordinate").getAsFloat();
            final var player = context.local(new Position3f(live, live + 1, live + 2));
            context.absolute();
            if (row.get("removed").getAsBoolean()) {
                when(context.tracker.getEntityByRid(RUNTIME_ID)).thenReturn(null);
            }
            assertTrue(context.delta(row.get("mask").getAsInt(), row.get("ground").getAsBoolean(),
                    row.get("forceCompletion").getAsBoolean(), Long.parseUnsignedLong(row.get("incomingTicks").getAsString())).cancelled());
            assertEquals(row.get("flags").getAsShort(), player.lastReceivedMovementFlags());
            assertEquals(Long.parseUnsignedLong(row.get("tick").getAsString()), player.lastReceivedInterpolationTicks());
            assertEquals(vector(row.getAsJsonArray("position")), player.lastReceivedPosition());
            final var angles = row.getAsJsonArray("rotationBytes");
            assertEquals(rotation(angles.get(0).getAsInt(), angles.get(1).getAsInt(), angles.get(2).getAsInt()), player.lastReceivedRotation());
            assertEquals(new Position3f(live, live + 1, live + 2), player.position());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_SPATIAL_BOOTSTRAP", matches = ".+")
    void matchesNativeSpawnBootstrapAndFirstSparsePacketAcrossEveryOmittedField() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_SPATIAL_BOOTSTRAP")))).getAsJsonObject();
        try (var packets = mockStatic(PacketFactory.class)) {
            for (var value : reference.getAsJsonArray("rows")) {
                final var row = value.getAsJsonObject();
                final var context = new Context();
                final Entity actor = new Entity(context.user, 21, RUNTIME_ID, "minecraft:player", 301,
                        UUID.randomUUID(), EntityTypes26_3.PLAYER);
                when(context.tracker.getEntityByRid(RUNTIME_ID)).thenReturn(actor);
                actor.setPosition(vector(row.getAsJsonArray("spawnPosition")));
                final var spawnRotation = vector(row.getAsJsonArray("spawnRotation"));
                actor.setRotation(spawnRotation);
                assertEquals(spawnRotation, actor.rotation());
                final float live = row.get("liveCoordinate").getAsFloat();
                actor.setPosition(new Position3f(live, live + 1, live + 2));
                actor.setRotation(Position3f.ZERO);
                assertFalse(context.delta(row.get("mask").getAsInt(), false).cancelled());
                assertEquals(vector(row.getAsJsonArray("position")), actor.position());
                assertEquals(actor.position(), actor.lastReceivedPosition());
                final var angles = row.getAsJsonArray("rotationBytes");
                assertEquals(rotation(angles.get(0).getAsInt(), angles.get(1).getAsInt(), angles.get(2).getAsInt()), actor.rotation());
                assertEquals(actor.rotation(), actor.lastReceivedRotation());
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_SPATIAL_CACHE", matches = ".+")
    void matchesOriginalNativeSparseMergeAndIgnoredLocalCachePublication() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_SPATIAL_CACHE")))).getAsJsonObject();
        for (var value : reference.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var context = new Context();
            final float live = row.get("liveCoordinate").getAsFloat();
            final var player = context.local(new Position3f(live, live + 1, live + 2));
            context.absolute();
            if (row.get("removed").getAsBoolean()) {
                when(context.tracker.getEntityByRid(RUNTIME_ID)).thenReturn(null);
            }
            assertTrue(context.delta(row.get("mask").getAsInt(), row.get("ground").getAsBoolean()).cancelled());
            assertEquals(vector(row.getAsJsonArray("position")), player.lastReceivedPosition());
            final var angles = row.getAsJsonArray("rotationBytes");
            assertEquals(rotation(angles.get(0).getAsInt(), angles.get(1).getAsInt(), angles.get(2).getAsInt()), player.lastReceivedRotation());
            assertEquals(new Position3f(live, live + 1, live + 2), player.position());
        }
    }

    private static Position3f vector(final JsonArray values) {
        return new Position3f(values.get(0).getAsFloat(), values.get(1).getAsFloat(), values.get(2).getAsFloat());
    }

    private static Position3f rotation(final int pitch, final int yaw, final int headYaw) {
        return new Position3f(MathUtil.byte2Float((byte) pitch), MathUtil.byte2Float((byte) yaw), MathUtil.byte2Float((byte) headYaw));
    }

    private static final class Context {
        private final UserConnection user = mock(UserConnection.class);
        private final EntityTracker tracker = mock(EntityTracker.class);
        private final TestProtocol protocol = new TestProtocol();

        private Context() {
            when(this.user.get(EntityTracker.class)).thenReturn(this.tracker);
        }

        private ClientPlayerEntity local(final Position3f position) {
            final var player = mock(ClientPlayerEntity.class, CALLS_REAL_METHODS);
            when(player.position()).thenReturn(position);
            when(player.rotation()).thenReturn(Position3f.ZERO);
            when(this.tracker.getClientPlayer()).thenReturn(player);
            when(this.tracker.getEntityByRid(RUNTIME_ID)).thenReturn(player);
            return player;
        }

        private Translation absolute() throws Exception {
            return this.absolute((short) 0);
        }

        private Translation absolute(final short flags) throws Exception {
            return this.translate(ClientboundBedrockPackets.MOVE_ENTITY_ABSOLUTE, input -> {
                BedrockTypes.UNSIGNED_VAR_LONG.write(input, RUNTIME_ID);
                Types.UNSIGNED_BYTE.write(input, flags);
                BedrockTypes.POSITION_3F.write(input, NETWORK_POSITION);
                for (int angle : new int[]{12, 200, 254}) {
                    Types.BYTE.write(input, (byte) angle);
                }
            });
        }

        private Translation delta(final int mask, final boolean onGround) throws Exception {
            return this.delta(mask, onGround, false, 0x100000005L);
        }

        private Translation delta(final int mask, final boolean onGround, final boolean forceCompletion, final long interpolationTicks) throws Exception {
            return this.translate(ClientboundBedrockPackets.MOVE_ENTITY_DELTA, input -> {
                BedrockTypes.UNSIGNED_VAR_LONG.write(input, RUNTIME_ID);
                final float[] positions = {-1.25F, -2.5F, -3.75F};
                final int[] angles = {240, 30, 45};
                for (int axis = 0; axis < 3; axis++) {
                    final boolean supplied = (mask & 1 << axis) != 0;
                    Types.BOOLEAN.write(input, supplied);
                    if (supplied) {
                        BedrockTypes.FLOAT_LE.write(input, positions[axis]);
                    }
                }
                for (int axis = 0; axis < 3; axis++) {
                    final boolean supplied = (mask & 1 << axis + 3) != 0;
                    Types.BOOLEAN.write(input, supplied);
                    if (supplied) {
                        Types.BYTE.write(input, (byte) angles[axis]);
                    }
                }
                Types.BOOLEAN.write(input, onGround);
                Types.BOOLEAN.write(input, false);
                Types.BOOLEAN.write(input, false);
                Types.BOOLEAN.write(input, forceCompletion);
                BedrockTypes.UNSIGNED_VAR_LONG.write(input, interpolationTicks);
            });
        }

        private Translation translate(final ClientboundBedrockPackets type, final Consumer<ByteBuf> encode) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            final ByteBuf output = Unpooled.buffer();
            try {
                encode.accept(input);
                final var packet = new PacketWrapperImpl(type, input, this.user);
                this.protocol.translate(packet);
                assertEquals(0, input.readableBytes());
                if (!packet.isCancelled()) {
                    packet.writeToBuffer(output);
                }
                return new Translation(packet.isCancelled(), ByteBufUtil.getBytes(output));
            } finally {
                input.release();
                output.release();
            }
        }
    }

    private record Translation(boolean cancelled, byte[] bytes) {
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            EntityPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
