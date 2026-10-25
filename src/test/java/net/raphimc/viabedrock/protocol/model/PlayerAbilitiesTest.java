/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerAuthInputData;
import net.raphimc.viabedrock.protocol.packet.ClientPlayerPackets;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.model.PlayerAbilitiesType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

class PlayerAbilitiesTest {

    @Test
    void highestDeclaringLayerOwnsEachBooleanIncludingExplicitFalse() {
        final var abilities = decode(List.of(
                new Layer(0, bit(AbilitiesIndex.Instabuild), bit(AbilitiesIndex.Instabuild), 0, 0, 0),
                new Layer(1, bit(AbilitiesIndex.Instabuild) | bit(AbilitiesIndex.MayFly), bit(AbilitiesIndex.Instabuild) | bit(AbilitiesIndex.MayFly), 0, 0, 0),
                new Layer(5, bit(AbilitiesIndex.MayFly), 0, 0, 0, 0),
                new Layer(3, bit(AbilitiesIndex.Instabuild), 0, 0, 0, 0)));
        assertFalse(abilities.getBooleanValue(AbilitiesIndex.Instabuild));
        assertFalse(abilities.getBooleanValue(AbilitiesIndex.MayFly));
        assertFalse(abilities.getBooleanValue(AbilitiesIndex.Flying));
        abilities.abilityLayers().remove(SerializedAbilitiesData_SerializedAbilitiesLayer.Commands);
        assertTrue(abilities.getBooleanValue(AbilitiesIndex.Instabuild));
        abilities.abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, false);
        assertFalse(abilities.getBooleanValue(AbilitiesIndex.Instabuild));
        abilities.abilityLayers().remove(SerializedAbilitiesData_SerializedAbilitiesLayer.Base);
        assertTrue(abilities.getBooleanValue(AbilitiesIndex.Instabuild));
    }

    @Test
    void eachFloatUsesItsOwnHighestOwnerWithoutFallingThroughZero() {
        final int allSpeeds = bit(AbilitiesIndex.FlySpeed) | bit(AbilitiesIndex.WalkSpeed) | bit(AbilitiesIndex.VerticalFlySpeed);
        final var abilities = decode(List.of(
                new Layer(4, bit(AbilitiesIndex.FlySpeed) | bit(AbilitiesIndex.WalkSpeed), 0, 0, 0, 0x7FC00001),
                new Layer(1, allSpeeds, 0, 0x3DCCCCCD, 0x3F800000, 0x3D4CCCCD),
                new Layer(5, bit(AbilitiesIndex.VerticalFlySpeed), 0, 0, 0x80000000, 0)));
        assertEquals(0, Float.floatToRawIntBits(abilities.getFloatValue(AbilitiesIndex.FlySpeed)));
        assertEquals(0x7FC00001, Float.floatToRawIntBits(abilities.getFloatValue(AbilitiesIndex.WalkSpeed)));
        assertEquals(0x80000000, Float.floatToRawIntBits(abilities.getFloatValue(AbilitiesIndex.VerticalFlySpeed)));
        abilities.abilityLayers().remove(SerializedAbilitiesData_SerializedAbilitiesLayer.Editor);
        assertEquals(0x3DCCCCCD, Float.floatToRawIntBits(abilities.getFloatValue(AbilitiesIndex.FlySpeed)));
    }

    @Test
    void laterEntriesReplaceTheirLayerAndUnknownLayersAddressBase() {
        for (final int invalid : new int[]{6, 65535}) {
            final var abilities = decode(List.of(
                    new Layer(1, bit(AbilitiesIndex.Instabuild), bit(AbilitiesIndex.Instabuild), 0, 0, 0),
                    new Layer(invalid, bit(AbilitiesIndex.WalkSpeed), 0, 0, 0, 0x3DCCCCCD)));
            assertEquals(1, abilities.abilityLayers().size());
            final var base = abilities.abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.Base);
            assertNotNull(base);
            assertFalse(base.abilitiesSet().contains(AbilitiesIndex.Instabuild));
            assertFalse(abilities.getBooleanValue(AbilitiesIndex.Instabuild));
            assertEquals(0x3DCCCCCD, Float.floatToRawIntBits(abilities.getFloatValue(AbilitiesIndex.WalkSpeed)));
        }
        final var duplicate = decode(List.of(
                new Layer(3, bit(AbilitiesIndex.Instabuild), bit(AbilitiesIndex.Instabuild), 0, 0, 0),
                new Layer(3, 0, 0, 0, 0, 0)));
        assertFalse(duplicate.getBooleanValue(AbilitiesIndex.Instabuild));
    }

    @Test
    void actualJavaAbilitiesPacketUsesTheResolvedLayers() {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.CONFIGURATION);
        final var player = new ClientPlayerEntity(user, 8, UUID.randomUUID(), new PlayerAbilities(7, (byte) 1, (byte) 0));
        final int flags = bit(AbilitiesIndex.Instabuild) | bit(AbilitiesIndex.MayFly) | bit(AbilitiesIndex.Flying) | bit(AbilitiesIndex.Invulnerable);
        final var abilities = decode(List.of(
                new Layer(1, flags | bit(AbilitiesIndex.FlySpeed) | bit(AbilitiesIndex.WalkSpeed), flags, 0x3DCCCCCD, 0, 0x3DCCCCCD),
                new Layer(4, bit(AbilitiesIndex.Instabuild) | bit(AbilitiesIndex.Flying) | bit(AbilitiesIndex.FlySpeed), 0, 0, 0, 0),
                new Layer(5, bit(AbilitiesIndex.MayFly) | bit(AbilitiesIndex.Invulnerable), 0, 0, 0, 0)));
        final var packet = new PacketWrapperImpl(ClientboundPackets26_3.PLAYER_ABILITIES, null, user);
        try (var transport = mockStatic(PacketFactory.class)) {
            player.setAbilities(abilities, packet);
        }
        assertEquals((byte) 0, packet.get(Types.BYTE, 0));
        assertEquals(0, Float.floatToRawIntBits(packet.get(Types.FLOAT, 0)));
        assertEquals(0x3DCCCCCD, Float.floatToRawIntBits(packet.get(Types.FLOAT, 1)));
    }

    @Test
    void flightInputUpdatesBaseAndKeepsQuickStopBeforeServerAcknowledgment() throws Exception {
        final var user = mock(UserConnection.class);
        final var tracker = mock(EntityTracker.class);
        when(user.get(EntityTracker.class)).thenReturn(tracker);
        final var abilities = new PlayerAbilities(7, (byte) 1, (byte) 0);
        final var base = abilities.abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.Base);
        base.setAbility(AbilitiesIndex.MayFly, true);
        final var player = new ClientPlayerEntity(user, 8, UUID.randomUUID(), abilities);
        when(tracker.getClientPlayer()).thenReturn(player);
        final var protocol = mock(BedrockProtocol.class);
        ClientPlayerPackets.register(protocol);
        final var handler = ArgumentCaptor.forClass(PacketHandler.class);
        verify(protocol).registerServerbound(eq(ServerboundPackets26_3.PLAYER_ABILITIES), isNull(), handler.capture());
        final var start = new PacketWrapperImpl(ServerboundPackets26_3.PLAYER_ABILITIES, null, user);
        start.write(Types.BYTE, (byte) 2);
        start.resetReader();
        handler.getValue().handle(start);
        final boolean startedFlying = abilities.getBooleanValue(AbilitiesIndex.Flying);
        final boolean baseStartedFlying = base.abilityValues().contains(AbilitiesIndex.Flying);
        final boolean startRequested = player.authInputData().contains(PlayerAuthInputData.StartFlying);
        player.authInputData().clear();
        final var stop = new PacketWrapperImpl(ServerboundPackets26_3.PLAYER_ABILITIES, null, user);
        stop.write(Types.BYTE, (byte) 0);
        stop.resetReader();
        handler.getValue().handle(stop);
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StopFlying));
        assertTrue(startedFlying);
        assertTrue(baseStartedFlying);
        assertTrue(startRequested);
        assertFalse(abilities.getBooleanValue(AbilitiesIndex.Flying));
        assertFalse(base.abilityValues().contains(AbilitiesIndex.Flying));
    }

    @Test
    void decodedLayersMatchOriginalPredicatesAndPacketApplications() throws Exception {
        final String fixture = System.getenv("STACKANVIL_NATIVE_ABILITY_LAYERS");
        assumeTrue(fixture != null);
        final Path directory = Path.of(fixture);
        final var booleans = JsonParser.parseString(Files.readString(directory.resolve("native-instabuild.json"))).getAsJsonObject();
        for (final var value : booleans.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var states = row.getAsJsonArray("layers");
            final var layers = new ArrayList<Layer>();
            for (int index = 0; index < states.size(); index++) {
                final int state = states.get(index).getAsInt();
                if (state >= 0) {
                    layers.add(new Layer(index, bit(AbilitiesIndex.Instabuild), state << AbilitiesIndex.Instabuild.getValue(), 0, 0, 0));
                }
            }
            assertEquals(row.get("result").getAsBoolean(), decode(layers).getBooleanValue(AbilitiesIndex.Instabuild), row::toString);
        }
        final var floats = JsonParser.parseString(Files.readString(directory.resolve("native-walk-speed.json"))).getAsJsonObject();
        for (final var value : floats.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var states = row.getAsJsonArray("layers");
            final var layers = new ArrayList<Layer>();
            for (int index = 0; index < states.size(); index++) {
                if (!states.get(index).isJsonNull()) {
                    layers.add(new Layer(index, bit(AbilitiesIndex.WalkSpeed), 0, 0, 0, (int) states.get(index).getAsLong()));
                }
            }
            assertEquals((int) row.get("result").getAsLong(), Float.floatToRawIntBits(decode(layers).getFloatValue(AbilitiesIndex.WalkSpeed)), row::toString);
        }
        final var packets = JsonParser.parseString(Files.readString(directory.resolve("native-layer-packets.json"))).getAsJsonObject();
        for (final var value : packets.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var layers = new ArrayList<Layer>();
            for (final var input : row.getAsJsonArray("entries")) {
                final var entry = input.getAsJsonObject();
                layers.add(new Layer(entry.get("layer").getAsInt(), entry.get("set").getAsInt(),
                        entry.has("values") ? entry.get("values").getAsInt() : 0,
                        entry.has("fly") ? (int) entry.get("fly").getAsLong() : 0,
                        entry.has("vertical") ? (int) entry.get("vertical").getAsLong() : 0,
                        entry.has("walk") ? (int) entry.get("walk").getAsLong() : 0));
            }
            final var decoded = decode(layers);
            assertEquals(row.get("result").getAsBoolean(), decoded.getBooleanValue(AbilitiesIndex.Instabuild), row::toString);
            for (int index = 0; index < 6; index++) {
                final var expected = row.getAsJsonArray("layers").get(index).getAsJsonObject();
                final var actual = decoded.abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.getByValue(index));
                assertEquals(expected.get("type").getAsInt() != 1, actual != null && actual.abilitiesSet().contains(AbilitiesIndex.Instabuild), row::toString);
                assertEquals(expected.get("walkType").getAsInt() != 1, actual != null && actual.abilitiesSet().contains(AbilitiesIndex.WalkSpeed), row::toString);
                if (expected.get("type").getAsInt() != 1) {
                    assertEquals(expected.get("value").getAsInt() != 0, actual.abilityValues().contains(AbilitiesIndex.Instabuild), row::toString);
                }
                if (expected.get("walkType").getAsInt() != 1) {
                    assertEquals((int) expected.get("walk").getAsLong(), Float.floatToRawIntBits(actual.walkSpeed()), row::toString);
                }
            }
        }
    }

    private static int bit(final AbilitiesIndex ability) {
        return 1 << ability.getValue();
    }

    private static PlayerAbilities decode(final List<Layer> layers) {
        final var buffer = Unpooled.buffer();
        try {
            buffer.writeLongLE(7);
            buffer.writeByte(1);
            buffer.writeByte(0);
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(buffer, layers.size());
            for (final var layer : layers) {
                buffer.writeShortLE(layer.index);
                buffer.writeIntLE(layer.set);
                buffer.writeIntLE(layer.values);
                buffer.writeIntLE(layer.fly);
                buffer.writeIntLE(layer.vertical);
                buffer.writeIntLE(layer.walk);
            }
            final var decoded = new PlayerAbilitiesType().read(buffer);
            assertFalse(buffer.isReadable());
            return decoded;
        } finally {
            buffer.release();
        }
    }

    private record Layer(int index, int set, int values, int fly, int vertical, int walk) { }

}
