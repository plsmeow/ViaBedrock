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

import java.util.List;
import java.util.Map;

/** Authored Help resources are shared by inventory controllers. */
final class HelpUi {

    private HelpUi() {
    }

    /** Resolve the actual guide topics without replacing the inventory's owner or source collections. */
    static JsonObject resolve(final JsonUiProgram program, final boolean encyclopedia, final int selected) {
        if (selected < 0) {
            throw new IllegalArgumentException("Invalid native Help topic");
        }
        final String host = encyclopedia ? "encyclopedia.encyclopedia_screen" : "how_to_play.how_to_play_screen";
        final var bindings = new HelpBindings(program, encyclopedia, selected, "");
        program.resolve(host, bindings);
        if (bindings.title == null) {
            throw new IllegalArgumentException("Missing authored Help topic");
        }
        final var resolved = program.resolve(host, new HelpBindings(program, encyclopedia, selected, bindings.title));
        if (resolved.root() == null || !resolved.missingTemplates().isEmpty()) {
            throw new IllegalArgumentException("Incomplete authored Help scene");
        }
        final JsonObject scene = new JsonObject();
        scene.addProperty("format", 1);
        scene.add("root", resolved.root());
        scene.add("missing_templates", new JsonArray());
        return scene;
    }

    private static final class HelpBindings implements UiBindings {

        private final JsonUiProgram program;
        private final int selected;
        private final boolean encyclopedia;
        private final Map<String, JsonElement> globals;
        private String title;

        private HelpBindings(final JsonUiProgram program, final boolean encyclopedia, final int selected, final String title) {
            this.program = program;
            this.encyclopedia = encyclopedia;
            this.selected = selected;
            this.globals = Map.of(
                    "#keyboard_being_used", new JsonPrimitive(true), "#gamepad_being_used", new JsonPrimitive(false),
                    "#touch_being_used", new JsonPrimitive(false), "#help_selected_index", new JsonPrimitive(selected),
                    "$toggle_binding_type", new JsonPrimitive("global"),
                    "$toggle_state_binding_name", new JsonPrimitive("($toggle_group_forced_index = #help_selected_index)"),
                    "#section_title", new JsonPrimitive(title));
        }

        @Override
        public Map<String, JsonElement> globals() {
            return this.globals;
        }

        @Override
        public String defaultCollection() {
            return "";
        }

        @Override
        public boolean ownsCollection(final String name) {
            return false;
        }

        @Override
        public Collection collection(final String name, final Scope parent) {
            throw new IllegalArgumentException("Unsupported Help collection " + name);
        }

        @Override
        public Map<String, JsonElement> variables(final Scope scope) {
            return this.globals;
        }

        @Override
        public Map<String, JsonElement> bindings(final Scope scope) {
            return this.globals;
        }

        @Override
        public String factoryKey() {
            return "";
        }

        @Override
        public void decorate(final JsonObject node, final JsonObject control, final Map<String, JsonElement> resolved, final Scope scope) {
            if (JsonUiProgram.string(node, "type").equals("toggle") && node.has("toggle_group_forced_index")) {
                final int index = node.get("toggle_group_forced_index").getAsInt();
                node.addProperty("help_topic", index);
                if (index == this.selected && resolved.containsKey("$section_topic")) {
                    final String key = "howtoplay." + resolved.get("$section_topic").getAsString();
                    this.title = this.encyclopedia
                            ? this.program.translate("howtoplay.encyclopedia.title") + ": " + this.program.translate(key)
                            : this.program.translate(key + ".title");
                }
            }
            final String text = JsonUiProgram.string(node, "text");
            if (text.startsWith("#pre_process_")) {
                final String translated = this.program.translate(text.substring("#pre_process_".length()));
                node.addProperty("text", translated);
                node.add("text_component", this.program.textComponent(translated));
                node.addProperty("localize", false);
            }
            if (node.has("button_mappings")) {
                for (final var value : node.getAsJsonArray("button_mappings")) {
                    final var mapping = value.getAsJsonObject();
                    for (final String field : List.of("from_button_id", "to_button_id", "mapping_type")) {
                        if (mapping.has(field)) {
                            mapping.addProperty(field, UiExpression.text(JsonUiProgram.resolveValue(mapping.get(field), resolved, 0)));
                        }
                    }
                    if (mapping.has("ignored")) {
                        mapping.addProperty("ignored", UiExpression.truth(JsonUiProgram.resolveValue(mapping.get("ignored"), resolved, 0)));
                    }
                    if (JsonUiProgram.string(node, "type").equals("button") && JsonUiProgram.string(mapping, "to_button_id").equals("button.menu_exit")) {
                        node.addProperty("help_close", true);
                        node.addProperty("action", 0);
                    }
                }
            }
        }

    }

}
