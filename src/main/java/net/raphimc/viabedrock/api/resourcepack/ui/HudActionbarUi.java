/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.util.Map;

/** Resolves action-bar factories independently of title instances and title timing. */
public final class HudActionbarUi extends HudFactoryUi {

    public HudActionbarUi(final String text) {
        super("hud_actionbar_text_factory", "hud_actionbar_text", Map.of(
                "$actionbar_text", new JsonPrimitive(text),
                "$actionbar_text_background_alpha", new JsonPrimitive(0.6)));
    }

}
