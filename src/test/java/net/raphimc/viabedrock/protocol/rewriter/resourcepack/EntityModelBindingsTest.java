/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import org.cube.converter.data.bedrock.BedrockEntityData;
import org.cube.converter.data.bedrock.controller.BedrockRenderController;
import org.cube.converter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EntityModelBindingsTest {

    @Test
    void matchingPropertySelectorsRetainOnlyTheirPairedModelsAndTextures() {
        final var controller = controller("query.property('example:index')", "q.property('example:index')");
        final var bindings = EntityModelBindings.collect(entity(), _ -> controller);
        assertEquals(Set.of(new EntityModelBindings.Binding("small", "red"),
                new EntityModelBindings.Binding("large", "blue")), bindings);
    }

    @Test
    void independentQueriesPreserveCrossedModelAndTextureSelections() {
        final var controller = controller("query.variant", "query.mark_variant");
        final var bindings = EntityModelBindings.collect(entity(), _ -> controller);
        assertEquals(4, bindings.size());
        assertTrue(bindings.contains(new EntityModelBindings.Binding("small", "blue")));
        assertTrue(bindings.contains(new EntityModelBindings.Binding("large", "red")));
    }

    @Test
    void equalRandomExpressionsStillPermitIndependentSelections() {
        final var controller = controller("math.random(0,1)", "math.random(0,1)");
        assertEquals(4, EntityModelBindings.collect(entity(), _ -> controller).size());
    }

    @Test
    void anUnresolvedControllerPreservesTheConservativeAliasCombinations() {
        final var bindings = EntityModelBindings.collect(entity(), _ -> null);
        assertEquals(9, bindings.size());
        assertTrue(bindings.contains(new EntityModelBindings.Binding("unused", "unused")));
    }

    private static BedrockEntityData entity() {
        return new BedrockEntityData("example:actor", null,
                List.of(new BedrockEntityData.RenderController("controller.render.example", "")), Map.of(), Map.of(),
                Map.of("red", "textures/red", "blue", "textures/blue", "unused", "textures/unused"),
                Map.of("small", "geometry.small", "large", "geometry.large", "unused", "geometry.unused"));
    }

    private static BedrockRenderController controller(final String geometryIndex, final String textureIndex) {
        return BedrockControllerParser.parse("""
                {"render_controllers":{"controller.render.example":{
                  "geometry":"Array.geometries[%s]","textures":["Array.textures[%s]"],
                  "arrays":{"geometries":{"Array.geometries":["Geometry.small","Geometry.large"]},
                            "textures":{"Array.textures":["Texture.red","Texture.blue"]}}
                }}}
                """.formatted(geometryIndex, textureIndex)).getFirst();
    }

}
