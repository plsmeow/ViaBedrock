/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.FogState;
import net.raphimc.viabedrock.api.resourcepack.BaseGameVersion;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.content.ZipContent;
import net.raphimc.viabedrock.api.resourcepack.definition.FogDefinitions;
import net.raphimc.viabedrock.api.resourcepack.definition.BiomeDefinitions;
import net.raphimc.viabedrock.api.util.FileSystemUtil;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FogStorageTest {

    @Test
    void reResolvesResourceOwnershipAndReplacesRatherThanAppendsStacks() {
        final var storage = new FogStorage(mock(UserConnection.class));
        final var definitions = mock(FogDefinitions.class);
        final var resources = resources(definitions, Map.of());
        final var current = new FogState.Distance(0, 16, 0xFFFFFF, false);
        final var older = new FogState.Distance(0, 32, 0, false);
        final String identifier = "test:world";
        storage.update(new String[]{identifier});
        when(definitions.get(identifier)).thenReturn(new FogDefinitions.FogDefinition(identifier, Map.of(), Map.of("air", current)));
        final var first = storage.snapshot(resources);
        when(definitions.get(identifier)).thenReturn(new FogDefinitions.FogDefinition(identifier, Map.of(), Map.of("air", older)));
        assertSame(older, command(storage.snapshot(resources), "air"));
        assertSame(current, command(first, "air"));
        storage.update(new String[]{"test:missing"});
        assertNull(command(storage.snapshot(resources), "air"));
        storage.update(new String[0]);
        final var cleared = storage.snapshot(resources);
        assertTrue(cleared.layers().isEmpty());
        assertEquals(new FogState.Distance(0.92F, 1F, 0xABD2FF, true), cleared.defaults().get("air"));
    }

    @Test
    void publishesOnlyAfterJoinPlayAndChannelRegistrationIncludingEmptyReset() {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var resources = mock(ResourcePackStorage.class);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        when(resources.getFogs()).thenReturn(mock(FogDefinitions.class));
        when(resources.getBiomes()).thenReturn(mock(BiomeDefinitions.class));
        final var storage = new FogStorage(user);
        final var output = mock(PacketWrapper.class);
        try (var packets = mockStatic(PacketWrapper.class)) {
            packets.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(output);
            storage.sendSnapshot();
            storage.markJoined();
            storage.sendSnapshot();
            channels.addChannels(List.of(FogState.CHANNEL));
            when(info.getServerState()).thenReturn(State.CONFIGURATION);
            storage.sendSnapshot();
            verifyNoInteractions(output);
            when(info.getServerState()).thenReturn(State.PLAY);
            storage.sendSnapshot();
            verify(output).write(FogState.TYPE, storage.snapshot(resources));
        }
    }

    @Test
    void worldReplacementPublishesInheritedLegacyMediaAndClearedModernFallback() {
        final var lower = pack("""
                {"default":{"fog_identifier":"test:default"},"the_end":{"fog_identifier":"test:end"}}
                """);
        lower.content().putString("fogs/default.json", fog("test:default", "air", 24, "#00FF00"));
        lower.content().putString("fogs/end.json", fog("test:end", "air", 48, "#0000FF"));
        final var upper = pack("""
                {"the_end":{"fog_identifier":"test:water","inherit_from_prior_fog":true}}
                """);
        upper.content().putString("fogs/water.json", fog("test:water", "water", 8, "#00FF00"));
        upper.content().putString("biomes/end.json", """
                {"minecraft:client_biome":{"description":{"identifier":"minecraft:the_end"},
                 "components":{"minecraft:fog_appearance":{"fog_identifier":"test:modern"}}}}
                """);
        upper.content().putString("fogs/modern.json", fog("test:modern", "air", 32, "#FF0000"));
        final var clear = pack("{\"default\":{\"remove_all_prior_fog\":true}}");
        final var storage = new FogStorage(mock(UserConnection.class));
        final var first = storage.snapshot(resources(lower, upper));
        assertEquals(new FogState.Distance(0, 48, 0x0000FF, false), biome(first, "air"));
        assertEquals(new FogState.Distance(0, 8, 0x00FF00, false), biome(first, "water"));
        assertEquals(new FogState.Distance(0, 24, 0x00FF00, false), first.defaults().get("air"));
        final var replaced = storage.snapshot(resources(lower, upper, clear));
        assertEquals(new FogState.Distance(0, 32, 0xFF0000, false), biome(replaced, "air"));
        assertEquals(new FogState.Distance(0.92F, 1F, 0xABD2FF, true), replaced.defaults().get("air"));
        assertEquals(48, biome(first, "air").end());
    }

    @Test
    void nativeCompiledDefaultsSurviveWaterOnlyAndColorOnlyDefaultEntries() {
        final var waterOnly = pack("{\"default\":{\"fog_identifier\":\"test:water\"}}");
        waterOnly.content().putString("fogs/water.json", fog("test:water", "water", 8, "#00FF00"));
        final var storage = new FogStorage(mock(UserConnection.class));
        final var state = storage.snapshot(resources(waterOnly));
        assertEquals(new FogState.Distance(0.92F, 1F, 0xABD2FF, true), state.defaults().get("air"));
        assertEquals(new FogState.Distance(0, 8, 0x00FF00, false), state.defaults().get("water"));

        final var colored = pack("""
                {"default":{"fog_color":"#102030","water_fog_color":"#405060","water_fog_distance":12}}
                """);
        final var coloredState = storage.snapshot(resources(colored));
        assertEquals(new FogState.Distance(0.92F, 1F, 0x102030, true), coloredState.defaults().get("air"));
        assertEquals(new FogState.Distance(0, 12, 0x405060, false), coloredState.defaults().get("water"));
    }

    @Test
    void vanillaPlainsBesideMeadowBlendTowardTheAirDefaultInsteadOfBlack() throws IOException, URISyntaxException {
        // Most vanilla biomes override only water fog, while mountain and cave biomes also define air. A camera near
        // that boundary passes the plains share to the data default, which must define air.
        final var state = new FogStorage(mock(UserConnection.class)).snapshot(vanillaResources());
        assertFalse(state.biomes().get("minecraft:plains").distances().containsKey("air"));
        assertTrue(state.biomes().get("minecraft:meadow").distances().containsKey("air"));
        assertEquals(new FogState.Distance(0.92F, 1F, 0xABD2FF, true), state.defaults().get("air"));
    }

    private static FogState.Distance command(final FogState state, final String medium) {
        assertEquals(1, state.layers().size());
        return state.layers().get(0).distances().get(medium);
    }

    private static FogState.Distance biome(final FogState state, final String medium) {
        return state.biomes().get("minecraft:the_end").distances().get(medium);
    }

    private static String fog(final String identifier, final String medium, final int end, final String color) {
        return """
                {"minecraft:fog_settings":{"description":{"identifier":"%s"},"distance":{"%s":
                {"fog_color":"%s","fog_start":0,"fog_end":%d,"render_distance_type":"fixed"}}}}
                """.formatted(identifier, medium, color, end);
    }

    private static ResourcePack pack(final String biomes) {
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                + "\",\"version\":[1,0,0],\"name\":\"test\"}}");
        content.putString("biomes_client.json", "{\"biomes\":" + biomes + "}");
        return new ResourcePack(content);
    }

    /** The bundled vanilla stack, bottom to top, as a modern world without server packs loads it. */
    private static ResourcePackStorage vanillaResources() throws IOException, URISyntaxException {
        final Map<ResourcePack.Key, ResourcePack> packs = new HashMap<>();
        for (final byte[] data : FileSystemUtil.getFilesInDirectory("assets/viabedrock/resource_packs").values()) {
            final var pack = new ResourcePack(new ZipContent(data));
            packs.put(pack.key(), pack);
        }
        final List<ResourcePack> stack = new ArrayList<>();
        try (var order = FogStorageTest.class.getResourceAsStream("/assets/viabedrock/data/custom/vanilla_resource_packs.json")) {
            for (final var key : JsonParser.parseString(new String(order.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray()) {
                stack.add(packs.get(ResourcePack.Key.fromString(key.getAsString())));
            }
        }
        final var resources = mock(ResourcePackStorage.class);
        when(resources.getPackStackBottomToTop()).thenReturn(stack);
        when(resources.getBaseGameVersion()).thenReturn(BaseGameVersion.CURRENT);
        final var biomes = new BiomeDefinitions(resources);
        final var fogs = new FogDefinitions(resources);
        when(resources.getBiomes()).thenReturn(biomes);
        when(resources.getFogs()).thenReturn(fogs);
        return resources;
    }

    private static ResourcePackStorage resources(final ResourcePack... packs) {
        final var resources = mock(ResourcePackStorage.class);
        when(resources.getPackStackBottomToTop()).thenReturn(List.of(packs));
        when(resources.getBaseGameVersion()).thenReturn(BaseGameVersion.CURRENT);
        for (ResourcePack pack : packs) {
            when(resources.isServerPack(pack)).thenReturn(true);
        }
        final var biomes = new BiomeDefinitions(resources);
        final var fogs = new FogDefinitions(resources);
        when(resources.getBiomes()).thenReturn(biomes);
        when(resources.getFogs()).thenReturn(fogs);
        return resources;
    }

    private static ResourcePackStorage resources(final FogDefinitions definitions, final Map<String, List<String>> bindings) {
        final var resources = mock(ResourcePackStorage.class);
        final var biomes = mock(BiomeDefinitions.class);
        when(resources.getFogs()).thenReturn(definitions);
        when(resources.getBiomes()).thenReturn(biomes);
        when(biomes.fogBindings()).thenReturn(bindings);
        when(biomes.defaultFog()).thenReturn(List.of());
        when(biomes.defaultAirColor()).thenReturn(null);
        when(biomes.defaultWaterColor()).thenReturn(null);
        when(biomes.defaultWaterDistance()).thenReturn(null);
        return resources;
    }

}
