/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import static org.junit.jupiter.api.Assertions.*;

class ServerFormUiTest {

    private static final String UI = """
            {"namespace":"server_form",
             "third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
             "main_screen_content":{"type":"grid","grid_dimensions":[2,2],
               "factory":{"control_name":"server_form.cell"}},
             "cell":{"type":"panel","$pressed_button_name":"button.form_button_click",
               "bindings":[{"binding_name":"(not ((#form_button_text - 'tile:') = #form_button_text))","binding_name_override":"#visible"}],
               "controls":[{"action@server_form.base_button":{"$label":"(#form_button_text - 'tile:')"}}]},
             "base_button":{"type":"button","size":[80,40],"$label|default":"unbound",
               "controls":[{"caption":{"type":"label","text":"$label","size":["100%",20]}}]}}
            """;

    private static final String BUILT_IN_FORM_FACTORY = """
            {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
             "main_screen_content":{"type":"panel","controls":[{"server_form_factory":{"type":"factory",
               "control_ids":{"long_form":"@server_form.hidden","custom_form":"@server_form.custom"}}}]},
             "hidden":{"type":"panel","visible":false},
             "custom":{"type":"stack_panel","controls":[{"submit":{"type":"button","$pressed_button_name":"button.submit_custom_form"}}]}}
            """;

    private static final String PANEL_HOSTED_FORM_FACTORY = """
            {"namespace":"server_form",
             "main_screen_content":{"modifications":[{"array_name":"controls","operation":"insert_back","value":[
               {"authored_forms":{"type":"panel","factory":{"name":"server_form_factory","control_ids":{"long_form":"@server_form.authored"}}}},
               {"unrelated":{"type":"panel","factory":{"name":"social_icons_factory","control_ids":{"icon":"@server_form.authored"}}}}]}]},
             "authored":{"type":"stack_panel","collection_name":"form_buttons",
               "bindings":[{"binding_name":"#form_button_contents","binding_name_override":"#collection_length"}],
               "factory":{"name":"rows","control_ids":{"button":"server_form.action","header":"server_form.prose"}}},
             "action":{"type":"button","$pressed_button_name":"button.form_button_click",
               "controls":[{"caption":{"type":"label","text":"#form_button_text"}}]},
             "prose":{"type":"label","text":"#form_button_text"}}
            """;

    private static Map<String, byte[]> definitions(final String content) {
        return Map.of("ui/server_form.json", content.getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject form(final String... text) {
        final JsonObject form = new JsonObject();
        form.addProperty("type", "form");
        form.addProperty("title", "Example");
        form.addProperty("content", "");
        final JsonArray buttons = new JsonArray();
        for (final String value : text) {
            final JsonObject button = new JsonObject();
            button.addProperty("type", "button");
            button.addProperty("text", value);
            buttons.add(button);
        }
        form.add("elements", buttons);
        return form;
    }

    @Test
    void formRetainsTheHostScreensUnderlyingHudPolicy() {
        for (final boolean renderBelow : List.of(false, true)) {
            final String ui = UI.replace("\"$screen_content\":\"server_form.main_screen_content\"",
                    "\"$screen_content\":\"server_form.main_screen_content\",\"force_render_below\":" + renderBelow);
            final JsonUiProgram program = new JsonUiProgram(List.of(definitions(ui)));
            final JsonObject scene = new ServerFormUi(program).resolveScene(form("tile:Open"));
            assertNotNull(scene);
            assertEquals(renderBelow, scene.get("force_render_below").getAsBoolean());
        }
        assertFalse(new ServerFormUi(List.of(definitions(UI))).resolveScene(form("tile:Open"))
                .get("force_render_below").getAsBoolean());
    }

    @Test
    void repeatedRowsUseRetainedProgramsAndRebuildWithOriginalOrdinals() {
        final String ui = """
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"grid","collection_name":"form_buttons","grid_item_template":"server_form.row"},
                 "row":{"type":"button","$pressed_button_name":"button.form_button_click","controls":[
                   {"caption":{"type":"label","text":"#form_button_text"}},
                   {"decoration":{"type":"label","visible":false,"text":"DECORATION"}}]}}
                """.replace("DECORATION", "x".repeat(8192));
        final String[] labels = new String[160];
        for (int index = 0; index < labels.length; index++) {
            labels[index] = "Response " + index;
        }
        final JsonObject form = form(labels);
        final JsonObject scene = new ServerFormUi(List.of(definitions(ui))).resolve(form);
        assertNotNull(scene);
        // The resolved scene exceeds the wire bound; the frontend receives the form and resolves it from the same sources.
        assertTrue(scene.toString().getBytes(StandardCharsets.UTF_8).length > 1 << 20);
        assertTrue(form.toString().getBytes(StandardCharsets.UTF_8).length < 1 << 20);
        final JsonObject rebuilt = new ServerFormUi(List.of(definitions(ui))).resolve(JsonParser.parseString(form.toString()).getAsJsonObject());
        assertNotNull(rebuilt);
        assertEquals(scene.get("root"), rebuilt.get("root"));
        assertEquals("Response 159", ServerFormUi.presentation(rebuilt).buttons().get(159));
        assertEquals(159, rebuilt.getAsJsonObject("root").getAsJsonArray("children").get(159)
                .getAsJsonObject().get("action").getAsInt());
    }

    @Test
    void indexedButtonsUseTheirParentsDeclaredCollectionInsideAnUnrelatedFactory() {
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"panel","collection_name":"events",
                   "property_bag":{"#collection_length":["entry"]},
                   "factory":{"control_ids":{"entry":"server_form.responses"}}},
                 "responses":{"type":"panel","collection_name":"form_buttons","controls":[
                   {"first@server_form.response":{"collection_index":0}},
                   {"second@server_form.response":{"collection_index":1}}]},
                 "response":{"type":"button","$pressed_button_name":"button.form_button_click","controls":[
                   {"caption":{"type":"label","text":"#form_button_text"}}]}}
                """)));
        final var scene = ui.resolve(form("First response", "Second response"));
        assertNotNull(scene);
        final var buttons = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children");
        for (int index = 0; index < 2; index++) {
            final var button = buttons.get(index).getAsJsonObject();
            assertEquals(index, button.get("action").getAsInt());
            assertEquals(index == 0 ? "First response" : "Second response",
                    button.getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
        }
    }

    @Test
    void aFormClickOutsideTheResponseCollectionCancelsWithoutSelectingTheFirstButton() {
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"panel","controls":[
                   {"close":{"type":"button","$pressed_button_name":"button.form_button_click"}},
                   {"responses":{"type":"grid","collection_name":"form_buttons","grid_item_template":"server_form.row"}}]},
                 "row":{"type":"button","$pressed_button_name":"button.form_button_click"}}
                """)));
        final var scene = ui.resolve(form("First response", "Second response"));
        assertNotNull(scene);
        final var controls = scene.getAsJsonObject("root").getAsJsonArray("children");
        assertEquals(-1, controls.get(0).getAsJsonObject().get("action").getAsInt());
        final var responses = controls.get(1).getAsJsonObject().getAsJsonArray("children");
        assertEquals(0, responses.get(0).getAsJsonObject().get("action").getAsInt());
        assertEquals(1, responses.get(1).getAsJsonObject().get("action").getAsInt());
    }

    @Test
    void factoriesPreserveOriginalIndicesAcrossHiddenRowsAndApplyInheritedVariables() {
        final var scene = new ServerFormUi(List.of(definitions(UI))).resolve(form("tile:One", "unused", "tile:Three"));
        assertNotNull(scene);
        final var cells = scene.getAsJsonObject("root").getAsJsonArray("children");
        assertEquals(3, cells.size());
        assertFalse(cells.get(1).getAsJsonObject().get("visible").getAsBoolean());
        final var first = cells.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        final var third = cells.get(2).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(0, first.get("action").getAsInt());
        assertEquals(2, third.get("action").getAsInt());
        assertEquals("One", first.getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
        assertEquals(80, first.getAsJsonArray("size").get(0).getAsInt());
        assertEquals(3, scene.getAsJsonObject("fallback").getAsJsonArray("buttons").size());
    }

    @Test
    void siblingScopedImageBindingsReadTheirOwnButtonAfterButtonsWithoutImages() {
        // Galaxite's selector names an image panel and its child "image"; the panel reads its own bound texture.
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"grid","collection_name":"form_buttons","grid_item_template":"server_form.tile"},
                 "tile":{"type":"button","$pressed_button_name":"button.form_button_click","controls":[{"image@server_form.tile_image":{}}]},
                 "tile_image":{"type":"panel","bindings":[
                   {"binding_collection_name":"form_buttons","binding_name":"#form_button_texture","binding_name_override":"#texture","binding_type":"collection"},
                   {"binding_type":"view","resolve_sibling_scope":true,"source_control_name":"image","source_property_name":"(not (#texture = ''))","target_property_name":"#visible"}],
                   "controls":[{"image":{"type":"image","bindings":[
                     {"binding_collection_name":"form_buttons","binding_name":"#form_button_texture","binding_name_override":"#texture","binding_type":"collection"},
                     {"binding_collection_name":"form_buttons","binding_name":"#form_button_texture_file_system","binding_name_override":"#texture_file_system","binding_type":"collection"}]}},
                   {"loading":{"type":"panel","bindings":[{"binding_type":"view","resolve_sibling_scope":true,"source_control_name":"image",
                     "source_property_name":"(#texture = 'loading')","target_property_name":"#visible"}]}}]}}
                """)));
        final var form = form("Plain", "Pictured");
        final var image = new JsonObject();
        image.addProperty("type", "url");
        image.addProperty("data", "https://example.invalid/tile.png");
        form.getAsJsonArray("elements").get(1).getAsJsonObject().add("image", image);
        final var scene = ui.resolve(form);
        assertNotNull(scene);
        final var tiles = scene.getAsJsonObject("root").getAsJsonArray("children");
        final var plain = tiles.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        final var pictured = tiles.get(1).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertFalse(plain.get("visible").getAsBoolean());
        assertTrue(pictured.get("visible").getAsBoolean());
        final var picture = pictured.getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals("https://example.invalid/tile.png", picture.get("texture").getAsString());
        assertEquals("url", picture.get("texture_file_system").getAsString());
        assertFalse(pictured.getAsJsonArray("children").get(1).getAsJsonObject().get("visible").getAsBoolean());

        // Native publishes 'loading' until the URL image downloads, and keeps it when the download fails.
        final var pending = ui.resolve(form, url -> false).getAsJsonObject("root").getAsJsonArray("children")
            .get(1).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertFalse(pending.getAsJsonArray("children").get(0).getAsJsonObject().has("texture"));
        assertTrue(pending.getAsJsonArray("children").get(1).getAsJsonObject().get("visible").getAsBoolean());
    }

    @Test
    void iconPanelsShowTheirChildImageLikeVanillaDynamicButtons() {
        // Vanilla server_form.dynamic_button binds no texture on its icon panel; the panel reads its child "image".
        // Hive's Messenger form uses this button, so its URL icons were hidden.
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"grid","collection_name":"form_buttons","grid_item_template":"server_form.row"},
                 "row":{"type":"stack_panel","controls":[
                   {"panel_name":{"type":"panel","bindings":[{"binding_type":"view","source_control_name":"image",
                     "resolve_sibling_scope":true,"source_property_name":"(not (#texture = ''))","target_property_name":"#visible"}],
                     "controls":[{"image":{"type":"image","bindings":[
                       {"binding_name":"#form_button_texture","binding_name_override":"#texture","binding_type":"collection","binding_collection_name":"form_buttons"},
                       {"binding_name":"#form_button_texture_file_system","binding_name_override":"#texture_file_system","binding_type":"collection","binding_collection_name":"form_buttons"}]}}]}},
                   {"form_button":{"type":"button","$pressed_button_name":"button.form_button_click"}}]}}
                """)));
        final var form = form("Pictured", "Plain");
        final var image = new JsonObject();
        image.addProperty("type", "url");
        image.addProperty("data", "https://example.invalid/announcement.png");
        form.getAsJsonArray("elements").get(0).getAsJsonObject().add("image", image);
        final var rows = ui.resolve(form).getAsJsonObject("root").getAsJsonArray("children");
        final var pictured = rows.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        final var plain = rows.get(1).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertTrue(pictured.get("visible").getAsBoolean());
        assertEquals("https://example.invalid/announcement.png",
                pictured.getAsJsonArray("children").get(0).getAsJsonObject().get("texture").getAsString());
        assertFalse(plain.get("visible").getAsBoolean());
    }

    @Test
    void descendantFactoryOverrideSelectsTheAuthoredResponses() {
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"panel","controls":[{"server_form_factory":{"type":"factory",
                   "control_ids":{"long_form":"@server_form.ordinary"}}}]},
                 "ordinary":{"type":"grid","collection_name":"form_buttons","grid_item_template":"server_form.row"},
                 "authored":{"type":"grid","size":[160,100],"grid_dimensions":[2,2],
                   "collection_name":"form_buttons","grid_item_template":"server_form.row"},
                 "row":{"type":"button","size":[80,50],"$pressed_button_name":"button.form_button_click"}}
                """), definitions("""
                {"namespace":"server_form","main_screen_content/server_form_factory":{
                  "control_ids":{"long_form":"@server_form.authored"}}}
                """)));
        final var scene = ui.resolve(form("one", "two", "three"));
        assertNotNull(scene);
        final var factory = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject();
        final var grid = factory.getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(JsonParser.parseString("[160,100]"), grid.get("size"));
        assertEquals(JsonParser.parseString("[2,2]"), grid.get("grid_dimensions"));
        final var rows = grid.getAsJsonArray("children");
        assertEquals(3, rows.size());
        for (int index = 0; index < rows.size(); index++) {
            assertEquals(index, rows.get(index).getAsJsonObject().get("action").getAsInt());
        }
    }

    @Test
    void panelHostedServerFormFactoryReceivesTheFormControlWithOriginalResponseIndices() {
        final var ui = new ServerFormUi(List.of(definitions(BUILT_IN_FORM_FACTORY), definitions(PANEL_HOSTED_FORM_FACTORY)));
        final JsonObject form = form("Heading", "First", "Second");
        form.getAsJsonArray("elements").get(0).getAsJsonObject().addProperty("type", "header");
        final var scene = ui.resolve(form);
        assertNotNull(scene);
        final JsonArray hosts = scene.getAsJsonObject("root").getAsJsonArray("children");
        assertEquals(3, hosts.size());
        final JsonArray authored = hosts.get(1).getAsJsonObject().getAsJsonArray("children");
        assertEquals(1, authored.size());
        final JsonArray rows = authored.get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals(3, rows.size());
        assertEquals("Heading", rows.get(0).getAsJsonObject().get("text").getAsString());
        assertFalse(rows.get(0).getAsJsonObject().has("action"));
        assertEquals(0, rows.get(1).getAsJsonObject().get("action").getAsInt());
        assertEquals(1, rows.get(2).getAsJsonObject().get("action").getAsInt());
        assertEquals(Map.of(0, "First", 1, "Second"), ServerFormUi.presentation(scene).buttons());
        final JsonObject unrelated = hosts.get(2).getAsJsonObject();
        assertTrue(!unrelated.has("children") || unrelated.getAsJsonArray("children").isEmpty());
    }

    @Test
    void bundledCustomFormKeepsItsCloseActionAfterEditing() {
        final var content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"c715131d-d860-47ac-bcca-05a761e68da8","version":[1,0,0],"name":"Form close test"}}
                """);
        content.putString("ui/server_form.json", """
                {"namespace":"server_form","accepted_pack_marker":{"type":"panel"}}
                """);
        final var ui = new ResourcePackStorage(List.of(new ResourcePack(content))).getServerFormUi();
        final JsonObject form = JsonParser.parseString("""
                {"type":"custom_form","title":"Settings","content":[{"type":"input","text":"Name","placeholder":"Empty"}]}
                """).getAsJsonObject();
        for (final String value : List.of("", "edited")) {
            final JsonArray values = new JsonArray();
            values.add(value);
            final JsonObject scene = ui.resolve(form, values, Set.of());
            assertNotNull(scene);
            final JsonObject close = named(scene.getAsJsonObject("root"), "close");
            assertNotNull(close);
            assertTrue(close.get("visible").getAsBoolean());
            assertEquals(-1, close.get("action").getAsInt());
            assertEquals("cancel", close.get("command").getAsString());
        }
    }

    @Test
    void customToggleKeepsItsLabelBesideTheDesktopControl() {
        final var content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"29d7cd71-3d54-45e1-9785-b1914b450e2a","version":[1,0,0],"name":"Desktop form test"}}
                """);
        content.putString("ui/server_form.json", """
                {"namespace":"server_form","accepted_pack_marker":{"type":"panel"}}
                """);
        final var ui = new ResourcePackStorage(List.of(new ResourcePack(content))).getServerFormUi();
        final JsonObject form = JsonParser.parseString("""
                {"type":"custom_form","title":"Settings","content":[{"type":"toggle","text":"Enable option","default":false}]}
                """).getAsJsonObject();
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        final JsonObject row = named(scene.getAsJsonObject("root"), "one_line_layout");
        assertNotNull(row);
        assertNull(named(scene.getAsJsonObject("root"), "two_line_layout"));
        final JsonObject toggle = named(row, "settings_common.option_toggle_control");
        assertNotNull(toggle);
        assertEquals(0, toggle.getAsJsonObject("input").get("index").getAsInt());
        final JsonObject label = named(row, "option_label");
        assertNotNull(label);
        assertEquals("Enable option", label.get("text").getAsString());
        assertEquals(JsonParser.parseString("[34,3]"), label.get("offset"));
    }

    @Test
    void customFormsKeepTheBuiltInFactoryWhenOnlyTheLongFormIsPanelHosted() {
        final var ui = new ServerFormUi(List.of(definitions(BUILT_IN_FORM_FACTORY), definitions(PANEL_HOSTED_FORM_FACTORY)));
        final JsonObject form = JsonParser.parseString("""
                {"type":"custom_form","title":"Settings","content":[{"type":"toggle","text":"Toggle","default":true}]}
                """).getAsJsonObject();
        final var scene = ui.resolve(form);
        assertNotNull(scene);
        final JsonArray hosts = scene.getAsJsonObject("root").getAsJsonArray("children");
        final JsonObject submit = hosts.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals("submit", submit.get("command").getAsString());
        assertTrue(!hosts.get(1).getAsJsonObject().has("children") || hosts.get(1).getAsJsonObject().getAsJsonArray("children").isEmpty());
        assertFalse(scene.has("program"));
    }

    @Test
    void localFactoryIndicesDoNotReplaceTheEnclosingFormResponse() {
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"grid","collection_name":"form_buttons",
                   "grid_item_template":"server_form.decorations"},
                 "decorations":{"type":"collection_panel","collection_name":"local_rows",
                   "property_bag":{"#collection_length":3},"factory":{"control_name":"server_form.button"}},
                 "button":{"type":"button","offset":["#collection_index",0],
                   "$pressed_button_name":"button.form_button_click"}}
                """)));
        final var scene = ui.resolve(form("first", "second"));
        assertNotNull(scene);
        final var rows = scene.getAsJsonObject("root").getAsJsonArray("children");
        assertEquals(2, rows.size());
        for (int row = 0; row < rows.size(); row++) {
            final var buttons = rows.get(row).getAsJsonObject().getAsJsonArray("children");
            assertEquals(3, buttons.size());
            for (int index = 0; index < buttons.size(); index++) {
                final var button = buttons.get(index).getAsJsonObject();
                assertEquals(row, button.get("action").getAsInt());
                assertEquals(index, button.getAsJsonArray("offset").get(0).getAsInt());
            }
        }
    }

    @Test
    void countedControllerRowsBeyondItsDataHaveNoResponseIdentity() {
        final var ui = new ServerFormUi(List.of(definitions("""
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"collection_panel","collection_name":"form_buttons",
                   "property_bag":{"#collection_length":4},"factory":{"control_name":"server_form.button"}},
                 "button":{"type":"button","$pressed_button_name":"button.form_button_click"}}
                """)));
        final var scene = ui.resolve(form("first", "second"));
        assertNotNull(scene);
        final var rows = scene.getAsJsonObject("root").getAsJsonArray("children");
        assertEquals(4, rows.size());
        assertEquals(0, rows.get(0).getAsJsonObject().get("action").getAsInt());
        assertEquals(1, rows.get(1).getAsJsonObject().get("action").getAsInt());
        assertFalse(rows.get(2).getAsJsonObject().has("action"));
        assertFalse(rows.get(3).getAsJsonObject().has("action"));
    }

    @Test
    void packPriorityReplacesTheNamedControlWithoutChangingItsActions() {
        final String upper = """
                {"namespace":"server_form","base_button":{"type":"button","size":[96,32],
                  "controls":[{"caption":{"type":"label","text":"$label"}}]}}
                """;
        final var ui = new ServerFormUi(List.of(definitions(UI), definitions(upper)));
        final var root = ui.resolve(form("tile:One")).getAsJsonObject("root");
        final var button = root.getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(96, button.getAsJsonArray("size").get(0).getAsInt());
        assertEquals(0, button.get("action").getAsInt());
    }

    @Test
    void cyclesMissingBasesAndOversizedCollectionsUseOrdinaryFormFallback() {
        final var recursive = new ServerFormUi(List.of(definitions(UI.replace("server_form.cell", "server_form.main_screen_content"))));
        assertNull(recursive.resolve(form("tile:One")));
        final var missing = new ServerFormUi(List.of(definitions(UI.replace("action@server_form.base_button", "action@missing.base"))));
        assertNull(missing.resolve(form("tile:One")));
        final String[] many = new String[ServerFormUi.MAX_BUTTONS + 1];
        java.util.Arrays.fill(many, "tile:One");
        assertNull(new ServerFormUi(List.of(definitions(UI))).resolve(form(many)));
        assertNull(new ServerFormUi(List.of(definitions(UI))).resolve(form("unused")));
    }

    @Test
    void rejectsOverdeepSceneMetadataBeforeProjectingDialogControls() {
        final JsonObject scene = new JsonObject();
        final JsonObject fallback = new JsonObject();
        fallback.addProperty("title", "Ordinary form");
        fallback.add("buttons", new JsonArray());
        scene.add("fallback", fallback);
        JsonObject root = new JsonObject();
        scene.add("root", root);
        for (int depth = 0; depth < 64; depth++) {
            final JsonObject child = new JsonObject();
            final JsonArray children = new JsonArray();
            children.add(child);
            root.add("children", children);
            root = child;
        }
        assertEquals("Ordinary form", ServerFormUi.presentation(scene).title());
        final JsonArray beyondLimit = new JsonArray();
        beyondLimit.add(new JsonObject());
        root.add("children", beyondLimit);
        assertThrows(IllegalArgumentException.class, () -> ServerFormUi.presentation(scene));
    }

    @Test
    void imageOnlyDialogActionsUseTheOriginalCaptionInsteadOfNarrationKeys() {
        final var scene = JsonParser.parseString("""
                {"root":{"type":"panel","children":[
                  {"type":"label","text":"Navigator"},
                  {"type":"button","action":2,"tts_name":"accessibility.button.tts.title",
                    "children":[{"type":"image","texture":"textures/ui/close"}]},
                  {"type":"button","action":0,"tts_name":"narration.choice",
                    "children":[{"type":"label","text":"Resolved choice"}]},
                  {"type":"button","action":1,"visible":false,"tts_name":"hidden.choice"}]},
                 "fallback":{"title":"selector_Navigator","buttons":[
                   {"text":"Source choice"},{"text":"Hidden choice"},{"text":"Close"}]}}
                """).getAsJsonObject();
        final var presentation = ServerFormUi.presentation(scene);
        assertEquals("Navigator", presentation.title());
        assertEquals(Map.of(0, "Resolved choice", 2, "Close"), presentation.buttons());
    }

    @Test
    void imageOnlyCaptionsTranslateWithoutChangingRawBindingValues() {
        final String images = """
                {"namespace":"server_form",
                 "third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"grid","collection_name":"form_buttons","grid_item_template":"server_form.row"},
                 "row":{"type":"button","$pressed_button_name":"button.form_button_click",
                   "bindings":[{"binding_name":"(#form_button_text = '%probe.choice')","binding_name_override":"#visible"}],
                   "controls":[{"icon":{"type":"image","texture":"textures/ui/close"}}]}}
                """;
        final JsonObject form = form("unused", "%probe.choice");
        final var ui = new ServerFormUi(List.of(definitions(images)), text -> "%probe.choice".equals(text) ? "Translated choice" : text);
        final JsonObject scene = ui.resolve(form);
        assertNotNull(scene);
        assertEquals(Map.of(1, "Translated choice"), ServerFormUi.presentation(scene).buttons());
        assertEquals("%probe.choice", form.getAsJsonArray("elements").get(1).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void javaPresentationUsesResolvedCaptionsAndRetainsSparseResponseIndices() {
        final var scene = new ServerFormUi(List.of(definitions(UI))).resolve(form("tile:One", "unused", "tile:Three"));
        final var presentation = ServerFormUi.presentation(scene);
        assertEquals(Map.of(0, "One", 2, "Three"), presentation.buttons());
        assertThrows(UnsupportedOperationException.class, () -> presentation.buttons().put(1, "hidden"));
        final String ignored = UI.replace("\"bindings\":[", "\"ignored\":true,\"bindings\":[");
        assertNull(new ServerFormUi(List.of(definitions(ignored))).resolve(form("tile:One")));
    }

    @Test
    void exactEnclosingValuesBeatLocalDefaultsIncludingZeroAndFalse() {
        final String defaults = UI.replace("\"$label\":\"(#form_button_text - 'tile:')\"", "\"$label\":0")
                .replace("\"$label|default\":\"unbound\"", "\"$label|default\":17");
        final var scene = new ServerFormUi(List.of(definitions(defaults))).resolve(form("tile:One"));
        assertEquals("0", ServerFormUi.presentation(scene).buttons().get(0));
        final var boolScene = new ServerFormUi(List.of(definitions(defaults.replace("\"$label\":0", "\"$label\":false")))).resolve(form("tile:One"));
        assertEquals("false", ServerFormUi.presentation(boolScene).buttons().get(0));
        final var fallback = new ServerFormUi(List.of(definitions(UI.replace("\"$pressed_button_name\":", "\"$pressed_button_name|default\":")))).resolve(form("tile:One"));
        assertEquals(0, fallback.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject().get("action").getAsInt());
    }

    @Test
    void missingNativeTemplatesOmitOnlyTheirChildAndKeepMappedToggleResponses() {
        final String mapped = UI.replace("\"type\":\"button\"", "\"type\":\"toggle\",\"button_mappings\":[{\"to_button_id\":\"button.form_button_click\"}]")
                .replace("\"$pressed_button_name\":\"button.form_button_click\",", "")
                .replace("\"controls\":[{\"caption\"", "\"controls\":[{\"unused@missing.base\":{}},{\"caption\"");
        final var scene = new ServerFormUi(List.of(definitions(mapped))).resolve(form("tile:One"));
        assertNotNull(scene);
        assertEquals(Map.of(0, "One"), ServerFormUi.presentation(scene).buttons());
        assertEquals("missing.base", scene.getAsJsonArray("missing_templates").get(0).getAsString());
    }

    @Test
    void bindingsOverrideAuthoredVisibilityRatherThanPermanentlyHidingTheControl() {
        final String initiallyHidden = UI.replace("\"cell\":{\"type\":\"panel\"", "\"cell\":{\"type\":\"panel\",\"visible\":false");
        final var scene = new ServerFormUi(List.of(definitions(initiallyHidden))).resolve(form("tile:One"));
        assertEquals(Map.of(0, "One"), ServerFormUi.presentation(scene).buttons());
    }

    @Test
    void collectionBindingsReadEngineDataAfterPropertyBagDefaultsAndResolveAnimationVariables() {
        final String bound = UI.replace("\"bindings\":[", "\"property_bag\":{\"#form_button_text\":\"\"},\"bindings\":[{\"binding_type\":\"collection\",\"binding_name\":\"#form_button_text\"},")
                .replace("\"base_button\":{", "\"fade\":{\"anim_type\":\"alpha\",\"from\":0,\"to\":1,\"duration\":\"$duration\"},\"base_button\":{\"$duration|default\":0.16,\"anims\":[\"@server_form.fade\"],");
        final var scene = new ServerFormUi(List.of(definitions(bound))).resolve(form("tile:One"));
        assertNotNull(scene);
        assertEquals(Map.of(0, "One"), ServerFormUi.presentation(scene).buttons());
        final var button = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        final var track = button.getAsJsonObject("animation_program").getAsJsonArray("tracks").get(0).getAsJsonObject();
        assertEquals(0.16F, track.get("duration").getAsFloat());
        assertEquals(1, track.get("to").getAsInt());
    }

    @Test
    void resolvesPropertyAnimationRootsWithoutDuplicatingExplicitAnimationLists() {
        final String animated = UI.replace("\"size\":[80,40],", "").replace("\"base_button\":{", """
                "move":{"anim_type":"offset","from":[0,"100%y"],"to":[5,"-25%y"],"duration":1},
                "grow":{"anim_type":"size","from":[20,20],"to":["100%",40],"duration":2},
                "paint":{"anim_type":"color","from":"$rgba","to":[1,0,1,0.5],"duration":2},
                "scroll":{"anim_type":"uv","from":[0,0],"to":[0,256],"duration":4},
                "base_button":{"$rgba":[0.1,0.2,0.3,1],"offset":"@move","size":"@grow","color":"@paint","uv":"@scroll","anims":["@move","@grow","@paint","@scroll"],
                """);
        final var scene = new ServerFormUi(List.of(definitions(animated))).resolve(form("tile:One"));
        assertNotNull(scene);
        final var button = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject();
        final var program = button.getAsJsonObject("animation_program");
        assertEquals(4, program.getAsJsonArray("roots").size());
        assertEquals(4, program.getAsJsonArray("tracks").size());
        assertEquals(0.3F, program.getAsJsonArray("tracks").get(2).getAsJsonObject().getAsJsonArray("from").get(2).getAsFloat());
        assertFalse(button.has("color"));
        assertFalse(button.has("uv"));
        assertEquals(256, program.getAsJsonArray("tracks").get(3).getAsJsonObject().getAsJsonArray("to").get(1).getAsInt());
        assertEquals(20, program.getAsJsonArray("tracks").get(1).getAsJsonObject().getAsJsonArray("from").get(0).getAsInt());
        assertFalse(button.has("offset"));
        assertFalse(button.has("size"));
    }

    @Test
    void resolvesRelativeAnimationSuccessorsAndCyclesWithoutDuplicatingTracks() {
        final String animated = UI.replace("\"base_button\":{", """
                "fade":{"anim_type":"alpha","from":1,"to":0,"duration":1,"next":"@hold"},
                "hold":{"anim_type":"wait","duration":2,"next":"@server_form.fade"},
                "base_button":{"alpha":"@fade","anims":["@hold"],
                """);
        final var scene = new ServerFormUi(List.of(definitions(animated))).resolve(form("tile:One"));
        assertNotNull(scene);
        final var button = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject();
        final var program = button.getAsJsonObject("animation_program");
        assertEquals(2, program.getAsJsonArray("tracks").size());
        assertEquals(0, program.getAsJsonArray("roots").get(0).getAsInt());
        assertEquals(1, program.getAsJsonArray("roots").get(1).getAsInt());
        assertEquals(1, program.getAsJsonArray("tracks").get(0).getAsJsonObject().get("next_index").getAsInt());
        assertEquals(0, program.getAsJsonArray("tracks").get(1).getAsJsonObject().get("next_index").getAsInt());
    }

    @Test
    void variableControlCollectionsSelectTheirOwnEngineIndicesAndIgnoreAbsentEntries() {
        final String indexed = """
                {"namespace":"server_form","main_screen_content":{"type":"panel",
                   "$rows":[{"last@server_form.row":{"$index":2}},
                            {"missing@server_form.row":{"$index":7}},
                            {"first@server_form.row":{"$index":0}}],"controls":"$rows"},
                 "row":{"type":"panel","collection_index":"$index","visible":false,
                   "bindings":[{"binding_type":"view","source_property_name":"(not (#form_button_text = ''))","target_property_name":"#visible"}],
                   "controls":[{"button":{"type":"button","$pressed_button_name":"button.form_button_click",
                     "controls":[{"label":{"type":"label","text":"#form_button_text"}}]}}]}}
                """;
        final var scene = new ServerFormUi(List.of(definitions(indexed))).resolve(form("First", "Unused", "Last"));
        assertNotNull(scene);
        assertEquals(Map.of(2, "Last", 0, "First"), ServerFormUi.presentation(scene).buttons());
        final var rows = scene.getAsJsonObject("root").getAsJsonArray("children");
        assertFalse(rows.get(1).getAsJsonObject().get("visible").getAsBoolean());
        assertEquals(2, rows.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject().get("action").getAsInt());
    }

    @Test
    void textureMetadataUsesPackPriorityAndMalformedMetadataFallsBackWithoutFailingTheForm() throws Exception {
        final String textured = UI.replace("\"type\":\"button\"", "\"type\":\"button\",\"texture\":\"textures/ui/card\"");
        final Map<String, byte[]> base = new HashMap<>(definitions(textured));
        final var pixels = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "png", pixels));
        final byte[] png = pixels.toByteArray();
        base.put("textures/ui/card.png", png);
        base.put("textures/ui/card.json", "{\"nineslice_size\":2,\"base_size\":[32,32]}".getBytes(StandardCharsets.UTF_8));
        final Map<String, byte[]> override = Map.of("textures/ui/card.json", "{\"nineslice_size\":4}".getBytes(StandardCharsets.UTF_8));
        final var program = new JsonUiProgram(List.of(base, override));
        final var ui = new ServerFormUi(program);
        final var button = ui.resolve(form("tile:One")).getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(4, button.get("nineslice_size").getAsInt());
        assertEquals(JsonUiProgram.textureId("textures/ui/card"), button.get("texture").getAsString());
        assertArrayEquals(png, program.textures().get("textures/ui/card.png"));
        final var malformedProgram = new JsonUiProgram(List.of(base, Map.of("textures/ui/card.json",
                "{\"nineslice_size\":3.\n\"base_size\":[7,7]}".getBytes(StandardCharsets.UTF_8))));
        final var retained = new ServerFormUi(malformedProgram).resolve(form("tile:One"));
        assertNotNull(retained);
        final var plainButton = retained.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(JsonUiProgram.textureId("textures/ui/card"), plainButton.get("texture").getAsString());
        assertFalse(plainButton.has("nineslice_size"));
        assertFalse(plainButton.has("base_size"));
        assertArrayEquals(png, malformedProgram.textures().get("textures/ui/card.png"));
        assertEquals(Map.of(0, "One"), ServerFormUi.presentation(retained).buttons());
    }

    @Test
    void tildeNamedTexturesRetainTheirPixelsAndMetadata() throws Exception {
        final var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xA0123456);
        final var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", bytes);
        final var files = new HashMap<>(definitions(UI.replace("\"type\":\"button\"",
                "\"type\":\"button\",\"texture\":\"textures/ui/~border\"")));
        files.put("textures/ui/~border.png", bytes.toByteArray());
        files.put("textures/ui/~border.json", "{\"nineslice_size\":2}".getBytes(StandardCharsets.UTF_8));
        final var program = new JsonUiProgram(List.of(files));
        final var scene = new ServerFormUi(program).resolve(form("tile:One"));
        assertNotNull(scene);
        final var button = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(2, button.get("nineslice_size").getAsInt());
        final var decoded = ImageIO.read(new ByteArrayInputStream(program.textures().get("textures/ui/~border.png")));
        assertEquals(image.getRGB(0, 0), decoded.getRGB(0, 0));
    }

    @Test
    void decodedFormsPreserveLegacyPrecedenceAndSparseResponseIndices() {
        final var ui = new ServerFormUi(List.of(definitions(UI)));
        final JsonObject legacy = form("tile:One", "unused", "tile:Three");
        legacy.add("buttons", legacy.remove("elements"));
        final JsonObject both = legacy.deepCopy();
        both.add("elements", form("tile:Other").getAsJsonArray("elements"));
        for (final JsonObject input : List.of(legacy, both)) {
            final var scene = ui.resolve(canonicalForm(input));
            assertNotNull(scene);
            assertEquals(Map.of(0, "One", 2, "Three"), ServerFormUi.presentation(scene).buttons());
        }

        final JsonObject nullLegacy = form("tile:Modern", "unused", "tile:Last");
        nullLegacy.add("buttons", JsonNull.INSTANCE);
        assertEquals(Map.of(0, "Modern", 2, "Last"), ServerFormUi.presentation(ui.resolve(canonicalForm(nullLegacy))).buttons());
        final JsonObject emptyLegacy = both.deepCopy();
        emptyLegacy.add("buttons", new JsonArray());
        final JsonObject empty = canonicalForm(emptyLegacy);
        assertTrue(empty.getAsJsonArray("elements").isEmpty());
        assertNull(ui.resolve(empty));

        final JsonObject unsupported = canonicalForm(legacy);
        unsupported.getAsJsonArray("elements").get(1).getAsJsonObject().addProperty("type", "unsupported");
        assertNull(ui.resolve(unsupported));
    }

    private static JsonObject canonicalForm(final JsonObject input) {
        final var decoded = net.lenni0451.mcstructs_bedrock.forms.serializer.FormSerializer.deserialize(input.toString());
        return JsonParser.parseString(net.lenni0451.mcstructs_bedrock.forms.serializer.FormSerializer.serialize(decoded)).getAsJsonObject();
    }

    @Test
    void boundHttpsImagesKeepTheirFileSystemWhileInvalidUrlsUseOrdinaryControls() {
        final String images = """
                {"namespace":"server_form","base_button":{"type":"button",
                 "controls":[{"image":{"type":"image","texture":"#form_button_texture",
                  "bindings":[{"binding_name":"#form_button_texture_file_system",
                   "binding_name_override":"#texture_file_system"}]}}]}}
                """;
        final JsonObject form = form("tile:One");
        final JsonObject image = new JsonObject();
        image.addProperty("type", "url");
        image.addProperty("data", "https://example.invalid/one.png");
        form.getAsJsonArray("elements").get(0).getAsJsonObject().add("image", image);
        final var ui = new ServerFormUi(List.of(definitions(UI), definitions(images)));
        final var scene = ui.resolve(form);
        assertNotNull(scene);
        final var node = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals("url", node.get("texture_file_system").getAsString());
        assertEquals(image.get("data"), node.get("texture"));
        image.addProperty("data", "file:///private/one.png");
        assertNull(ui.resolve(form));
    }

    @Test
    void typedFactoriesRetainProseRowsAndMapCollectionPositionsToButtonOrdinals() {
        final String typed = """
                {"namespace":"server_form",
                 "main_screen_content":{"type":"stack_panel","collection_name":"form_buttons",
                  "bindings":[{"binding_name":"#form_button_contents","binding_name_override":"#collection_length"}],
                  "factory":{"name":"buttons","control_ids":{"button":"server_form.action","header":"server_form.prose", "divider":"server_form.rule"}}},
                 "action":{"type":"button","$pressed_button_name":"button.form_button_click",
                  "controls":[{"caption":{"type":"label","text":"#form_button_text"}}]},
                 "prose":{"type":"label","text":"#form_button_text"},"rule":{"type":"panel","size":[100,1]}}
                """;
        final JsonObject form = form("Heading", "First", "", "Second");
        final JsonArray elements = form.getAsJsonArray("elements");
        elements.get(0).getAsJsonObject().addProperty("type", "header");
        elements.get(2).getAsJsonObject().addProperty("type", "divider");
        final JsonObject scene = new ServerFormUi(List.of(definitions(typed))).resolve(form);
        assertNotNull(scene);
        final JsonObject root = scene.getAsJsonObject("root");
        assertEquals(4, root.get("collection_length").getAsInt());
        final JsonArray children = root.getAsJsonArray("children");
        assertEquals(4, children.size());
        assertFalse(children.get(0).getAsJsonObject().has("action"));
        assertEquals(0, children.get(1).getAsJsonObject().get("action").getAsInt());
        assertFalse(children.get(2).getAsJsonObject().has("action"));
        assertEquals(1, children.get(3).getAsJsonObject().get("action").getAsInt());
        assertEquals(java.util.Set.of(0, 1), ServerFormUi.presentation(scene).buttons().keySet());
        assertEquals(2, scene.getAsJsonObject("fallback").getAsJsonArray("buttons").size());
    }

    @Test
    void hoverTextBindingsPreserveFormattingAndAuthoredWidth() {
        final String hover = """
                {"namespace":"server_form","base_button":{"type":"button",
                 "controls":[{"tooltip":{"type":"custom","renderer":"hover_text_renderer",
                  "hover_text_max_width":160,"localize":false,
                  "bindings":[{"binding_name":"(#form_button_text - 'tile:')","binding_name_override":"#hover_text"}]}}]}}
                """;
        final var scene = new ServerFormUi(List.of(definitions(UI), definitions(hover))).resolve(form("tile:§eDetails"));
        assertNotNull(scene);
        final JsonObject tooltip = scene.getAsJsonObject("root").getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals("§eDetails", tooltip.get("hover_text").getAsString());
        assertNotNull(tooltip.get("hover_text_component"));
        assertEquals(160, tooltip.get("hover_text_max_width").getAsInt());
        assertFalse(tooltip.has("action"));
        assertEquals(java.util.Set.of(0), ServerFormUi.presentation(scene).buttons().keySet());
    }

    private static String searchForm(final boolean editBox, final boolean secondEditBox) {
        final String box = """
                {"%s":{"type":"edit_box","max_length":40,"text_edit_box_grid_collection_name":"custom_form",
                  "place_holder_control":"hint","controls":[{"hint":{"type":"label","text":"search..."}}]}},
                """;
        return """
                {"namespace":"server_form","third_party_server_screen":{"$screen_content":"server_form.main_screen_content"},
                 "main_screen_content":{"type":"stack_panel","controls":[%s%s
                   {"submit":{"type":"button","$pressed_button_name":"button.submit_custom_form",
                     "bindings":[{"binding_name":"#submit_button_visible","binding_name_override":"#visible"}]}},
                   {"rows":{"type":"grid","grid_dimensions":[1,2],"factory":{"control_name":"server_form.row"}}}]},
                 "row":{"type":"button","$pressed_button_name":"button.form_button_click"}}
                """.formatted(editBox ? box.formatted("search") : "", secondEditBox ? box.formatted("other") : "");
    }

    private static JsonObject named(final JsonObject node, final String name) {
        if (name.equals(JsonUiProgram.string(node, "name"))) {
            return node;
        }
        if (node.has("children")) {
            for (final JsonElement child : node.getAsJsonArray("children")) {
                final JsonObject found = named(child.getAsJsonObject(), name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    void actionFormSearchBoxSubmitsItsTextWhileRowsKeepButtonOrdinals() {
        final var scene = new ServerFormUi(List.of(definitions(searchForm(true, false)))).resolve(form("One", "Two"));
        assertNotNull(scene);
        assertEquals(JsonParser.parseString("[{\"index\":0,\"max_length\":40,\"placeholder\":\"search...\"}]"), scene.get("text_inputs"));
        assertEquals(List.of(40), ServerFormUi.actionTextLimits(scene));
        final JsonObject root = scene.getAsJsonObject("root");
        assertEquals(JsonParser.parseString("{\"index\":0,\"type\":\"input\"}"), named(root, "search").get("input"));
        final JsonObject submit = named(root, "submit");
        assertEquals("submit", submit.get("command").getAsString());
        assertTrue(submit.get("visible").getAsBoolean());
        assertFalse(submit.has("action"));
        final JsonObject rows = named(root, "rows");
        final JsonArray cells = rows.getAsJsonArray("children");
        assertEquals(0, cells.get(0).getAsJsonObject().get("action").getAsInt());
        assertEquals(1, cells.get(1).getAsJsonObject().get("action").getAsInt());
    }

    @Test
    void actionFormSubmitControlStaysInertWithoutOneUnambiguousTextValue() {
        for (final boolean duplicate : List.of(false, true)) {
            final var scene = new ServerFormUi(List.of(definitions(searchForm(duplicate, duplicate)))).resolve(form("One"));
            assertNotNull(scene);
            assertFalse(scene.has("text_inputs"));
            assertEquals(List.of(), ServerFormUi.actionTextLimits(scene));
            final JsonObject root = scene.getAsJsonObject("root");
            assertFalse(named(root, "submit").has("command"));
            if (duplicate) {
                assertFalse(named(root, "search").has("input"));
                assertFalse(named(root, "other").has("input"));
            }
        }
    }

}
