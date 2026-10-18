/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class HudToastUiTest {

    @Test
    void requestToastSlidesTheBundledPopupInAndOutWithRawText() {
        Assumptions.assumeTrue(HudToastUi.class.getResource("/assets/viabedrock/builtin_ui.zip") != null);
        final var program = new ResourcePackStorage(List.of()).getJsonUiProgram();

        final var shown = nodes(new HudToastUi("menu.title", "Body", HudToastUi.Phase.IN).resolve(program));
        final JsonObject popup = named(shown, "popup");
        assertEquals("[\"100% - 50px\",32]", popup.get("size").toString());
        assertEquals("[{\"anim_type\":\"offset\",\"easing\":\"linear\",\"from\":[0,0],\"to\":[0,32],\"duration\":0.5,"
                + "\"end_event\":\"toast_animation_in_finished\"}]", popup.getAsJsonObject("animation_program").get("tracks").toString());
        assertEquals("menu.title", named(shown, "title").get("text").getAsString());
        assertEquals("Body", named(shown, "subtext").get("text").getAsString());

        final var hidden = nodes(new HudToastUi("menu.title", "", HudToastUi.Phase.OUT).resolve(program));
        assertEquals("[{\"anim_type\":\"offset\",\"easing\":\"linear\",\"from\":[0,32],\"to\":[0,0],\"duration\":0.4,"
                + "\"end_event\":\"toast_animation_out_finished\"}]",
                named(hidden, "popup").getAsJsonObject("animation_program").get("tracks").toString());
        assertTrue(named(shown, "subtext_offset").get("visible").getAsBoolean());
        assertFalse(named(hidden, "subtext_offset").get("visible").getAsBoolean(), "empty content hides the content line");
    }

    @Test
    void recipeToastSlidesTheRecipePopupThirtyFourPixelsWithTheResultIcon() {
        Assumptions.assumeTrue(HudToastUi.class.getResource("/assets/viabedrock/builtin_ui.zip") != null);
        final var program = new ResourcePackStorage(List.of()).getJsonUiProgram();

        final var shown = nodes(new HudRecipeToastUi("New recipe unlocked!", "New recipe unlocked!", "minecraft:stick",
                HudToastUi.Phase.IN).resolve(program));
        assertEquals("[{\"anim_type\":\"offset\",\"easing\":\"linear\",\"from\":[0,0],\"to\":[0,34],\"duration\":0.5,"
                + "\"end_event\":\"toast_animation_in_finished\"}]",
                named(shown, "recipe_unlocked").getAsJsonObject("animation_program").get("tracks").toString());
        assertEquals("New recipe unlocked!", named(shown, "label").get("text").getAsString());
        assertEquals("", named(shown, "title").get("text").getAsString(), "crafting table recipes have no station line");
        assertEquals("minecraft:stick", named(shown, "item_renderer").get("item").getAsString());

        final var hidden = nodes(new HudRecipeToastUi("+ 5 more recipes", "+ 5 more recipes", "minecraft:stick",
                HudToastUi.Phase.OUT).resolve(program));
        assertEquals("[{\"anim_type\":\"offset\",\"easing\":\"linear\",\"from\":[0,34],\"to\":[0,0],\"duration\":0.4,"
                + "\"end_event\":\"toast_animation_out_finished\"}]",
                named(hidden, "recipe_unlocked").getAsJsonObject("animation_program").get("tracks").toString());
        assertEquals("+ 5 more recipes", named(hidden, "label").get("text").getAsString());
    }

    private static List<JsonObject> nodes(final JsonObject scene) {
        assertNotNull(scene);
        final var nodes = new ArrayList<JsonObject>();
        collect(scene.getAsJsonObject("root"), nodes);
        return nodes;
    }

    private static void collect(final JsonObject node, final List<JsonObject> nodes) {
        nodes.add(node);
        if (node.has("children")) {
            node.getAsJsonArray("children").forEach(child -> collect(child.getAsJsonObject(), nodes));
        }
    }

    private static JsonObject named(final List<JsonObject> nodes, final String name) {
        return nodes.stream().filter(node -> node.get("name").getAsString().equals(name)).findFirst().orElseThrow();
    }

}
