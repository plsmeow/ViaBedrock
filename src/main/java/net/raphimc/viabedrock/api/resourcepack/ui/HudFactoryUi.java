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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;

/** Resolves native HUD factories from the bundled and accepted HUD definitions. */
public abstract class HudFactoryUi implements UiBindings {

    private final Map<String, JsonElement> values;

    private final String factoryName;
    private final String controlKey;

    protected HudFactoryUi(final String factoryName, final String controlKey, final Map<String, JsonElement> controllerValues) {
        this.factoryName = factoryName;
        this.controlKey = controlKey;
        final JsonArray collection = new JsonArray();
        collection.add(controlKey);
        final var values = new HashMap<>(controllerValues);
        values.put("#hud_visible", new JsonPrimitive(true));
        values.put("#hud_alpha", new JsonPrimitive(1));
        values.put("#hud_propagate_alpha", new JsonPrimitive(true));
        values.put("#collection_length", collection);
        this.values = Map.copyOf(values);
    }

    public JsonObject resolve(final JsonUiProgram program) {
        try {
            return this.resolveScene(program);
        } catch (final RuntimeException unsupported) {
            return null;
        }
    }

    private JsonObject resolveScene(final JsonUiProgram program) {
        final JsonUiProgram.Resolution resolution = this.resolution(program, this.factoryName);
        final JsonObject root = this.factoryBranches(resolution.root());
        if (root == null || !resolution.missingTemplates().isEmpty()) {
            return null;
        }
        final JsonObject scene = new JsonObject();
        scene.addProperty("format", 1);
        scene.add("root", root);
        if (scene.toString().getBytes(StandardCharsets.UTF_8).length > JsonUiProgram.MAX_PAYLOAD_BYTES) {
            return null;
        }
        return scene;
    }

    /** HUD factories live in the HUD screen. Other overlay screens override where their factory is hosted. */
    protected JsonUiProgram.Resolution resolution(final JsonUiProgram program, final String factoryName) {
        return program.resolveHudFactory(factoryName, this);
    }

    private JsonObject factoryBranches(final JsonObject node) {
        if (node == null || node.has("ignored") && UiExpression.truth(node.get("ignored"))
                || node.has("visible") && !UiExpression.truth(node.get("visible"))) {
            return null;
        }
        final JsonArray children = node.getAsJsonArray("children");
        final boolean factory = this.factoryName.equals(node.has("factory_name") ? node.get("factory_name").getAsString() : "");
        final JsonArray selected = new JsonArray();
        if (children != null) {
            for (final JsonElement child : children) {
                final JsonObject branch = factory ? visibleBranch(child.getAsJsonObject()) : this.factoryBranches(child.getAsJsonObject());
                if (branch != null) {
                    selected.add(branch);
                }
            }
        }
        if (selected.isEmpty() && !factory) {
            return null;
        }
        final JsonObject result = node.deepCopy();
        result.add("children", selected);
        return result;
    }

    private static JsonObject visibleBranch(final JsonObject node) {
        if (node.has("ignored") && UiExpression.truth(node.get("ignored"))
                || node.has("visible") && !UiExpression.truth(node.get("visible"))) {
            return null;
        }
        return node;
    }

    @Override
    public Map<String, JsonElement> globals() {
        return this.values;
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
        return new Collection(List.of(), Map.of());
    }

    @Override
    public Map<String, JsonElement> variables(final Scope scope) {
        return this.values;
    }

    @Override
    public Map<String, JsonElement> bindings(final Scope scope) {
        return this.values;
    }

    @Override
    public String factoryKey() {
        return this.controlKey;
    }

    @Override
    public void decorate(final JsonObject node, final JsonObject control, final Map<String, JsonElement> resolved, final Scope scope) {
    }

}
