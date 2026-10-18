/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.util.List;
import java.util.function.UnaryOperator;
import net.raphimc.viabedrock.api.util.TextUtil;

/** Native form captions accept RawMessage objects as well as ordinary strings. */
public final class FormText {

    private FormText() { }

    public static JsonObject resolve(final JsonObject source, final UnaryOperator<String> translator) {
        final JsonObject form = source.deepCopy();
        captions(form, translator, List.of("title", "content", "button1", "button2", "submit_button"));
        for (final String collection : List.of("content", "buttons", "elements")) {
            if (!form.has(collection) || !form.get(collection).isJsonArray()) {
                continue;
            }
            for (final JsonElement value : form.getAsJsonArray(collection)) {
                if (!value.isJsonObject()) {
                    continue;
                }
                final JsonObject element = value.getAsJsonObject();
                captions(element, translator, List.of("text", "label", "placeholder", "default"));
                for (final String options : List.of("options", "steps")) {
                    if (!element.has(options) || !element.get(options).isJsonArray()) {
                        continue;
                    }
                    final var entries = element.getAsJsonArray(options);
                    for (int index = 0; index < entries.size(); index++) {
                        entries.set(index, caption(entries.get(index), translator));
                    }
                }
            }
        }
        return form;
    }

    private static void captions(final JsonObject object, final UnaryOperator<String> translator, final List<String> names) {
        for (final String name : names) {
            if (object.has(name)) {
                object.add(name, caption(object.get(name), translator));
            }
        }
    }

    private static JsonElement caption(final JsonElement value, final UnaryOperator<String> translator) {
        return value.isJsonObject() && value.getAsJsonObject().has("rawtext")
                ? new JsonPrimitive(TextUtil.resolveRawText(value.toString(), translator)) : value;
    }

}
