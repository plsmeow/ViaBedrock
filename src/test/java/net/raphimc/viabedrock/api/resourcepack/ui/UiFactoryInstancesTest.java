/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UiFactoryInstancesTest {

    @Test
    void onlyBooleanExclusiveRetiresEveryExactRuntimeName() {
        // Bedrock 1.26.60.5: original 141917070 prefix, 1419225b0 retirement and 141922870 detach.
        for (final String exclusive : List.of("true", "false", "1", "1.0", "\"true\"", "null")) {
            final var factory = new UiFactoryInstances();
            final var first = factory.create(event("popup_tip_text", "null"));
            final var peer = factory.create(event("popup", "null"));
            final var duplicate = factory.create(event("popup_tip_text", "null"));
            final var created = factory.create(event("popup_tip_text", exclusive));
            assertEquals(exclusive.equals("true") ? List.of(peer, created) : List.of(first, peer, duplicate, created), factory.instances());
            assertFalse(factory.retire(created.id() + 1));
            assertTrue(factory.retire(created.id()));
            assertEquals(exclusive.equals("true") ? List.of(peer) : List.of(first, peer, duplicate), factory.instances());
        }
    }

    @Test
    void replacementOwnsItsPropertiesAndIgnoresLateRetirementOfThePreviousCreation() {
        final var factory = new UiFactoryInstances();
        final var properties = event("popup_tip_text", "true");
        properties.add("#selected_hover_text", JsonParser.parseString("[\"original\"]"));
        final var first = factory.create(properties);
        properties.getAsJsonArray("#selected_hover_text").set(0, JsonParser.parseString("\"changed\""));
        first.properties().getAsJsonArray("#selected_hover_text").set(0, JsonParser.parseString("\"external\""));
        assertEquals(JsonParser.parseString("[\"original\"]"), first.properties().get("#selected_hover_text"));
        final var replacement = factory.create(properties);
        assertNotEquals(first.id(), replacement.id());
        assertFalse(factory.retire(first.id()));
        assertEquals(List.of(replacement), factory.instances());
    }

    @Test
    void retainedStateBelongsToEachCreatedFactoryInstance() {
        // The research composition control: both instances showed "First" and a replacement inherited it.
        final var program = new JsonUiProgram(Map.of("ui/audit.json", """
                {"namespace":"audit","root":{"type":"panel","controls":[
                  {"details":{"type":"factory","control_name":"@audit.popup"}}
                ]},"popup":{"type":"label","text":"#kept","bindings":[
                  {"binding_type":"view","source_property_name":"true","target_property_name":"#visible"},
                  {"binding_type":"view","source_property_name":"#message","target_property_name":"#kept","binding_condition":"visibility_changed"}
                ]}}
                """.getBytes(StandardCharsets.UTF_8)), List.of());
        final var factory = new UiFactoryInstances();
        factory.create(JsonParser.parseString("{\"name\":\"popup\",\"#message\":\"First\"}").getAsJsonObject());
        factory.create(JsonParser.parseString("{\"name\":\"popup\",\"#message\":\"Second\"}").getAsJsonObject());
        final var retained = new UiRetainedBindings();
        assertEquals(List.of("First", "Second"), texts(program, factory, retained));
        assertEquals(List.of("First", "Second"), texts(program, factory, retained));
        factory.create(JsonParser.parseString("{\"name\":\"popup\",\"#message\":\"Replacement\",\"exclusive\":true}").getAsJsonObject());
        assertEquals(List.of("Replacement"), texts(program, factory, retained));
    }

    private static List<String> texts(final JsonUiProgram program, final UiFactoryInstances factory, final UiRetainedBindings retained) {
        final var bindings = new HudFactoryUi("", "", Map.of()) {
            @Override
            public List<UiFactoryInstances.Instance> factoryInstances(final String name, final Scope scope) {
                return name.equals("details") ? factory.instances() : null;
            }

            @Override
            public UiRetainedBindings retainedBindings() {
                return retained;
            }
        };
        final var children = program.resolve("audit.root", bindings).root().getAsJsonArray("children").get(0)
                .getAsJsonObject().getAsJsonArray("children");
        final List<String> texts = new ArrayList<>();
        children.forEach(child -> texts.add(child.getAsJsonObject().get("text").getAsString()));
        return texts;
    }

    private static JsonObject event(final String name, final String exclusive) {
        final var properties = new JsonObject();
        properties.addProperty("name", name);
        if (!exclusive.equals("null")) {
            properties.add("exclusive", JsonParser.parseString(exclusive));
        }
        return properties;
    }

}
