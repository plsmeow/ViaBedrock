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
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.data.ItemModel;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.definition.AttachableDefinitions;
import net.raphimc.viabedrock.api.resourcepack.definition.VanillaItemIcons;
import net.raphimc.viabedrock.api.util.StringUtil;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;

import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class CustomAttachableResourceRewriter extends ItemModelResourceRewriter {

    private static final String SUB_FOLDER = "attachables";
    private static final String BOW = "minecraft:bow";

    public static ItemModel getItemModel(final String attachableIdentifier) {
        return new ItemModel(Key.of("viabedrock", SUB_FOLDER + '/' + StringUtil.makeIdentifierValueSafe(attachableIdentifier)));
    }

    /** Resolved pack models override both mapped vanilla items and custom items after their gameplay data is translated. */
    public static void applyItemModel(final ResourcePackStorage packs, final String identifier, final Item item) {
        if (!packs.isLoadedOnJavaClient() || !packs.getAttachables().attachables().containsKey(identifier)
                || !Boolean.TRUE.equals(packs.getConverterData().get("ca_" + identifier + "_default"))) {
            return;
        }
        item.dataContainer().set(StructuredDataKey.ITEM_MODEL, getItemModel(identifier));
        item.dataContainer().set(StructuredDataKey.CUSTOM_MODEL_DATA1_21_4, getCustomModelData("default"));
    }

    public CustomAttachableResourceRewriter() {
        super(SUB_FOLDER);
    }

    @Override
    public void submitTasks(final ResourcePackStorage resourcePackStorage, final Consumer<Supplier<Content>> submitter) {
        final Map<BedrockGeometryModel, CompiledGeometry> geometries = new ConcurrentHashMap<>();
        for (AttachableDefinitions.AttachableDefinition attachableDefinition : resourcePackStorage.getAttachables().attachables().values()) {
            submitter.accept(() -> this.handleAttachableDefinition(resourcePackStorage, attachableDefinition, geometries));
        }
    }

    private static JsonObject inventoryIcon(final ResourcePackStorage packs, final String identifier) {
        final var definition = packs.getItems().get(identifier);
        if (definition != null && definition.iconComponent() != null) {
            return atlasIcon(packs, definition.iconComponent());
        }
        final String vanillaIcon = VanillaItemIcons.icon(identifier);
        final JsonObject icon = atlasIcon(packs, vanillaIcon != null ? vanillaIcon : Key.stripMinecraftNamespace(identifier));
        return icon == null && BOW.equals(identifier) ? atlasIcon(packs, "bow_standby") : icon;
    }

    private static JsonObject atlasIcon(final ResourcePackStorage packs, final String icon) {
        final var textures = packs.getTextures().itemTextures().get(icon);
        if (textures == null || textures.isEmpty()) {
            return null;
        }
        final String path = textures.getFirst().texturePath();
        if (packs.getPackStackTopToBottom().stream().noneMatch(pack -> pack.content().getShortnameImage(path) != null)) {
            return null;
        }
        final JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:model");
        model.addProperty("model", "viabedrock:item_textures/" + StringUtil.makeIdentifierValueSafe(icon) + "/0");
        return model;
    }

    private Content handleAttachableDefinition(final ResourcePackStorage resourcePackStorage, final AttachableDefinitions.AttachableDefinition attachableDefinition,
                                              final Map<BedrockGeometryModel, CompiledGeometry> geometries) {
        final ItemModelContent javaContent = new ItemModelContent(attachableDefinition.identifier());
        final boolean bow = BOW.equals(attachableDefinition.identifier());
        boolean spriteFallback = false;
        // Only textures paired with a geometry become Java models. Render-controller-only textures, such as OPBlocks'
        // thousands of animation frames, would fill the shared items atlas and make Java drop every server pack.
        final Set<String> modelTextures = new LinkedHashSet<>();
        for (final String modelKey : attachableDefinition.attachableData().getGeometries().keySet()) {
            final String texture = attachableDefinition.attachableData().getTextures().get(modelKey);
            if (texture != null) {
                modelTextures.add(texture);
            }
        }
        final Set<String> textures = this.copyTextures(resourcePackStorage, modelTextures, javaContent);
        for (Map.Entry<String, String> modelEntry : attachableDefinition.attachableData().getGeometries().entrySet()) {
            final BedrockGeometryModel bedrockGeometry = resourcePackStorage.getModels().entityModels().get(modelEntry.getValue());
            final String bedrockTexturePath = attachableDefinition.attachableData().getTextures().get(modelEntry.getKey());
            final String modelKey = modelEntry.getKey();
            final boolean hasTexture = textures.contains(bedrockTexturePath);
            this.recordMissingAssets(resourcePackStorage, attachableDefinition.identifier(), modelKey, modelEntry.getValue(), bedrockTexturePath, bedrockGeometry != null, hasTexture);
            if (bedrockGeometry == null || !hasTexture) {
                continue;
            }
            final String javaTexturePath = this.getJavaTexturePath(bedrockTexturePath);
            final CompiledGeometry geometry = geometries.computeIfAbsent(bedrockGeometry, CompiledGeometry::compile);
            final JsonObject itemModel;
            if (bow && !geometry.hasElements() && resourcePackStorage.getModels().hasEntityTextureMeshes(modelEntry.getValue())) {
                spriteFallback |= modelKey.equals("default");
                // The client add-on handles the native texture mesh. The Java fallback
                // uses a generated sprite with the standard bow transforms.
                itemModel = new JsonObject();
                itemModel.addProperty("parent", "minecraft:item/bow");
                final JsonObject sprite = new JsonObject();
                sprite.addProperty("layer0", "viabedrock:" + javaTexturePath);
                itemModel.add("textures", sprite);
            } else {
                if (!Float.isFinite(geometry.scale())) {
                    // Cubes near the float limit overflow the fitted bounds. Java cannot load an infinite display scale.
                    continue;
                }
                javaContent.putGeometry(geometry);
                itemModel = geometry.withTexture("viabedrock:" + javaTexturePath);
                final JsonArray scaling = new JsonArray();
                scaling.add(geometry.scale());
                scaling.add(geometry.scale());
                scaling.add(geometry.scale());
                final JsonObject value = new JsonObject();
                value.add("scale", scaling);
                final JsonObject display = new JsonObject();
                for (final String context : List.of("firstperson_righthand", "firstperson_lefthand",
                        "thirdperson_righthand", "thirdperson_lefthand", "head", "gui", "ground", "fixed")) {
                    display.add(context, value);
                }
                itemModel.add("display", display);
            }

            javaContent.putModel(modelKey, itemModel);
            resourcePackStorage.getConverterData().put("ca_" + attachableDefinition.identifier() + '_' + modelKey, true);
        }
        final JsonObject icon = inventoryIcon(resourcePackStorage, attachableDefinition.identifier());
        javaContent.generateItemDefinition(icon, spriteFallback ? bowModel(javaContent) : null);
        return javaContent;
    }

    private static JsonObject bowModel(final ItemModelContent content) {
        final JsonObject standby = content.modelReference("default");
        final JsonObject pulling = content.modelReference("bow_pulling_0");
        // Match the vanilla Java bow's draw thresholds when using its item transforms.
        final JsonArray entries = new JsonArray();
        addBowStage(entries, content.modelReference("bow_pulling_1"), 13);
        addBowStage(entries, content.modelReference("bow_pulling_2"), 18);
        final JsonObject range = new JsonObject();
        range.addProperty("type", "minecraft:range_dispatch");
        range.addProperty("property", "minecraft:use_duration");
        range.add("entries", entries);
        range.add("fallback", pulling == null ? standby : pulling);

        final JsonObject condition = new JsonObject();
        condition.addProperty("type", "minecraft:condition");
        condition.addProperty("property", "minecraft:using_item");
        condition.add("on_true", entries.isEmpty() ? range.get("fallback") : range);
        condition.add("on_false", standby);
        return condition;
    }

    private static void addBowStage(final JsonArray entries, final JsonObject model, final int ticks) {
        if (model != null) {
            final JsonObject entry = new JsonObject();
            entry.addProperty("threshold", ticks);
            entry.add("model", model);
            entries.add(entry);
        }
    }

}
