/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerCustomFormUiTest {

    private static ServerFormUi ui() {
        return ui(Map.of());
    }

    private static ServerFormUi ui(final Map<String, String> translations) {
        final String definitions = """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"factory","control_ids":{"custom_form":"@server_form.custom","long_form":"@server_form.action"}},
                 "custom":{"type":"stack_panel","factory":{"control_ids":{"label":"@server_form.label","header":"@server_form.label","divider":"@server_form.label","toggle":"@server_form.toggle","input":"@server_form.input","slider":"@server_form.slider","step_slider":"@server_form.step","dropdown":"@server_form.dropdown"}},
                   "bindings":[{"binding_name":"#custom_form_length","binding_name_override":"#collection_length"}],
                   "controls":[{"submit":{"type":"button","$pressed_button_name":"button.submit_custom_form"}}]},
                 "label":{"type":"label","text":"#custom_text"},
                 "toggle":{"type":"toggle","$state_binding":"#custom_toggle_state","$enabled_type":"none","$bag":{"#enabled":true},"property_bag":"$bag",
                   "bindings":[{"binding_name":"$state_binding","binding_name_override":"#toggle_state"},{"binding_name":"#missing","binding_name_override":"#enabled","binding_type":"$enabled_type"},
                     {"binding_name":"#missing","binding_name_override":"#toggle_state","ignored":true}]},
                 "input":{"type":"edit_box","bindings":[{"binding_name":"#custom_input_text","binding_name_override":"#text_edit_box_text"}]},
                 "slider":{"type":"slider","bindings":[{"binding_name":"#custom_slider_value","binding_name_override":"#slider_value"}],"controls":[{"caption":{"type":"label","text":"#custom_slider_text"}}]},
                 "step":{"type":"slider","$enabled_type|default":"none","$enabled_type":"$enabled_type",
                   "bindings":[{"binding_name":"#custom_slider_step_value","binding_name_override":"#slider_value"},{"binding_name":"#missing","binding_name_override":"#enabled","binding_type":"$enabled_type"}],
                   "controls":[{"caption":{"type":"label","text":"#custom_slider_step_text"}}]},
                 "dropdown":{"type":"panel","controls":[{"expand":{"type":"toggle"}},{"options":{"type":"stack_panel","visible":"#custom_dropdown","collection_name":"custom_dropdown","factory":{"control_name":"@server_form.option"}}}]},
                 "option":{"type":"toggle","bindings":[{"binding_name":"#custom_radio_toggled","binding_name_override":"#toggle_state"}],"controls":[{"label":{"type":"label","text":"#custom_radio_text","bindings":[{"binding_name":"#custom_radio_text","binding_name_override":"#text"}]}}]}}
                """;
        return new ServerFormUi(List.of(Map.of("ui/server_form.json", definitions.getBytes(StandardCharsets.UTF_8))), key -> translations.getOrDefault(key, key));
    }

    private static JsonObject form() {
        return JsonParser.parseString("""
                {"type":"custom_form","title":"Settings","content":[
                  {"type":"header","text":"Heading"},{"type":"toggle","text":"Toggle","default":true},
                  {"type":"label","text":"Prose"},{"type":"input","text":"Name","default":"Name"},
                  {"type":"slider","text":"Range","min":3,"max":8},{"type":"step_slider","text":"Step","steps":["A","B","C"],"default":1},
                  {"type":"divider"},{"type":"dropdown","text":"Choice","options":["A","B","C"],"default":2}]}
                """).getAsJsonObject();
    }

    private static List<JsonObject> nodes(final JsonObject node) {
        final List<JsonObject> result = new ArrayList<>();
        result.add(node);
        if (node.has("children")) {
            node.getAsJsonArray("children").forEach(child -> result.addAll(nodes(child.getAsJsonObject())));
        }
        return result;
    }

    @Test
    void ignoredReadsInheritedVariablesOnly() {
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"stack_panel","$flag|default":false,"controls":[
                   {"a@server_form.lbl":{"$flag":true,"ignored":"$flag","text":"own_true"}},
                   {"b@server_form.lbl":{"ignored":"$flag","text":"parent_false"}},
                   {"c@server_form.lbl":{"$flag":true,"ignored":"(not $flag)","text":"not_own_true"}},
                   {"d@server_form.lbl_default":{"ignored":"$dflag","text":"own_default_true"}}]},
                 "lbl":{"type":"label"},
                 "lbl_default":{"type":"label","$dflag|default":true}}
                """.getBytes(StandardCharsets.UTF_8))), key -> key);
        final JsonObject form = JsonParser.parseString("{\"type\":\"custom_form\",\"title\":\"Probe\",\"content\":[]}").getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        assertEquals(List.of("own_true", "parent_false", "own_default_true"), nodes(scene.getAsJsonObject("root")).stream()
                .filter(node -> node.has("text")).map(node -> node.get("text").getAsString()).toList());
    }

    @Test
    void factoryCreatedControlsDoNotInheritAncestorVariables() {
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"panel","controls":[{"wrapper@server_form.wrapper":{"$probe_x":[60,0]}}]},
                 "wrapper":{"type":"panel","controls":[{"direct@server_form.marker":{}},
                   {"server_form_factory":{"type":"factory","control_ids":{"custom_form":"@server_form.marker"}}}]},
                 "marker":{"type":"label","$probe_x|default":[0,0],"offset":"$probe_x","text":"marker"}}
                """.getBytes(StandardCharsets.UTF_8))), key -> key);
        final JsonObject form = JsonParser.parseString("{\"type\":\"custom_form\",\"title\":\"Probe\",\"content\":[]}").getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        final List<String> offsets = nodes(scene.getAsJsonObject("root")).stream().filter(node -> node.has("text"))
                .map(node -> node.get("offset").toString()).toList();
        assertEquals(List.of("[60,0]", "[0,0]"), offsets);
    }

    @Test
    void factoryCreatedControlsSeeVariablesTheirFactoryDeclares() {
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"panel","controls":[{"wrapper@server_form.wrapper":{"$probe_y":[0,9]}}]},
                 "wrapper":{"type":"panel","controls":[
                   {"server_form_factory@server_form.factory":{"$probe_x":[60,0]}}]},
                 "factory":{"type":"factory","$probe_x|default":[1,1],"control_ids":{"custom_form":"@server_form.marker"}},
                 "marker":{"type":"label","$probe_x|default":[0,0],"$probe_y|default":[0,0],"offset":"$probe_x","size":"$probe_y","text":"marker"}}
                """.getBytes(StandardCharsets.UTF_8))), key -> key);
        final JsonObject form = JsonParser.parseString("{\"type\":\"custom_form\",\"title\":\"Probe\",\"content\":[]}").getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        final JsonObject marker = nodes(scene.getAsJsonObject("root")).stream().filter(node -> node.has("text"))
                .findFirst().orElseThrow();
        assertEquals("[60,0]", marker.get("offset").toString());
        assertEquals("[0,0]", marker.get("size").toString());
    }

    @Test
    void dropdownControlExpandsLikeToggle() {
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"stack_panel","collection_name":"custom_form",
                   "factory":{"control_ids":{"dropdown":"@server_form.dropdown"}},
                   "bindings":[{"binding_name":"#custom_form_length","binding_name_override":"#collection_length"}]},
                 "dropdown":{"type":"dropdown","dropdown_name":"custom_dropdown","toggle_name":"custom_dropdown",
                   "unchecked_control":"closed","checked_control":"open",
                   "controls":[{"closed":{"type":"label","text":"#dropdown_option_text"}},{"open":{"type":"label","text":"#dropdown_option_text"}}]}}
                """.getBytes(StandardCharsets.UTF_8))), key -> key);
        final JsonObject form = JsonParser.parseString("""
                {"type":"custom_form","title":"Preferences","content":[{"type":"dropdown","text":"Region","options":["Europe","America"],"default":1}]}
                """).getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        final JsonObject toggle = nodes(scene.getAsJsonObject("root")).stream()
                .filter(node -> node.has("dropdown_name")).findFirst().orElseThrow();
        assertEquals("toggle", toggle.get("type").getAsString());
        assertEquals("expand", toggle.get("command").getAsString());
    }

    @Test
    void packFactoryWithoutHeaderKeepsTheLowerHeaderControl() {
        final String lower = """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"stack_panel","collection_name":"custom_form",
                   "factory":{"name":"buttons","control_ids":{"label":"@server_form.plain","header":"@server_form.heading"}},
                   "bindings":[{"binding_name":"#custom_form_length","binding_name_override":"#collection_length"}]},
                 "plain":{"type":"label","text":"#custom_text"},
                 "heading":{"type":"label","text":"#custom_text","font_size":"large"}}
                """;
        final String upper = """
                {"namespace":"server_form",
                 "main_screen_content":{"factory":{"control_ids":{"label":"@server_form.styled"}}},
                 "styled":{"type":"label","text":"#custom_text","color":"yellow"}}
                """;
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", lower.getBytes(StandardCharsets.UTF_8)),
                Map.of("ui/server_form.json", upper.getBytes(StandardCharsets.UTF_8))), key -> key);
        final JsonObject form = JsonParser.parseString("""
                {"type":"custom_form","title":"Preferences","content":[{"type":"header","text":"Display"},{"type":"label","text":"Prose"}]}
                """).getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        final var labels = nodes(scene.getAsJsonObject("root")).stream().filter(node -> node.has("text")).toList();
        assertEquals(List.of("Display", "Prose"), labels.stream().map(node -> node.get("text").getAsString()).toList());
        assertEquals("large", labels.getFirst().get("font_size").getAsString());
        assertEquals("yellow", labels.get(1).get("color").getAsString());
    }

    @Test
    void dropdownOptionsComeFromFactoryNamedThroughVariable() {
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"stack_panel","collection_name":"custom_form",
                   "factory":{"control_ids":{"dropdown":"@server_form.dropdown"}},
                   "bindings":[{"binding_name":"#custom_form_length","binding_name_override":"#collection_length"}]},
                 "radio_group":{"type":"stack_panel","$radio_factory|default":{"name":"empty"},"$radio_collection_name|default":"",
                   "factory":"$radio_factory","collection_name":"$radio_collection_name"},
                 "dropdown":{"type":"panel","controls":[{"options@server_form.radio_group":{
                   "$radio_factory":{"name":"buttons","control_name":"server_form.option"},"$radio_collection_name":"custom_dropdown",
                   "bindings":[{"binding_name":"#custom_dropdown_length","binding_name_override":"#collection_length","binding_collection_name":"custom_form"}]}}]},
                 "option":{"type":"label","text":"#custom_radio_text"}}
                """.getBytes(StandardCharsets.UTF_8))), key -> key);
        final JsonObject form = JsonParser.parseString("""
                {"type":"custom_form","title":"Chat Settings","content":[
                  {"type":"dropdown","text":"DM privacy","options":["Everyone","Friends only","Block all"],"default":0}]}
                """).getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        assertEquals(List.of("Everyone", "Friends only", "Block all"), nodes(scene.getAsJsonObject("root")).stream()
                .filter(node -> node.has("text")).map(node -> node.get("text").getAsString()).toList());
    }

    @Test
    void unrelatedAtlasIndexesDoNotDisplaceCustomFormControls() {
        final var ui = new ServerFormUi(List.of(Map.of(
                "ui/server_form.json", """
                        {"namespace":"server_form","main_screen_content":{"type":"panel","controls":[
                        {"picture":{"type":"image","texture":"textures/ui/panel"}}]}}
                        """.getBytes(StandardCharsets.UTF_8),
                "textures/ui/panel.json", "{\"nineslice_size\":2,\"base_size\":[16,16]}".getBytes(StandardCharsets.UTF_8),
                "textures/item_texture.json", ("{\"texture_data\":\"" + "A".repeat(1 << 20) + "\"}").getBytes(StandardCharsets.UTF_8))));
        final var form = JsonParser.parseString("{\"type\":\"custom_form\",\"title\":\"Settings\",\"content\":[]}").getAsJsonObject();
        final var scene = ui.resolve(form);
        assertNotNull(scene);
        assertFalse(scene.has("program"));
        final var picture = nodes(scene.getAsJsonObject("root")).stream()
                .filter(node -> node.get("type").getAsString().equals("image")).findFirst().orElseThrow();
        assertEquals(2, picture.get("nineslice_size").getAsInt());
        assertEquals("[16,16]", picture.get("base_size").toString());
    }

    @Test
    void largeCustomFormsSendOnlyTheFormAndResolveTheSameSceneFromTheSameSources() {
        final JsonObject form = form();
        form.getAsJsonArray("content").get(0).getAsJsonObject().addProperty("text", "A".repeat(270_000));
        final JsonObject scene = ui().resolve(form);
        assertNotNull(scene);
        // The resolved scene exceeds the wire bound; only the form crosses the network.
        assertTrue(scene.toString().getBytes(StandardCharsets.UTF_8).length > (1 << 20));
        assertTrue(form.toString().getBytes(StandardCharsets.UTF_8).length < (1 << 20));
        final JsonObject frontend = ui().resolve(JsonParser.parseString(form.toString()).getAsJsonObject());
        assertNotNull(frontend);
        assertEquals(scene, frontend);
    }

    @Test
    void stateRetainsOriginalNullSlotsAndTypedDefaults() {
        final JsonArray state = ServerFormUi.responseValues(form(), null);
        assertEquals(8, state.size());
        assertTrue(state.get(0).isJsonNull());
        assertTrue(state.get(2).isJsonNull());
        assertTrue(state.get(6).isJsonNull());
        assertTrue(state.get(1).getAsBoolean());
        assertEquals(3, state.get(4).getAsInt());
        assertEquals(1, state.get(5).getAsInt());
        assertEquals(2, state.get(7).getAsInt());
        final JsonArray changed = state.deepCopy();
        changed.set(1, JsonParser.parseString("false"));
        changed.set(3, JsonParser.parseString("\"Edited\""));
        changed.set(7, JsonParser.parseString("0"));
        assertEquals(changed, ServerFormUi.responseValues(form(), changed));
        assertEquals(2, state.get(7).getAsInt());
    }

    @Test
    void typedFactoryAndNestedOptionsReResolveThroughTheSameProgram() {
        final JsonObject first = ui().resolve(form());
        assertNotNull(first);
        assertEquals(2, first.get("format").getAsInt());
        assertEquals(8, first.getAsJsonArray("inputs").size());
        final List<JsonObject> initialNodes = nodes(first.getAsJsonObject("root"));
        assertTrue(initialNodes.stream().filter(node -> node.has("input")).allMatch(node -> node.get("enabled").getAsBoolean()));
        assertTrue(initialNodes.stream().anyMatch(node -> node.has("command") && node.get("command").getAsString().equals("submit")));
        assertEquals(Set.of(1, 3, 4, 5, 7), initialNodes.stream().filter(node -> node.has("input"))
                .map(node -> node.getAsJsonObject("input").get("index").getAsInt()).collect(java.util.stream.Collectors.toSet()));
        final ServerFormUi replay = ui();
        final JsonArray changed = first.getAsJsonArray("values").deepCopy();
        changed.set(7, JsonParser.parseString("1"));
        final JsonObject open = replay.resolve(form(), changed, Set.of(7));
        assertNotNull(open);
        final List<JsonObject> options = nodes(open.getAsJsonObject("root")).stream()
                .filter(node -> node.has("input") && node.getAsJsonObject("input").has("option")).toList();
        assertEquals(3, options.size());
        assertEquals(List.of(0, 1, 2), options.stream().map(node -> node.getAsJsonObject("input").get("option").getAsInt()).toList());
        assertTrue(options.stream().allMatch(node -> node.getAsJsonObject("input").get("index").getAsInt() == 7));
        assertEquals(List.of(false, true, false), options.stream().map(node -> node.get("toggle_state").getAsBoolean()).toList());
        assertEquals(first.getAsJsonArray("values").get(7).getAsInt(), 2);
    }

    @Test
    void localizedSliderCaptionsUseTheSameSerializedLanguageAfterStateChanges() {
        final JsonObject form = form();
        form.getAsJsonArray("content").get(4).getAsJsonObject().addProperty("step", 0.5F);
        final JsonObject first = ui(Map.of("options.sliderLabelFormat", "%2 / %1")).resolve(form);
        assertNotNull(first);
        final List<String> captions = nodes(first.getAsJsonObject("root")).stream().filter(node -> node.has("text"))
                .map(node -> node.get("text").getAsString()).toList();
        assertTrue(captions.contains("3.000000 / Range"));
        assertTrue(captions.contains("B / Step"));
        final JsonArray changed = first.getAsJsonArray("values").deepCopy();
        changed.set(4, JsonParser.parseString("3.5"));
        changed.set(5, JsonParser.parseString("2"));
        final JsonObject edited = ui(Map.of("options.sliderLabelFormat", "%2 / %1")).resolve(form, changed, Set.of());
        assertNotNull(edited);
        final List<String> updated = nodes(edited.getAsJsonObject("root")).stream().filter(node -> node.has("text"))
                .map(node -> node.get("text").getAsString()).toList();
        assertTrue(updated.contains("3.500000 / Range"));
        assertTrue(updated.contains("C / Step"));
        assertEquals(first.getAsJsonArray("values").get(5).getAsInt(), 1);
    }

    @Test
    void malformedStateAndUnsupportedElementsDoNotLoseResponsePositions() {
        final JsonObject form = form();
        final JsonArray state = ServerFormUi.responseValues(form, null);
        state.set(0, JsonParser.parseString("1"));
        assertThrows(IllegalArgumentException.class, () -> ServerFormUi.responseValues(form, state));
        assertNull(ui().resolve(form, state, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> ServerFormUi.responseValues(form, new JsonArray()));
        form.getAsJsonArray("content").get(7).getAsJsonObject().addProperty("type", "multiselect");
        assertNull(ui().resolve(form));
    }

}
