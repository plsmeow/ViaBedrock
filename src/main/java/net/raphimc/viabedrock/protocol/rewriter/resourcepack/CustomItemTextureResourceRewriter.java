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

import com.viaversion.viaversion.api.minecraft.item.data.ItemModel;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.definition.TextureDefinitions;
import net.raphimc.viabedrock.api.util.StringUtil;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class CustomItemTextureResourceRewriter extends ItemModelResourceRewriter {

    private static final String SUB_FOLDER = "item_textures";

    public static ItemModel getItemModel(final ResourcePackStorage storage, final String itemTextureName) {
        final String failure = unresolvedModelAssets(storage, SUB_FOLDER, itemTextureName, "0");
        if (failure != null) {
            ViaBedrock.getPlatform().getLogger().warning("Selected unresolved custom item icon " + itemTextureName + "/0: " + failure);
        }
        return new ItemModel(Key.of("viabedrock", SUB_FOLDER + '/' + StringUtil.makeIdentifierValueSafe(itemTextureName)));
    }

    public CustomItemTextureResourceRewriter() {
        super(SUB_FOLDER);
    }

    @Override
    public void submitTasks(final ResourcePackStorage resourcePackStorage, final Consumer<Supplier<Content>> submitter) {
        for (Map.Entry<String, List<TextureDefinitions.ItemTextureDefinition>> entry : resourcePackStorage.getTextures().itemTextures().entrySet()) {
            submitter.accept(() -> this.handleItemTextureDefinitions(resourcePackStorage, entry.getKey(), entry.getValue()));
        }
    }

    private Content handleItemTextureDefinitions(final ResourcePackStorage resourcePackStorage, final String name, final List<TextureDefinitions.ItemTextureDefinition> itemTextureDefinitions) {
        final ItemModelContent javaContent = new ItemModelContent(name);
        final var textures = this.copyTextures(resourcePackStorage,
                itemTextureDefinitions.stream().map(TextureDefinitions.ItemTextureDefinition::texturePath).toList(), javaContent);
        for (int i = 0; i < itemTextureDefinitions.size(); i++) {
            final TextureDefinitions.ItemTextureDefinition itemTextureDefinition = itemTextureDefinitions.get(i);
            final boolean hasTexture = textures.contains(itemTextureDefinition.texturePath());
            this.recordMissingAssets(resourcePackStorage, name, String.valueOf(i), "", itemTextureDefinition.texturePath(), true, hasTexture);
            if (!hasTexture) {
                continue;
            }
            final JsonObject itemModel = new JsonObject();
            itemModel.addProperty("parent", "minecraft:item/generated");
            final JsonObject layer0 = new JsonObject();
            layer0.addProperty("layer0", "viabedrock:" + this.getJavaTexturePath(itemTextureDefinition.texturePath()));
            itemModel.add("textures", layer0);
            javaContent.putModel(String.valueOf(i), itemModel);
        }
        javaContent.generateItemDefinition();
        return javaContent;
    }

}
