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
import net.raphimc.viabedrock.api.model.FogState;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public class FogDefinitions {

    private final Map<String, FogDefinition> fogs = new HashMap<>();

    public FogDefinitions(final ResourcePackStorage resourcePackStorage) {
        for (ResourcePack pack : resourcePackStorage.getPackStackBottomToTop()) {
            for (String fogPath : pack.content().getFilesDeep("fogs/", ".json")) {
                try {
                    final JsonObject fog = pack.content().getJson(fogPath).getAsJsonObject("minecraft:fog_settings");
                    final FogDefinition definition = parse(fog);
                    this.fogs.put(definition.identifier(), definition);
                } catch (final Throwable e) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse fog definition " + fogPath + " in pack " + pack.key(), e);
                }
            }
        }
    }

    public FogDefinition get(final String identifier) {
        return this.fogs.get(identifier);
    }

    public FogDefinition resolve(final List<String> identifiers) {
        final Map<String, Integer> colors = new HashMap<>();
        final Map<String, FogState.Distance> distances = new HashMap<>();
        String identifier = null;
        for (String name : identifiers) {
            final FogDefinition fog = this.get(name);
            if (fog != null) {
                identifier = fog.identifier();
                colors.putAll(fog.colors());
                distances.putAll(fog.distances());
            }
        }
        return identifier != null ? new FogDefinition(identifier, colors, distances) : null;
    }

    static FogDefinition parse(final JsonObject fog) {
        final String identifier = Key.namespaced(fog.getAsJsonObject("description").get("identifier").getAsString());
        final Map<String, Integer> colors = new HashMap<>();
        final Map<String, FogState.Distance> distances = new HashMap<>();
        final JsonObject distance = fog.getAsJsonObject("distance");
        if (distance != null) {
            for (final Map.Entry<String, JsonElement> entry : distance.entrySet()) {
                final JsonObject value = entry.getValue().getAsJsonObject();
                if (value.has("fog_color")) {
                    final int color = Integer.parseInt(value.get("fog_color").getAsString().substring(1), 16);
                    colors.put(entry.getKey(), color);
                    final FogState.Distance setting = distance(value, transition(value.getAsJsonObject("transition_fog")));
                    if (setting != null) {
                        distances.put(entry.getKey(), setting);
                    }
                }
            }
        }
        return new FogDefinition(identifier, colors, distances);
    }

    private static FogState.Distance distance(final JsonObject value, final FogState.Transition transition) {
        if (!value.has("fog_color") || !value.has("fog_start") || !value.has("fog_end") || !value.has("render_distance_type")) {
            return null;
        }
        final String type = value.get("render_distance_type").getAsString();
        if (!type.equals("fixed") && !type.equals("render")) {
            throw new IllegalArgumentException("Unknown fog distance type: " + type);
        }
        final int color = Integer.parseInt(value.get("fog_color").getAsString().substring(1), 16);
        return new FogState.Distance(value.get("fog_start").getAsFloat(), value.get("fog_end").getAsFloat(), color,
                type.equals("render"), transition);
    }

    /**
     * Reads a {@code transition_fog} entry. An entry without a complete initial setting or timing is ignored, like a
     * color-only distance setting.
     */
    private static FogState.Transition transition(final JsonObject transition) {
        if (transition == null || !transition.has("init_fog") || !transition.has("min_percent") || !transition.has("mid_seconds")
                || !transition.has("mid_percent") || !transition.has("max_seconds")) {
            return null;
        }
        final FogState.Distance initial = distance(transition.getAsJsonObject("init_fog"), null);
        if (initial == null) {
            return null;
        }
        return new FogState.Transition(initial, transition.get("min_percent").getAsFloat(), transition.get("mid_seconds").getAsFloat(),
                transition.get("mid_percent").getAsFloat(), transition.get("max_seconds").getAsFloat());
    }

    public record FogDefinition(String identifier, Map<String, Integer> colors, Map<String, FogState.Distance> distances) {
        public FogDefinition {
            colors = Map.copyOf(colors);
            distances = Map.copyOf(distances);
        }
    }

}
