/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;

import java.util.Map;

/**
 * Resolves the generic toast popup that the 1.26.60.5 client creates for a ToastRequest packet (toast type 8).
 * The toast screen controller supplies these values when it creates the popup factory instance: a 32 px popup
 * that slides down from the top edge over 0.5 s and back up over 0.4 s, with raw title and content text.
 */
public final class HudToastUi extends HudFactoryUi {

    public enum Phase {
        IN, OUT
    }

    public HudToastUi(final String title, final String content, final Phase phase) {
        super("toast_factory", "popup", values(title, content, phase));
    }

    @Override
    protected JsonUiProgram.Resolution resolution(final JsonUiProgram program, final String factoryName) {
        return program.resolveFactory("toast_screen.toast_screen_content", factoryName, this);
    }

    private static Map<String, JsonElement> values(final String title, final String content, final Phase phase) {
        final boolean in = phase == Phase.IN;
        return Map.ofEntries(
                Map.entry("$popup_size", vector(new JsonPrimitive("100% - 50px"), new JsonPrimitive(32))),
                Map.entry("$toast_offset", vector(0, 32)),
                Map.entry("$transition_time", new JsonPrimitive(in ? 0.5 : 0.4)),
                Map.entry("$anim_event_name", new JsonPrimitive(in ? "toast_animation_in_finished" : "toast_animation_out_finished")),
                Map.entry("$popup_distance_from", in ? vector(0, 0) : vector(0, 32)),
                Map.entry("$popup_distance_to", in ? vector(0, 32) : vector(0, 0)),
                Map.entry("$popup_alpha_from", new JsonPrimitive(in ? 0 : 1)),
                Map.entry("$popup_alpha_to", new JsonPrimitive(in ? 1 : 0)),
                Map.entry("$popup_background_alpha_from", new JsonPrimitive(0)),
                Map.entry("$popup_background_alpha_to", new JsonPrimitive(0)),
                Map.entry("#toast_title", new JsonPrimitive(title)),
                Map.entry("#toast_subtitle", new JsonPrimitive(content)),
                Map.entry("#toast_subtitle_visible", new JsonPrimitive(!content.isEmpty())),
                Map.entry("#toast_font_type", new JsonPrimitive("default")),
                Map.entry("#is_achievement", new JsonPrimitive(false)),
                Map.entry("#button_visible", new JsonPrimitive(false)),
                Map.entry("#button_text", new JsonPrimitive("")),
                Map.entry("#text_padding_visible", new JsonPrimitive(false)),
                Map.entry("#toast_icon_section_content", new JsonArray()));
    }

    private static JsonArray vector(final int x, final int y) {
        return vector(new JsonPrimitive(x), new JsonPrimitive(y));
    }

    private static JsonArray vector(final JsonElement x, final JsonElement y) {
        final JsonArray vector = new JsonArray();
        vector.add(x);
        vector.add(y);
        return vector;
    }

}
