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
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.*;
import java.util.logging.Level;

public class TextureDefinitions {

    private final Map<String, List<ItemTextureDefinition>> itemTextures = new HashMap<>();
    private final Map<String, String> terrainTextures = new HashMap<>();
    private final Map<String, List<String>> terrainTextureVariants = new HashMap<>();
    private final Set<String> serverTerrainTextures = new HashSet<>();

    public TextureDefinitions(final ResourcePackStorage resourcePackStorage) {
        for (ResourcePack pack : resourcePackStorage.getPackStackBottomToTop()) {
            if (pack.content().contains("textures/terrain_texture.json")) {
                try {
                    final JsonObject terrainTexture = pack.content().getJson("textures/terrain_texture.json");
                    final JsonObject textureData = terrainTexture.getAsJsonObject("texture_data");
                    if (textureData != null) {
                        for (Map.Entry<String, JsonElement> entry : textureData.entrySet()) {
                            if (!entry.getValue().isJsonObject()) {
                                continue;
                            }
                            final String path = firstTexturePath(entry.getValue().getAsJsonObject().get("textures"));
                            if (path != null) {
                                this.terrainTextures.put(entry.getKey(), path);
                                final JsonElement textures = entry.getValue().getAsJsonObject().get("textures");
                                if (textures.isJsonArray()) {
                                    final List<String> variants = new ArrayList<>();
                                    for (final JsonElement texture : textures.getAsJsonArray()) {
                                        variants.add(firstTexturePath(texture));
                                    }
                                    this.terrainTextureVariants.put(entry.getKey(), Collections.unmodifiableList(variants));
                                } else {
                                    this.terrainTextureVariants.remove(entry.getKey());
                                }
                                if (resourcePackStorage.isServerPack(pack)) {
                                    this.serverTerrainTextures.add(entry.getKey());
                                }
                            }
                        }
                    }
                } catch (final Throwable e) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse terrain_texture.json in pack " + pack.key(), e);
                }
            }
            if (pack.content().contains("textures/item_texture.json")) {
                try {
                    final JsonObject itemTexture = pack.content().getJson("textures/item_texture.json");
                    final String textureName = itemTexture.has("texture_name") ? itemTexture.get("texture_name").getAsString() : "atlas.items";
                    if (textureName.equals("atlas.items")) {
                        final JsonObject textureData = itemTexture.getAsJsonObject("texture_data");
                        for (Map.Entry<String, JsonElement> entry : textureData.entrySet()) {
                            final String name = entry.getKey();
                            final JsonElement textures = entry.getValue().getAsJsonObject().get("textures");
                            final List<ItemTextureDefinition> itemTextureDefinitions = new ArrayList<>();
                            if (textures.isJsonPrimitive() && textures.getAsJsonPrimitive().isString()) {
                                itemTextureDefinitions.add(new ItemTextureDefinition(name, textures.getAsString()));
                            } else if (textures.isJsonArray()) {
                                for (JsonElement texture : textures.getAsJsonArray()) {
                                    final String path = firstTexturePath(texture);
                                    if (path != null) {
                                        itemTextureDefinitions.add(new ItemTextureDefinition(name, path));
                                    }
                                }
                            }
                            if (textures.isJsonObject()) {
                                final String path = firstTexturePath(textures);
                                if (path != null) {
                                    itemTextureDefinitions.add(new ItemTextureDefinition(name, path));
                                }
                            }
                            this.itemTextures.put(name, itemTextureDefinitions);
                        }
                    }
                } catch (final Throwable e) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse item_texture.json in pack " + pack.key(), e);
                }
            }
        }
    }

    public Map<String, List<ItemTextureDefinition>> itemTextures() {
        return Collections.unmodifiableMap(this.itemTextures);
    }

    public Map<String, String> terrainTextures() {
        return Collections.unmodifiableMap(this.terrainTextures);
    }

    /** Bedrock auxiliary values select atlas entries, while a scalar override applies to every variant. */
    public String terrainTexture(final String name, final int index) {
        if (index < 0) {
            return null;
        }
        final List<String> variants = this.terrainTextureVariants.get(name);
        return variants == null ? this.terrainTextures.get(name) : index < variants.size() ? variants.get(index) : null;
    }

    public Set<String> serverTerrainTextures() {
        return Collections.unmodifiableSet(this.serverTerrainTextures);
    }

    private static String firstTexturePath(final JsonElement textures) {
        if (textures == null || textures.isJsonNull()) {
            return null;
        }
        if (textures.isJsonPrimitive()) {
            return textures.getAsString();
        }
        if (textures.isJsonArray() && !textures.getAsJsonArray().isEmpty()) {
            return firstTexturePath(textures.getAsJsonArray().get(0));
        }
        if (textures.isJsonObject()) {
            final JsonObject texture = textures.getAsJsonObject();
            final JsonElement variations = texture.get("variations");
            if (variations != null && variations.isJsonArray()) {
                return firstTexturePath(variations);
            }
            if (texture.has("path")) {
                return texture.get("path").getAsString();
            }
        }
        return null;
    }

    public record ItemTextureDefinition(String name, String texturePath) {
    }

}
