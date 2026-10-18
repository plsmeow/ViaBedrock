/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;

import java.util.Map;

/**
 * Resolves the recipe_unlocked popup that the 1.26.60.5 client creates for toast type 13. The toast constructor
 * (0x140fa9f88) selects the recipe_unlocked control and a 34 px offset, so the controller (0x1452403c0) slides the
 * popup 34 px down over 0.5 s and back up over 0.4 s. The icon binding takes the current entry's result item.
 * <p>
 * The first line is the recipe toast title, or "+N more recipes" on the entry after the 30 cycled ones
 * (0x145290380). The second line is the entry's station description (0x140f99f00). That table has no
 * crafting_table entry, and the client only lists crafting_table recipes, so the second line stays empty.
 */
public final class HudRecipeToastUi extends HudFactoryUi {

    private final String item;

    public HudRecipeToastUi(final String title, final String longestText, final String item, final HudToastUi.Phase phase) {
        super("toast_factory", "recipe_unlocked", values(title, longestText, phase));
        this.item = item;
    }

    @Override
    protected JsonUiProgram.Resolution resolution(final JsonUiProgram program, final String factoryName) {
        return program.resolveFactory("toast_screen.toast_screen_content", factoryName, this);
    }

    @Override
    public void decorate(final JsonObject node, final JsonObject control, final Map<String, JsonElement> resolved, final Scope scope) {
        if ("inventory_item_renderer".equals(JsonUiProgram.string(node, "renderer"))) {
            node.addProperty("item", this.item);
        }
    }

    private static Map<String, JsonElement> values(final String title, final String longestText, final HudToastUi.Phase phase) {
        final boolean in = phase == HudToastUi.Phase.IN;
        return Map.ofEntries(
                Map.entry("$toast_offset", vector(0, 34)),
                Map.entry("$transition_time", new JsonPrimitive(in ? 0.5 : 0.4)),
                Map.entry("$anim_event_name", new JsonPrimitive(in ? "toast_animation_in_finished" : "toast_animation_out_finished")),
                Map.entry("$popup_distance_from", in ? vector(0, 0) : vector(0, 34)),
                Map.entry("$popup_distance_to", in ? vector(0, 34) : vector(0, 0)),
                Map.entry("$popup_alpha_from", new JsonPrimitive(in ? 0 : 1)),
                Map.entry("$popup_alpha_to", new JsonPrimitive(in ? 1 : 0)),
                Map.entry("$popup_background_alpha_from", new JsonPrimitive(0)),
                Map.entry("$popup_background_alpha_to", new JsonPrimitive(0)),
                Map.entry("#toast_title", new JsonPrimitive(title)),
                Map.entry("#toast_second_line", new JsonPrimitive("")),
                Map.entry("#longest_text", new JsonPrimitive(longestText)),
                Map.entry("#recipe_unlocked", new JsonPrimitive(0)));
    }

    private static JsonArray vector(final int x, final int y) {
        final JsonArray vector = new JsonArray();
        vector.add(x);
        vector.add(y);
        return vector;
    }

}
