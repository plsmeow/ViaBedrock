/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.packet.CameraPackets;
import net.raphimc.viabedrock.protocol.storage.CameraEffectsStorage;
import org.mockito.ArgumentCaptor;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.ActorPriorities;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.ActorPriority;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Category;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Command;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Definitions;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Preset;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Priority;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.EnumMap;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

class CameraAimAssistDataTest {

    @Test
    void registryReplacementAndPriorityUpsertsHaveIndependentLifetimes() {
        final var registry = new CameraAimAssistRegistry();
        final var original = new Category("category", List.of(new Priority("actor", 100)), List.of(), List.of(), List.of(), 30, null);
        registry.apply(new Definitions(List.of(original), List.of(preset("preset")), 0));
        registry.apply(new ActorPriorities(List.of(new ActorPriority(7, 11, 23, 100), new ActorPriority(-2, 4, 5, -2))));
        registry.apply(new ActorPriorities(List.of(new ActorPriority(7, 11, 23, 30))));
        assertEquals(30, registry.priority(7, 11, 23));
        assertEquals(-2, registry.priority(-2, 4, 5));
        assertEquals(0, registry.priority(7, 11, 24));
        final var changed = new Category("category", List.of(), List.of(), List.of(), List.of(), null, -1);
        registry.apply(new Definitions(List.of(changed), List.of(preset("other")), 1));
        assertEquals(changed, registry.categories().get("category"));
        assertEquals(2, registry.presets().size());
        registry.submit(command("preset", 30, 50, 8.5F, 0, 0));
        registry.tick();
        registry.apply(new Definitions(List.of(), List.of(), 2));
        assertEquals(2, registry.presets().size());
        registry.apply(new Definitions(List.of(), List.of(), 0));
        assertTrue(registry.presets().isEmpty());
        assertTrue(registry.categories().isEmpty());
        assertNotNull(registry.active());
        assertEquals(30, registry.priority(7, 11, 23));
    }

    @Test
    void pendingRequestsPreserveNativeLookupBoundsClearAndLastWriteOrder() {
        final var registry = new CameraAimAssistRegistry();
        registry.apply(new Definitions(List.of(), List.of(preset("known")), 0));
        registry.submit(command("known", 10, 90, 16, 255, 7));
        assertFalse(registry.submit(command("unknown", 40, 40, 4, 0, 0)));
        assertNull(registry.active());
        assertTrue(registry.tick());
        assertTrue(registry.active().distanceMode());
        registry.submit(command("", 20, 30, 8, 0, 0));
        registry.submit(command("", 9, 30, 8, 0, 0));
        assertFalse(registry.tick());
        assertEquals(10, registry.active().angleX());
        registry.submit(command("", Float.NaN, 30, 8, 0, 0));
        assertFalse(registry.tick());
        assertEquals(10, registry.active().angleX());
        registry.submit(command("", 20, 30, 8, 0, 0));
        assertTrue(registry.tick());
        assertEquals(20, registry.active().angleX());
        registry.submit(command("unknown", Float.NaN, Float.NaN, Float.NaN, 255, 1));
        assertTrue(registry.tick());
        assertNull(registry.active());
        assertFalse(registry.tick());
    }

    @Test
    void oversizedRetainedUnionRejectsBothTablesBeforeMutation() {
        final var registry = new CameraAimAssistRegistry();
        final var full = IntStream.range(0, CameraAimAssistData.MAX_ENTRIES).mapToObj(i -> preset(Integer.toString(i))).toList();
        registry.apply(new Definitions(List.of(), full, 0));
        final var addedCategory = new Category("new", List.of(), List.of(), List.of(), List.of(), null, null);
        assertThrows(IllegalArgumentException.class, () -> registry.apply(new Definitions(List.of(addedCategory), List.of(preset("overflow")), 1)));
        assertEquals(CameraAimAssistData.MAX_ENTRIES, registry.presets().size());
        assertTrue(registry.categories().isEmpty());
        final var b = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(b, CameraAimAssistData.MAX_ENTRIES + 1);
            assertThrows(IllegalArgumentException.class, () -> Definitions.TYPE.read(b));
            b.clear();
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(b, Integer.MAX_VALUE);
            assertThrows(IllegalArgumentException.class, () -> Command.TYPE.read(b));
        } finally {
            b.release();
        }
    }

    @Test
    void capturedTargetPacketsDecodeAndRoundTripEveryByte() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var packets = JsonParser.parseString(Files.readString(Path.of(source).resolve("selected-packets.json"))).getAsJsonArray();
        final var protocol = mock(BedrockProtocol.class);
        CameraPackets.register(protocol);
        final var handlers = new EnumMap<ClientboundBedrockPackets, PacketHandler>(ClientboundBedrockPackets.class);
        for (final var type : List.of(ClientboundBedrockPackets.CAMERA_AIM_ASSIST, ClientboundBedrockPackets.CAMERA_AIM_ASSIST_PRESETS,
                ClientboundBedrockPackets.CAMERA_AIM_ASSIST_ACTOR_PRIORITY)) {
            final var handler = ArgumentCaptor.forClass(PacketHandler.class);
            verify(protocol).registerClientbound(eq(type), isNull(), handler.capture());
            handlers.put(type, handler.getValue());
        }
        final var user = mock(UserConnection.class);
        final var storage = new CameraEffectsStorage(user);
        when(user.get(CameraEffectsStorage.class)).thenReturn(storage);
        final var registry = storage.aimAssist();
        int commands = 0;
        int definitions = 0;
        int priorities = 0;
        for (final var element : packets) {
            final byte[] bytes = HexFormat.of().parseHex(element.getAsJsonObject().get("hex").getAsString());
            final var input = Unpooled.wrappedBuffer(bytes);
            final var output = Unpooled.buffer();
            try {
                final int header = BedrockTypes.UNSIGNED_VAR_INT.readPrimitive(input);
                BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(output, header);
                final int bodyStart = input.readerIndex();
                switch (header & 1023) {
                    case 316 -> {
                        roundTrip(Command.TYPE, input, output);
                        commands++;
                    }
                    case 320 -> {
                        roundTrip(Definitions.TYPE, input, output);
                        definitions++;
                    }
                    case 339 -> {
                        roundTrip(ActorPriorities.TYPE, input, output);
                        priorities++;
                    }
                    default -> fail("Unexpected packet");
                }
                assertFalse(input.isReadable());
                assertArrayEquals(bytes, ByteBufUtil.getBytes(output));
                input.readerIndex(bodyStart);
                final var type = ClientboundBedrockPackets.getPacket(header & 1023);
                final var wrapper = new PacketWrapperImpl(type, input, user);
                handlers.get(type).handle(wrapper);
                assertTrue(wrapper.isCancelled());
                registry.tick();
            } finally {
                input.release();
                output.release();
            }
        }
        assertEquals(5, commands);
        assertEquals(3, definitions);
        assertEquals(2, priorities);
        assertEquals(4, registry.categories().size());
        assertEquals(2, registry.presets().size());
        assertEquals(13, registry.actorPriorities().size());
        assertNull(registry.active());
        final var invalid = Unpooled.buffer();
        try {
            Command.TYPE.write(invalid, command("", 30, 50, 8.5F, 0, 0));
            invalid.writeByte(1);
            final var wrapper = new PacketWrapperImpl(ClientboundBedrockPackets.CAMERA_AIM_ASSIST, invalid, user);
            assertThrows(IllegalArgumentException.class, () -> handlers.get(ClientboundBedrockPackets.CAMERA_AIM_ASSIST).handle(wrapper));
            assertFalse(registry.tick());
            assertNull(registry.active());
        } finally {
            invalid.release();
        }
    }

    @Test
    void finiteTargetRequestUpdatesMatchNativeBoundsAndRetainedFields() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var rows = JsonParser.parseString(Files.readString(Path.of(source).resolve("native-requests.json"))).getAsJsonObject().getAsJsonArray("cases");
        int compared = 0;
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            final var angle = row.getAsJsonArray("angle");
            if (angle.get(0).getAsJsonPrimitive().isString() || angle.get(1).getAsJsonPrimitive().isString()
                    || row.get("distance").getAsJsonPrimitive().isString()) {
                continue;
            }
            final var registry = new CameraAimAssistRegistry();
            registry.apply(new Definitions(List.of(), List.of(preset("probe:base"), preset("probe:new")), 0));
            registry.submit(command("probe:base", 45, 35, 8.5F, 0, 0));
            registry.tick();
            registry.submit(new Command("probe:new", angle.get(0).getAsFloat(), angle.get(1).getAsFloat(), row.get("distance").getAsFloat(), row.get("mode").getAsInt(), 0, true));
            assertEquals(row.get("accepted").getAsBoolean(), registry.tick(), row.toString());
            final JsonObject active = row.getAsJsonObject("active");
            assertEquals(active.get("preset").getAsString(), registry.active().preset());
            assertEquals(active.getAsJsonArray("values").get(0).getAsFloat(), registry.active().angleX());
            assertEquals(active.getAsJsonArray("values").get(1).getAsFloat(), registry.active().angleY());
            assertEquals(active.getAsJsonArray("values").get(2).getAsFloat(), registry.active().distance());
            assertEquals(active.get("mode").getAsInt() != 0, registry.active().distanceMode());
            assertEquals(active.get("debug").getAsInt() != 0, registry.active().debug());
            compared++;
        }
        assertEquals(432, compared);
    }

    private static <T> T roundTrip(final Type<T> type, final ByteBuf input, final ByteBuf output) {
        final T value = type.read(input);
        type.write(output, value);
        return value;
    }

    private static Command command(final String preset, final float x, final float y, final float distance, final int mode, final int action) {
        return new Command(preset, x, y, distance, mode, action, false);
    }

    private static Preset preset(final String name) {
        return new Preset(name, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null);
    }

}
