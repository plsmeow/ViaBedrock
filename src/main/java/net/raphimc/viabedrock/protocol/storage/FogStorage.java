/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.FogState;
import net.raphimc.viabedrock.api.resourcepack.definition.BiomeDefinitions;
import net.raphimc.viabedrock.api.resourcepack.definition.FogDefinitions;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FogStorage extends StoredObject {

    /**
     * Compiled data-default distances from native 1.26.60.5 (0x14f123620..0x14f1236b0). The last fog layer starts
     * from these settings, then a world's default entry overrides their colors.
     */
    private static final Map<String, FogState.Distance> NATIVE_DEFAULT_DISTANCES = Map.of(
            "air", new FogState.Distance(0.92F, 1F, 0xABD2FF, true),
            "weather", new FogState.Distance(0.23F, 0.7F, 0x666666, true),
            "water", new FogState.Distance(0F, 15F, 0x44AFF5, false),
            "lava", new FogState.Distance(0F, 0.64F, 0x991A00, false),
            "lava_resistance", new FogState.Distance(2F, 4F, 0x991A00, false)
    );

    private List<String> identifiers = List.of();
    private boolean joined;

    public FogStorage(final UserConnection user) {
        super(user);
    }

    public void update(final String[] identifiers) {
        if (identifiers.length > FogState.MAX_LAYERS) {
            throw new IllegalArgumentException("Too many native fog layers");
        }
        this.identifiers = List.copyOf(Arrays.asList(identifiers));
    }

    public FogState snapshot(final ResourcePackStorage resources) {
        final FogDefinitions definitions = resources.getFogs();
        final Map<String, FogState.Layer> biomes = new LinkedHashMap<>();
        for (final var binding : resources.getBiomes().fogBindings().entrySet()) {
            final FogDefinitions.FogDefinition definition = definitions.resolve(binding.getValue());
            if (definition != null) {
                biomes.put(binding.getKey(), new FogState.Layer(definition.identifier(), definition.distances()));
            }
        }
        final FogDefinitions.FogDefinition defaults = definitions.resolve(resources.getBiomes().defaultFog());
        return new FogState(this.identifiers.stream().map(identifier -> {
            final FogDefinitions.FogDefinition definition = definitions.get(identifier);
            return new FogState.Layer(identifier, definition == null ? Map.of() : definition.distances());
        }).toList(), biomes, defaults(resources.getBiomes(), defaults));
    }

    /**
     * Native 1.26.60.5 seeds the last fog layer from compiled distances (0x14f123620..0x14f1236b0) and lets the
     * default biome entry override its colors. A world that ships only biome overrides therefore still has a defined
     * air, weather and water default, so biome samples without that medium blend toward it instead of black.
     */
    private static Map<String, FogState.Distance> defaults(final BiomeDefinitions biomes,
                                                           final FogDefinitions.@Nullable FogDefinition resolved) {
        final Map<String, FogState.Distance> distances = new LinkedHashMap<>(NATIVE_DEFAULT_DISTANCES);
        if (resolved != null) {
            distances.putAll(resolved.distances());
        } else {
            if (biomes.defaultAirColor() != null) {
                final FogState.Distance air = distances.get("air");
                distances.put("air", new FogState.Distance(air.start(), air.end(), biomes.defaultAirColor(), true));
            }
            if (biomes.defaultWaterColor() != null || biomes.defaultWaterDistance() != null) {
                final FogState.Distance water = distances.get("water");
                distances.put("water", new FogState.Distance(water.start(),
                        biomes.defaultWaterDistance() != null ? biomes.defaultWaterDistance() : water.end(),
                        biomes.defaultWaterColor() != null ? biomes.defaultWaterColor() : water.color(), false));
            }
        }
        return Map.copyOf(distances);
    }

    public void markJoined() {
        this.joined = true;
    }

    public void sendSnapshot() {
        if (!this.joined || this.user().getProtocolInfo().getServerState() != State.PLAY || !this.user().get(ChannelStorage.class).hasChannel(FogState.CHANNEL)) {
            return;
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, FogState.CHANNEL);
        packet.write(FogState.TYPE, this.snapshot(this.user().get(ResourcePackStorage.class)));
        packet.send(BedrockProtocol.class);
    }

}
