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

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.model.ItemCooldown;
import net.raphimc.viabedrock.protocol.model.ItemUseModifiers;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

// https://wiki.bedrock.dev/items/item-components.html
public class ItemDefinitions {

    private final Map<String, ItemDefinition> items = new HashMap<>();

    public ItemDefinitions(final ResourcePackStorage resourcePackStorage) {
        for (ResourcePack pack : resourcePackStorage.getPackStackBottomToTop()) {
            for (String itemPath : pack.content().getFilesDeep("items/", ".json")) {
                try {
                    final JsonObject item =
                            pack.content().getJson(itemPath).getAsJsonObject("minecraft:item");
                    final String identifier =
                            Key.namespaced(
                                    item.getAsJsonObject("description")
                                            .get("identifier")
                                            .getAsString());
                    final ItemDefinition itemDefinition = new ItemDefinition(identifier);
                    if (item.has("components")) {
                        final JsonObject components = item.getAsJsonObject("components");
                        if (components.has("minecraft:use_modifiers")) {
                            final JsonObject modifiers = components.getAsJsonObject("minecraft:use_modifiers");
                            itemDefinition.useModifiers = new ItemUseModifiers(
                                    modifiers.has("movement_modifier") ? modifiers.get("movement_modifier").getAsFloat() : 1F,
                                    !modifiers.has("emit_vibrations") || modifiers.get("emit_vibrations").getAsBoolean());
                        }
                        if (components.has("minecraft:cooldown")) {
                            final JsonObject cooldown = components.getAsJsonObject("minecraft:cooldown");
                            itemDefinition.cooldown = new ItemCooldown(cooldown.get("category").getAsString(),
                                    cooldown.get("duration").getAsFloat());
                        }
                        if (components.has("minecraft:icon")) {
                            itemDefinition.iconComponent =
                                    icon(components.get("minecraft:icon"));
                        }
                        if (components.has("minecraft:display_name")) {
                            itemDefinition.displayNameComponent =
                                    stringValue(components.get("minecraft:display_name"));
                        }
                    }
                    this.items.put(identifier, itemDefinition);
                } catch (final Throwable e) {
                    ViaBedrock.getPlatform()
                            .getLogger()
                            .log(
                                    Level.WARNING,
                                    "Failed to parse item definition "
                                            + itemPath
                                            + " in pack "
                                            + pack.key(),
                                    e);
                }
            }
        }
    }

    static String icon(final JsonElement component) {
        if (component.isJsonPrimitive()) {
            return component.getAsString();
        }
        if (component.isJsonObject()) {
            final JsonObject icon = component.getAsJsonObject();
            if (icon.has("textures") && icon.get("textures").isJsonObject()) {
                final JsonElement texture = icon.getAsJsonObject("textures").get("default");
                return texture != null && texture.isJsonPrimitive() ? texture.getAsString() : null;
            }
            if (icon.has("texture") && icon.get("texture").isJsonPrimitive()) {
                return icon.get("texture").getAsString();
            }
        }
        return null;
    }

    static String stringValue(final JsonElement component) {
        if (component.isJsonPrimitive()) {
            return component.getAsString();
        }
        if (component.isJsonObject()) {
            final JsonElement value = component.getAsJsonObject().get("value");
            return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
        }
        return null;
    }

    public void addFromNetworkTag(final String identifier, final CompoundTag tag) {
        final ItemDefinition itemDefinition = new ItemDefinition(identifier);
        if (tag.get("components") instanceof CompoundTag components) {
            itemDefinition.cooldown = ItemCooldown.fromNetworkComponents(components);
            itemDefinition.useModifiers = ItemUseModifiers.fromNetworkComponents(components);
            if (components.get("item_properties") instanceof CompoundTag itemProperties) {
                if (itemProperties.get("minecraft:icon") instanceof CompoundTag icon) {
                    if (icon.get("textures") instanceof CompoundTag texture) {
                        if (texture.get("default") instanceof StringTag defaultTexture) {
                            itemDefinition.iconComponent = defaultTexture.getValue();
                        }
                    }
                }
            }
        }
        this.items.put(identifier, itemDefinition);
    }

    public ItemDefinition get(final String identifier) {
        return this.items.get(identifier);
    }

    public void remove(final String identifier) {
        this.items.remove(identifier);
    }

    public static class ItemDefinition {

        private final String identifier;
        private String iconComponent;
        private String displayNameComponent;
        private ItemCooldown cooldown;
        private ItemUseModifiers useModifiers;

        public ItemDefinition(final String identifier) {
            this.identifier = identifier;
        }

        public String identifier() {
            return this.identifier;
        }

        public String iconComponent() {
            return this.iconComponent;
        }

        public String displayNameComponent() {
            // ComponentItem's native description getter ignores an empty override.
            return this.displayNameComponent == null || this.displayNameComponent.isEmpty() ? null : this.displayNameComponent;
        }

        public ItemUseModifiers useModifiers() {
            return this.useModifiers;
        }

        public ItemCooldown cooldown() {
            return this.cooldown;
        }

    }

}
