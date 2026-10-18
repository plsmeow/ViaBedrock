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
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.definition.EntityDefinitions;
import net.raphimc.viabedrock.api.util.StringUtil;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class CustomEntityResourceRewriter extends ItemModelResourceRewriter {

    private static final String SUB_FOLDER = "entities";

    public static ItemModel getItemModel(final String entityIdentifier) {
        return new ItemModel(Key.of("viabedrock", SUB_FOLDER + '/' + StringUtil.makeIdentifierValueSafe(entityIdentifier)));
    }

    public CustomEntityResourceRewriter() {
        super(SUB_FOLDER);
    }

    @Override
    public void submitTasks(final ResourcePackStorage resourcePackStorage, final Consumer<Supplier<Content>> submitter) {
        final Map<BedrockGeometryModel, CompiledGeometry> geometries = new ConcurrentHashMap<>();
        for (EntityDefinitions.EntityDefinition entityDefinition : resourcePackStorage.getEntities().entities().values()) {
            submitter.accept(() -> this.handleEntityDefinition(resourcePackStorage, entityDefinition, geometries));
        }
    }

    private Content handleEntityDefinition(final ResourcePackStorage resourcePackStorage, final EntityDefinitions.EntityDefinition entityDefinition,
                                          final Map<BedrockGeometryModel, CompiledGeometry> geometries) {
        final ItemModelContent javaContent = new ItemModelContent(entityDefinition.identifier());
        final Set<String> textures = this.copyTextures(resourcePackStorage, entityDefinition.entityData().getTextures().values(), javaContent);
        for (final var binding : EntityModelBindings.collect(entityDefinition.entityData(), resourcePackStorage.getRenderControllers()::get)) {
            final String geometryName = entityDefinition.entityData().getGeometries().get(binding.geometry());
            final String textureName = entityDefinition.entityData().getTextures().get(binding.texture());
            final BedrockGeometryModel bedrockGeometry = resourcePackStorage.getModels().entityModels().get(geometryName);
            final String modelKey = binding.geometry() + "_" + binding.texture();
            final boolean hasTexture = textures.contains(textureName);
            this.recordMissingAssets(resourcePackStorage, entityDefinition.identifier(), modelKey, geometryName, textureName, bedrockGeometry != null, hasTexture);
            if (bedrockGeometry == null || !hasTexture) {
                continue;
            }
            final CompiledGeometry geometry = geometries.computeIfAbsent(bedrockGeometry, CompiledGeometry::compile);
            if (!Float.isFinite(geometry.scale())) {
                // Cubes near the float limit overflow the fitted bounds. Without a scale the actor spawns no part for this model.
                continue;
            }
            javaContent.putGeometry(geometry);
            javaContent.putModel(modelKey, geometry.withTexture("viabedrock:" + this.getJavaTexturePath(textureName)));
            resourcePackStorage.getConverterData().put("ce_" + entityDefinition.identifier() + '_' + modelKey + "_scale", geometry.scale());
        }
        javaContent.generateItemDefinition();
        return javaContent;
    }

}
