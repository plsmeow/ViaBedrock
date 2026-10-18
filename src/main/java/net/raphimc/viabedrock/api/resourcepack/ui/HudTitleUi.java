/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.util.Map;

/** Resolves native title factories from the bundled and accepted HUD definitions. */
public final class HudTitleUi extends HudFactoryUi {

    private final UiRetainedBindings retained;

    public HudTitleUi(final String title, final String subtitle, final int fadeIn, final int stay, final int fadeOut) {
        this(title, subtitle, fadeIn, stay, fadeOut, null);
    }

    /** Retained state belongs to one created title factory and is replaced when the next title creates another. */
    public HudTitleUi(final String title, final String subtitle, final int fadeIn, final int stay, final int fadeOut,
                      final UiRetainedBindings retained) {
        super("hud_title_text_factory", "hud_title_text", Map.ofEntries(
                Map.entry("#hud_title_text_string", new JsonPrimitive(title)),
                Map.entry("#hud_subtitle_text_string", new JsonPrimitive(subtitle)),
                Map.entry("$title_text", new JsonPrimitive(title)),
                Map.entry("$subtitle_text", new JsonPrimitive(subtitle)),
                Map.entry("$subtitle_initially_visible", new JsonPrimitive(!subtitle.isEmpty())),
                Map.entry("$title_alpha", new JsonPrimitive(0.6)),
                Map.entry("$title_shadow", new JsonPrimitive(false)),
                Map.entry("$title_fade_in_time", new JsonPrimitive(fadeIn / 20D)),
                Map.entry("$title_stay_time", new JsonPrimitive(stay / 20D)),
                Map.entry("$title_fade_out_time", new JsonPrimitive(fadeOut / 20D))));
        this.retained = retained;
    }

    @Override
    public UiRetainedBindings retainedBindings() {
        return this.retained;
    }

}
