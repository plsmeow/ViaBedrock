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

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.cube.converter.data.bedrock.BedrockEntityData;
import org.cube.converter.parser.bedrock.data.impl.BedrockEntityParser;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

// https://wiki.bedrock.dev/entities/entity-intro-rp.html
public class EntityDefinitions {

    private final Map<String, EntityDefinition> entities = new HashMap<>();
    private final Map<String, JsonObject> descriptions = new HashMap<>();

    public EntityDefinitions(final ResourcePackStorage resourcePackStorage) {
        for (ResourcePack pack : resourcePackStorage.getPackStackBottomToTop()) {
            for (String entityPath : pack.content().getFilesDeep("entity/", ".json")) {
                try {
                    final JsonObject document = JsonParser.parseString(pack.content().getString(entityPath)).getAsJsonObject();
                    final JsonObject entity = document.getAsJsonObject("minecraft:client_entity");
                    if (entity == null) {
                        continue;
                    }
                    final JsonObject description = entity.getAsJsonObject("description");
                    final String identifier = Key.namespaced(description.get("identifier").getAsString());
                    final JsonObject merged = mergeDescriptions(this.descriptions.get(identifier), description);
                    entity.add("description", merged);
                    final BedrockEntityData entityData = BedrockEntityParser.parse(document.toString());
                    this.entities.put(identifier, new EntityDefinition(identifier, entityData));
                    this.descriptions.put(identifier, merged);
                } catch (final Throwable e) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse entity definition " + entityPath + " in pack " + pack.key(), e);
                }
            }
        }
    }

    public EntityDefinition get(final String identifier) {
        return this.entities.get(identifier);
    }

    /** Returns an independent snapshot of the effective description, including fields absent from the converter data model. */
    public JsonObject getDescription(final String identifier) {
        final JsonObject description = this.descriptions.get(identifier);
        return description == null ? null : description.deepCopy();
    }

    /** Combines descriptions without modifying either input; a null lower value starts a new stack. */
    public static JsonObject mergeDescriptions(final JsonObject lower, final JsonObject higher) {
        final JsonObject merged = lower == null ? new JsonObject() : lower.deepCopy();
        for (final var entry : higher.entrySet()) {
            final var inherited = merged.get(entry.getKey());
            final var replacement = entry.getValue();
            // Aliases and script fields inherit by key. Authored lists and scalar values replace the lower value.
            merged.add(entry.getKey(), inherited != null && inherited.isJsonObject() && replacement.isJsonObject()
                    ? mergeDescriptions(inherited.getAsJsonObject(), replacement.getAsJsonObject()) : replacement.deepCopy());
        }
        return merged;
    }

    public Map<String, EntityDefinition> entities() {
        return Collections.unmodifiableMap(this.entities);
    }

    public record EntityDefinition(String identifier, BedrockEntityData entityData) {
    }

}
