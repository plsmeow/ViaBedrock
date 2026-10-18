/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.resourcepack.definition;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.BaseGameVersion;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public class BiomeDefinitions {

    private static final BaseGameVersion CLIENT_BIOMES_VERSION = new BaseGameVersion(1, 21, 40);

    private final Map<String, BiomeDefinition> biomes = new HashMap<>();
    private final Map<String, List<String>> fogBindings;
    private final List<String> defaultFog;

    public BiomeDefinitions(final ResourcePackStorage resourcePackStorage) {
        final Map<String, List<String>> legacyFog = new HashMap<>();
        for (ResourcePack pack : resourcePackStorage.getPackStackBottomToTop()) {
            if (pack.content().contains("biomes_client.json") && (resourcePackStorage.isServerPack(pack)
                    || resourcePackStorage.getBaseGameVersion().compareTo(CLIENT_BIOMES_VERSION) < 0)) {
                this.loadLegacyFog(pack, legacyFog);
            }
            for (String biomePath : pack.content().getFilesDeep("biomes/", ".json")) {
                try {
                    final JsonObject biome = pack.content().getJson(biomePath).getAsJsonObject("minecraft:client_biome");
                    final String name = Key.namespaced(biome.getAsJsonObject("description").get("identifier").getAsString());
                    final BiomeDefinition biomeDefinition = new BiomeDefinition(name);
                    if (biome.has("components")) {
                        final JsonObject components = biome.getAsJsonObject("components");
                        if (components.has("minecraft:sky_color")) {
                            biomeDefinition.skyColor = Integer.parseInt(components.getAsJsonObject("minecraft:sky_color").get("sky_color").getAsString().substring(1, 7), 16);
                        }
                        if (components.has("minecraft:water_appearance")) {
                            biomeDefinition.waterSurfaceColor = Integer.parseInt(components.getAsJsonObject("minecraft:water_appearance").get("surface_color").getAsString().substring(1, 7), 16);
                        }
                        if (components.has("minecraft:fog_appearance")) {
                            biomeDefinition.fog = Key.namespaced(components.getAsJsonObject("minecraft:fog_appearance").get("fog_identifier").getAsString());
                        }
                    }
                    this.biomes.put(name, biomeDefinition);
                } catch (final Throwable e) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse biome definition " + biomePath + " in pack " + pack.key(), e);
                }
            }
        }
        this.defaultFog = legacyFog.getOrDefault("default", List.of());
        legacyFog.remove("default");
        final Map<String, List<String>> bindings = new HashMap<>();
        for (BiomeDefinition biome : this.biomes.values()) {
            if (biome.fog() != null) {
                bindings.put(biome.name(), List.of(biome.fog()));
            }
        }
        // Native legacy fog bindings override modern biome fog, independent of pack order.
        bindings.putAll(legacyFog);
        this.fogBindings = Map.copyOf(bindings);
    }

    private void loadLegacyFog(final ResourcePack pack, final Map<String, List<String>> bindings) {
        try {
            final JsonObject biomes = pack.content().getJson("biomes_client.json").getAsJsonObject("biomes");
            final JsonObject defaults = biomes.getAsJsonObject("default");
            if (defaults != null && defaults.has("remove_all_prior_fog") && defaults.get("remove_all_prior_fog").getAsBoolean()) {
                bindings.clear();
            }
            for (Map.Entry<String, JsonElement> entry : biomes.entrySet()) {
                final JsonObject biome = entry.getValue().getAsJsonObject();
                if (!biome.has("fog_identifier")) {
                    continue;
                }
                final String name = entry.getKey().equals("default") ? "default" : Key.namespaced(entry.getKey());
                final List<String> fog = new ArrayList<>();
                if (biome.has("inherit_from_prior_fog") && biome.get("inherit_from_prior_fog").getAsBoolean()) {
                    fog.addAll(bindings.getOrDefault(name, List.of()));
                }
                fog.add(Key.namespaced(biome.get("fog_identifier").getAsString()));
                bindings.put(name, List.copyOf(fog));
            }
        } catch (final Throwable e) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse legacy biome fog in pack " + pack.key(), e);
        }
    }

    public Map<String, List<String>> fogBindings() {
        return this.fogBindings;
    }

    public List<String> defaultFog() {
        return this.defaultFog;
    }

    public BiomeDefinition get(final String name) {
        return this.biomes.get(Key.namespaced(name));
    }

    public Map<String, BiomeDefinition> biomes() {
        return Collections.unmodifiableMap(this.biomes);
    }

    public static class BiomeDefinition {

        private final String name;
        private Integer skyColor;
        private Integer waterSurfaceColor;
        private String fog;

        public BiomeDefinition(final String name) {
            this.name = name;
        }

        public String name() {
            return this.name;
        }

        public Integer skyColor() {
            return this.skyColor;
        }

        public Integer waterSurfaceColor() {
            return this.waterSurfaceColor;
        }

        public String fog() {
            return this.fog;
        }

    }

}
