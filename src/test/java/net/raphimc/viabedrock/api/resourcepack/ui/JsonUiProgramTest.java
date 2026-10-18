/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import net.raphimc.viabedrock.api.resourcepack.BedrockResourcePackPayloads;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JsonUiProgramTest {

    private static final String UI = """
            {"namespace":"example","root":{"type":"panel","controls":[
              {"first":{"type":"grid","collection_name":"first","grid_item_template":"example.row","bindings":[
                {"binding_type":"collection_details","binding_collection_name":"first","binding_name":"#total","binding_name_override":"#maximum_grid_items"}]}},
              {"second":{"type":"grid","collection_name":"second","grid_item_template":"example.row"}},
              {"missing@example.absent":{}},
              {"sibling":{"type":"label","text":"Still here"}}]},
             "row":{"type":"panel","controls":[
              {"caption":{"type":"label","bindings":[{"binding_type":"collection","binding_name":"#caption","binding_name_override":"#text"}]}},
              {"options":{"type":"grid","collection_name":"options","grid_item_template":"example.option"}},
              {"cross":{"type":"label","collection_name":"second","collection_index":0,"text":"#caption"}}]},
             "option":{"type":"label","collection_index":"#collection_index","bindings":[
              {"binding_collection_name":"options","binding_name":"#caption","binding_name_override":"#text"},
              {"binding_type":"collection_details","binding_collection_name":"first","binding_name":"#total","binding_name_override":"#maximum_grid_items"}]}}
            """;

    @Test
    void backupFontTypeReplacesAnUnavailablePrimaryFamily() {
        final var ui = program("""
                {"namespace":"backup","root":{"type":"panel","controls":[
                  {"missing":{"type":"label","text":"ASCII","font_type":"MissingFace","backup_font_type":"unicode"}},
                  {"default_primary":{"type":"label","text":"ASCII","font_type":"default","backup_font_type":"unicode"}},
                  {"unknown":{"type":"label","text":"ASCII","font_type":"MissingFace","backup_font_type":"MissingBackup"}}]}}
                """);
        final var labels = ui.resolve("backup.root", new Bindings()).root().getAsJsonArray("children");
        assertEquals("viabedrock:unicode", labels.get(0).getAsJsonObject().get("font").getAsString());
        assertFalse(labels.get(1).getAsJsonObject().has("font"));
        assertFalse(labels.get(2).getAsJsonObject().has("font"));
    }

    @Test
    void sliderStepFactoryExpandsEachStepVariantOnceAtTheSliderCenter() {
        // CubeCraft's three-option settings sliders show a step mark at the middle of the track natively.
        final var program = new JsonUiProgram(List.of(Map.of("ui/ui_common.json", """
                {"namespace":"common",
                 "slider_step":{"type":"image","texture":"textures/ui/slider_step_background","size":[2,6],"offset":"$step_offset"},
                 "slider_step_progress@common.slider_step":{"texture":"textures/ui/slider_step_progress"},
                 "slider":{"type":"slider","size":[100,10],"slider_steps":3,
                   "factory":{"name":"slider_step_factory","control_ids":{"slider_step":"@common.slider_step",
                     "slider_step_progress":"@common.slider_step_progress"}}}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var children = program.resolve("common.slider", new Bindings()).root().getAsJsonArray("children");
        assertEquals(2, children.size());
        assertEquals("slider_step", children.get(0).getAsJsonObject().get("slider_step_variant").getAsString());
        assertEquals("slider_step_progress", children.get(1).getAsJsonObject().get("slider_step_variant").getAsString());
        for (final JsonElement child : children) {
            assertEquals(0, child.getAsJsonObject().getAsJsonArray("offset").get(0).getAsInt());
        }
    }

    @Test
    void relativeArrayModificationsPlaceControlsAroundTheirTarget() {
        // Mineville inserts after hotbar_grid_frame in its HUD and replaces the pause screen's quit button.
        final var program = new JsonUiProgram(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root":{"type":"panel","controls":[{"a":{"type":"panel"}},{"b":{"type":"panel"}},{"c":{"type":"panel"}}]}}
                """.getBytes(StandardCharsets.UTF_8)), List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root":{"modifications":[
                  {"array_name":"controls","operation":"insert_after","control_name":"b","value":[{"x":{"type":"panel"}}]},
                  {"array_name":"controls","operation":"insert_before","control_name":"a","value":[{"w":{"type":"panel"}}]},
                  {"array_name":"controls","operation":"replace","control_name":"c","value":{"z":{"type":"panel"}}},
                  {"array_name":"controls","operation":"insert_after","control_name":"missing","value":[{"y":{"type":"panel"}}]}]}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var names = new ArrayList<String>();
        program.resolve("hud.root", new Bindings()).root().getAsJsonArray("children")
                .forEach(child -> names.add(child.getAsJsonObject().get("name").getAsString()));
        assertEquals(List.of("w", "a", "b", "x", "z"), names);
    }

    @Test
    void anAcceptedHudThatIgnoresTheSidebarHidesTheNativeOne() {
        // Mineville ignores root_panel/sidebar and draws the Earth sidebar rows in its own panels; native shows none.
        final var nativeFiles = Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root_panel":{"type":"panel","controls":[{"sidebar":{"type":"panel"}}]}}
                """.getBytes(StandardCharsets.UTF_8));
        final var accepted = Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root_panel/sidebar":{"ignored":true}}
                """.getBytes(StandardCharsets.UTF_8));
        assertTrue(new JsonUiProgram(nativeFiles, List.of(accepted)).ignores("hud.root_panel/sidebar"));
        assertFalse(new JsonUiProgram(nativeFiles, List.of()).ignores("hud.root_panel/sidebar"));
    }

    @Test
    void acceptedPackLoadsAfterLargeNativeDefinitions() {
        // CubeCraft's UI pack added about 2,000 definitions to native's 6,500; its later files were dropped.
        final StringBuilder nativeUi = new StringBuilder("{\"namespace\":\"native\"");
        for (int index = 0; index < JsonUiProgram.MAX_NODES; index++) {
            nativeUi.append(",\"control_").append(index).append("\":{\"type\":\"panel\"}");
        }
        final var program = new JsonUiProgram(Map.of("ui/native.json", nativeUi.append('}').toString().getBytes(StandardCharsets.UTF_8)),
                List.of(Map.of("ui/profile.json", """
                        {"namespace":"profile","main_panel":{"type":"panel"}}
                        """.getBytes(StandardCharsets.UTF_8))));
        assertTrue(program.defines("native.control_8191"));
        assertTrue(program.defines("profile.main_panel"));
    }

    @Test
    void hiddenToggleStateRetainsItsCaptionForFrontendSelectionAndLayout() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"toggle","checked_control":"on","unchecked_control":"off",
                  "controls":[{"off":{"type":"image","size":[30,16]}},
                    {"on":{"type":"panel","visible":false,"size":[30,16],
                      "controls":[{"caption":{"type":"label","text":"Selected"}}]}}]}}
                """);
        final JsonObject root = ui.resolve("example.root", new Bindings()).root();
        final JsonObject selected = root.getAsJsonArray("children").get(1).getAsJsonObject();
        assertFalse(selected.get("visible").getAsBoolean());
        final JsonObject caption = selected.getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals("Selected", caption.get("text").getAsString());
        assertTrue(caption.get("visible_when_active").getAsBoolean());
        assertFalse(caption.get("visible").getAsBoolean());
    }

    @Test
    void reusedUiResourcesKeepEachAcceptedStacksTranslations() {
        final byte[] image = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Wl6N1sAAAAASUVORK5CYII=");
        for (final String caption : List.of("First server", "Second server", "First server")) {
            final var content = new InMemoryContent();
            content.putString("manifest.json", """
                    {"format_version":2,"header":{"uuid":"5ac628cf-8151-4269-9f14-048830a02d8a","version":[1,0,0],"name":"cache"}}
                    """);
            content.putString("ui/_ui_defs.json", "{\"ui_defs\":[\"ui/cache.json\"]}");
            content.putString("ui/cache.json", "{\"namespace\":\"cache\",\"root\":{\"type\":\"label\",\"text\":\"cache.caption\"}}");
            content.putString("texts/en_US.lang", "cache.caption=" + caption + "\n");
            content.put("textures/ui/cache_icon.png", image);
            final var program = new ResourcePackStorage(List.of(new ResourcePack(content))).getJsonUiProgram();
            assertEquals(caption, program.resolve("cache.root", new Bindings()).root().get("text").getAsString());
            program.textures().get("textures/ui/cache_icon.png")[0] = 0;
            assertArrayEquals(image, program.textures().get("textures/ui/cache_icon.png"));
        }
    }

    @Test
    void packFileModificationsEditOwnArraysBeforeInheritanceAndSurviveTransport() throws Exception {
        final String lower = """
                {"namespace":"boundary","parent":{"type":"panel","controls":[
                  {"inherited":{"type":"label","text":"INHERITED"}}]},
                 "a@boundary.parent":{},
                 "c@boundary.parent":{"controls":[{"inherited":{"type":"label","text":"INHERITED"}}]}}
                """;
        final String upper = """
                {"namespace":"boundary",
                 "a@boundary.parent":{"modifications":[{"array_name":"controls","operation":"insert_back",
                   "value":{"added":{"type":"label","text":"ADDED"}}}]},
                 "b@boundary.parent":{"modifications":[{"array_name":"controls","operation":"insert_back",
                   "value":{"added":{"type":"label","text":"ADDED"}}}]},
                 "c@boundary.parent":{"modifications":[{"array_name":"controls","operation":"insert_back",
                   "value":{"added":{"type":"label","text":"ADDED"}}}]},
                 "cross@boundary.parent":{"alpha":0.25,"modifications":[{"array_name":"controls","operation":"insert_back",
                   "value":{"added":{"type":"label","text":"ADDED"}}}]},
                 "root":{"type":"panel","controls":[{"a@boundary.a":{}},{"b@boundary.b":{}},
                   {"c@boundary.c":{}},{"cross@boundary.cross":{}}]}}
                """;
        final Map<String, byte[]> lowerFiles = Map.of("ui/boundary.json", lower.getBytes(StandardCharsets.UTF_8));
        final Map<String, byte[]> upperFiles = new LinkedHashMap<>();
        upperFiles.put("ui/boundary_cross.json", """
                {"namespace":"boundary","cross@boundary.parent":{"alpha":0.75}}
                """.getBytes(StandardCharsets.UTF_8));
        upperFiles.put("ui/boundary.json", upper.getBytes(StandardCharsets.UTF_8));
        final var packs = new ArrayList<ResourcePack>();
        for (final var layer : List.of(lowerFiles, upperFiles)) {
            final var content = new InMemoryContent();
            layer.forEach(content::put);
            content.putString("manifest.json", """
                    {"format_version":2,"header":{"uuid":"%s","version":[1,0,0],"name":"boundary"}}
                    """.formatted(packs.isEmpty() ? "5ac628cf-8151-4269-9f14-048830a02d8a" : "1a5b2fae-57de-41ea-a684-50166ece538b"));
            content.putString("ui/_ui_defs.json", "{\"ui_defs\":[\"ui/boundary_cross.json\",\"ui/boundary.json\"]}");
            packs.add(new ResourcePack(content));
        }
        final var storage = new ResourcePackStorage(packs.reversed());
        final var exported = BedrockResourcePackPayloads.export(storage.getBaseGameVersion().toString(),
                storage.getPackStackBottomToTop(), storage::isServerPack);
        final var index = exported.getJson("pack.mcmeta").getAsJsonObject(BedrockResourcePackPayloads.METADATA_SECTION);
        final var accepted = BedrockResourcePackPayloads.prepare(index,
                sha -> new ByteArrayInputStream(exported.get(BedrockResourcePackPayloads.PAYLOAD_DIRECTORY + sha + ".mcpack")));
        final var frontend = NativeUiContext.program(BedrockResourcePackPayloads.decode(accepted));
        for (final var program : List.of(new JsonUiProgram(List.of(lowerFiles, upperFiles)), storage.getJsonUiProgram(), frontend)) {
            final var children = program.resolve("boundary.root", new Bindings()).root().getAsJsonArray("children");
            final var labels = children.asList().stream().map(JsonElement::getAsJsonObject)
                    .map(panel -> panel.getAsJsonArray("children").asList().stream().map(JsonElement::getAsJsonObject)
                            .map(label -> label.get("text").getAsString()).toList()).toList();
            assertEquals(List.of(List.of("ADDED"), List.of("INHERITED"), List.of("INHERITED", "ADDED"), List.of("INHERITED")), labels);
            assertEquals(0.25, children.get(3).getAsJsonObject().get("alpha").getAsDouble());
        }
    }

    private static JsonUiProgram program(final String definition) {
        return new JsonUiProgram(List.of(Map.of("ui/example.json", definition.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void namespaceLessOverrideUsesTheSameFilesLowerNamespace() {
        final var nativeFiles = Map.of("ui/example.json", """
                {"namespace":"example","root":{"type":"label","text":"Original"}}
                """.getBytes(StandardCharsets.UTF_8));
        final var override = Map.of("ui/example.json", """
                {"root":{"text":"Server caption"}}
                """.getBytes(StandardCharsets.UTF_8));
        final var ui = new JsonUiProgram(nativeFiles, List.of(override));
        assertTrue(ui.customizes("ui/example.json"));
        assertEquals("Server caption", ui.resolve("example.root", new Bindings()).root().get("text").getAsString());
        final var unrelated = new JsonUiProgram(nativeFiles, List.of(Map.of("ui/unknown.json", override.get("ui/example.json"))));
        assertEquals("Original", unrelated.resolve("example.root", new Bindings()).root().get("text").getAsString());
        assertFalse(unrelated.customizes("ui/unknown.json"));
    }

    @Test
    void variableFactoryTemplatesKeepAuthoredEventsUntilControllerUpdates() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","collection_name":"events",
                  "$templates":{"caption":"example.caption"},
                  "property_bag":{"#collection_length":["caption"]},
                  "factory":{"control_ids":"$templates"},
                  "bindings":[{"binding_name":"#unavailable_controller","binding_name_override":"#collection_length"}]},
                 "caption":{"type":"label","text":"Authored menu"}}
                """);
        final var bindings = new Bindings();
        final var children = ui.resolve("example.root", bindings).root().getAsJsonArray("children");
        assertEquals(1, children.size());
        assertEquals("Authored menu", children.get(0).getAsJsonObject().get("text").getAsString());
        bindings.globals.put("#unavailable_controller", JsonParser.parseString("[]"));
        assertTrue(ui.resolve("example.root", bindings).root().getAsJsonArray("children").isEmpty());
    }

    @Test
    void propertyBagFieldsKeepNativePropertyNamesWhileBindingsStillUpdateValues() {
        final var authored = JsonParser.parseString("""
                {"#property_field":"#item_name","#indirect":"$name_key","#quantity":"($count + 1)","#caption":"#initial"}
                """).getAsJsonObject();
        for (final String bag : List.of(authored.toString(), "\"$bag\"")) {
            final var ui = program("""
                    {"namespace":"example","root":{"type":"edit_box","text_box_name":"$name_key","property_bag":%s,
                     "bindings":[{"binding_type":"view","source_property_name":"#desired_caption","target_property_name":"#caption"}]}}
                    """.formatted(bag));
            final var bindings = new Bindings();
            bindings.globals.put("$bag", authored);
            bindings.globals.put("$name_key", new JsonPrimitive("#item_name"));
            bindings.globals.put("$count", new JsonPrimitive(2));
            bindings.globals.put("#item_name", new JsonPrimitive("Inventory label"));
            bindings.globals.put("#desired_caption", new JsonPrimitive("First caption"));
            final var scene = ui.resolve("example.root", bindings);
            final var properties = scene.root().getAsJsonObject("property_bag");
            assertEquals(new JsonPrimitive("#item_name"), properties.get("#property_field"));
            assertEquals(new JsonPrimitive("#item_name"), properties.get("#indirect"));
            assertEquals(3, properties.get("#quantity").getAsInt());
            assertEquals("First caption", properties.get("#caption").getAsString());
            assertEquals("#item_name", scene.root().get("text_box_name").getAsString());
            final var replay = ui;
            assertEquals(scene.root(), replay.resolve("example.root", bindings).root());
            bindings.globals.put("#desired_caption", new JsonPrimitive("Updated caption"));
            final var updated = replay.resolve("example.root", bindings).root().getAsJsonObject("property_bag");
            assertEquals("#item_name", updated.get("#property_field").getAsString());
            assertEquals("Updated caption", updated.get("#caption").getAsString());
        }
    }

    @Test
    void collectionDetailsPopulateLocalEventBagsWithoutBindingNames() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","bindings":[
                  {"binding_type":"collection_details","binding_collection_name":"first"},
                  {"binding_type":"collection_details"}],"controls":[
                  {"grid":{"type":"grid","collection_name":"first","grid_item_template":"example.row"}}]},
                 "row":{"type":"button","property_bag":{"#collection_name":"authored","#collection_index":99},"bindings":[
                  {"binding_type":"collection_details","binding_collection_name":"first"},
                  {"binding_type":"collection_details","binding_collection_name":"second","binding_collection_prefix":"other"},
                  {"binding_type":"collection_details","binding_collection_prefix":"source"}],"controls":[
                  {"plain":{"type":"button"}}]}}
                """);
        final var bindings = new Bindings();
        final var scene = ui.resolve("example.root", bindings);
        final var rootBag = scene.root().getAsJsonObject("property_bag");
        assertEquals("first", rootBag.get("#collection_name").getAsString());
        assertEquals(0, rootBag.get("#collection_index").getAsInt());
        assertTrue(rootBag.get("#collections").isJsonNull());
        final var rows = scene.root().getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals(2, rows.size());
        for (int index = 0; index < rows.size(); index++) {
            final var row = rows.get(index).getAsJsonObject();
            final var bag = row.getAsJsonObject("property_bag");
            assertEquals("first", bag.get("#collection_name").getAsString());
            assertEquals(index, bag.get("#collection_index").getAsInt());
            assertEquals("second", bag.get("#other_collection_name").getAsString());
            assertEquals(0, bag.get("#other_collection_index").getAsInt());
            assertEquals(JsonParser.parseString("{\"source_first\":" + index + "}"), bag.get("#source_collections"));
            assertFalse(row.getAsJsonArray("children").get(0).getAsJsonObject().has("property_bag"));
        }
        final var imported = ui;
        assertEquals(scene.root(), imported.resolve("example.root", bindings).root());
    }

    @Test
    void bindingUpdatesReplaceEventPropertiesInsteadOfReexportingAuthoredValues() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"button",
                 "property_bag":{"#collection_name":"authored","#collection_index":99},"bindings":[
                  {"binding_type":"view","source_property_name":"#desired_source","target_property_name":"#collection_name"},
                  {"binding_type":"view","source_property_name":"#desired_index","target_property_name":"#collection_index"},
                  {"binding_type":"collection_details","binding_collection_name":"first"}]}}
                """);
        final var bindings = new Bindings();
        bindings.globals.put("#desired_source", new JsonPrimitive("second"));
        bindings.globals.put("#desired_index", new JsonPrimitive(7));
        final var bag = ui.resolve("example.root", bindings).root().getAsJsonObject("property_bag");
        assertEquals("second", bag.get("#collection_name").getAsString());
        assertEquals(7, bag.get("#collection_index").getAsInt());
    }

    @Test
    void serverFontDeclarationsKeepNativeRegistrationsAndAliasesAcrossTransport() {
        final var content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"8d5f92b8-3df6-4b36-89f2-c45df58195b1","version":[1,0,0],"name":"font declarations"}}
                """);
        content.putString("font/font_metadata.json", """
                {"version":1,"fonts":[
                  {"font_name":"MinecraftTen","font_format":"ttf","font_file":"font/minecraft-ten","target_font_render_size":32},
                  {"font_name":"HeightProbe","font_format":"ttf","font_file":"font/minecraft-ten"}],
                 "font_aliases":[{"alias":"MinecraftTenEmoticon","fonts":[{"font_reference":"HeightProbe"}]}]}
                """);
        content.putString("ui/server_form.json", """
                {"namespace":"font_probe","root":{"type":"panel","controls":[
                  {"native":{"type":"label","text":"WWW","font_type":"MinecraftTen"}},
                  {"server":{"type":"label","text":"WWW","font_type":"HeightProbe"}},
                  {"alias":{"type":"label","text":"WWW","font_type":"MinecraftTenEmoticon"}},
                  {"unicode":{"type":"label","text":"ASCII","font_type":"unicode"}}]}}
                """);
        final var program = new ResourcePackStorage(List.of(new ResourcePack(content))).getJsonUiProgram();
        final var scene = program.resolve("font_probe.root", new Bindings());
        final var imported = program;
        assertEquals(scene.root(), imported.resolve("font_probe.root", new Bindings()).root());
        final var labels = scene.root().getAsJsonArray("children");
        final var nativeLabel = labels.get(0).getAsJsonObject();
        final var serverLabel = labels.get(1).getAsJsonObject();
        final var aliasLabel = labels.get(2).getAsJsonObject();
        final var unicodeLabel = labels.get(3).getAsJsonObject();
        assertEquals(11.8125, nativeLabel.get("font_line_height").getAsDouble());
        assertFalse(serverLabel.has("font"));
        assertFalse(serverLabel.has("font_origin_scale"));
        assertEquals(nativeLabel.get("font"), aliasLabel.get("font"));
        assertEquals(nativeLabel.get("font_line_height"), aliasLabel.get("font_line_height"));
        assertEquals(1.5, aliasLabel.get("font_origin_scale").getAsDouble());
        assertEquals("viabedrock:unicode", unicodeLabel.get("font").getAsString());
        assertFalse(unicodeLabel.has("font_origin_scale"));
    }

    @Test
    void bundledAndOverriddenUiColorsSurviveProgramTransport() {
        final var content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"d73ba1d0-2f38-489d-994f-68080d9c7c85","version":[1,0,0],"name":"palette"}}
                """);
        content.putString("ui/_global_variables.json", """
                {"$9_color_format":[0,1,0],"$a_color_format":"$dynamic_color"}
                """);
        final var storage = new ResourcePackStorage(List.of(new ResourcePack(content)));
        final var ui = storage.getJsonUiProgram();
        final var imported = ui;
        for (final var program : List.of(ui, imported)) {
            assertEquals("#ff5454", program.textComponent("§cRed").getAsJsonObject().get("color").getAsString());
            assertEquals("#c5c5c5", program.textComponent("§7Grey").getAsJsonObject().get("color").getAsString());
            assertEquals("#00ff00", program.textComponent("§9Blue").getAsJsonObject().get("color").getAsString());
            assertEquals("#55ff55", program.textComponent("§aFallback").getAsJsonObject().get("color").getAsString());
        }
        assertEquals(0xFF5555, TextUtil.stringToTextComponent("§cRed", storage.getTextFormatting().colors())
                .getStyle().getColor().getRgbValue());
    }

    @Test
    void aFactoryOwnsGridPopulationAndTheBoundMaximumLimitsItsRows() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"grid","collection_name":"first",
                  "grid_item_template":"cell","grid_rescaling_type":"horizontal",
                  "factory":{"name":"buttons","control_name":"example.cell"},
                  "property_bag":{"#collection_length":2},
                  "bindings":[{"binding_name":"#one","binding_name_override":"#maximum_grid_items"}]},
                 "cell":{"type":"label","size":["50%-2px",34],"text":"#caption"}}
                """);
        final var rows = ui.resolve("example.root", new Bindings()).root().getAsJsonArray("children");
        assertEquals(1, rows.size());
        assertEquals("first-0", rows.get(0).getAsJsonObject().get("text").getAsString());
        assertEquals(JsonParser.parseString("[\"50%-2px\",34]"), rows.get(0).getAsJsonObject().get("size"));
    }

    @Test
    void rescalingGridsStayEmptyUntilTheirMaximumIsDeclaredOrBound() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"literal":{"type":"grid","collection_name":"first","grid_rescaling_type":"horizontal",
                    "grid_item_template":"cell","maximum_grid_items":2}},
                  {"bag":{"type":"grid","collection_name":"first","grid_rescaling_type":"horizontal",
                    "grid_item_template":"cell","property_bag":{"#maximum_grid_items":2}}},
                  {"constant":{"type":"grid","collection_name":"first","grid_rescaling_type":"horizontal",
                    "grid_item_template":"cell","bindings":[{"binding_type":"view",
                      "source_property_name":"(2)","target_property_name":"#maximum_grid_items"}]}},
                  {"bound":{"type":"grid","collection_name":"first","grid_rescaling_type":"horizontal",
                    "grid_item_template":"cell","bindings":[{"binding_name":"#rows",
                      "binding_name_override":"#maximum_grid_items"}]}}
                ]},"cell":{"type":"label","text":"#caption"}}
                """);
        final var bindings = new Bindings();
        bindings.globals.put("#rows", new JsonPrimitive(2));
        final var grids = ui.resolve("example.root", bindings).root().getAsJsonArray("children");
        assertEquals(List.of(2, 0, 0, 2), grids.asList().stream()
                .map(grid -> grid.getAsJsonObject().has("children") ? grid.getAsJsonObject().getAsJsonArray("children").size() : 0).toList());
    }

    @Test
    void fixedGridKeepsDeclaredCellsWithSmallerMaximum() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"grid","collection_name":"first",
                  "grid_dimensions":[1,2],"maximum_grid_items":1,"grid_item_template":"cell"},
                 "cell":{"type":"label","text":"#caption"}}
                """);
        final var rows = ui.resolve("example.root", new Bindings()).root().getAsJsonArray("children");
        assertEquals(List.of("first-0", "first-1"), rows.asList().stream()
                .map(row -> row.getAsJsonObject().get("text").getAsString()).toList());
    }

    @Test
    void removedGridRowsGetFreshOnceValuesWhenTheyReturn() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"parent":{"type":"label","text":"#phase","bindings":[{
                    "binding_name":"#phase","binding_condition":"once"}]}},
                  {"changing":{"type":"grid","collection_name":"first","grid_rescaling_type":"horizontal",
                    "grid_item_template":"cell","bindings":[{
                      "binding_name":"#rows","binding_name_override":"#maximum_grid_items"}]}},
                  {"other":{"type":"grid","collection_name":"second","grid_dimensions":[1,1],
                    "grid_item_template":"cell"}}
                ]},"cell":{"type":"label","text":"#kept","bindings":[{
                  "binding_type":"view","source_property_name":"(#phase + ':' + #caption)",
                  "target_property_name":"#kept","binding_condition":"once"}]}}
                """);
        final var bindings = new Bindings();
        bindings.globals.put("#phase", new JsonPrimitive("Old"));
        bindings.globals.put("#rows", new JsonPrimitive(2));
        final var retained = new UiRetainedBindings();
        bindings.retained = retained;
        final var initial = ui.resolve("example.root", bindings).root().getAsJsonArray("children");
        assertEquals(List.of("Old:first-0", "Old:first-1"), initial.get(1).getAsJsonObject().getAsJsonArray("children").asList()
                .stream().map(row -> row.getAsJsonObject().get("text").getAsString()).toList());

        bindings.globals.put("#rows", new JsonPrimitive(0));
        assertTrue(ui.resolve("example.root", bindings).root().getAsJsonArray("children")
                .get(1).getAsJsonObject().getAsJsonArray("children").isEmpty());
        final var restored = UiRetainedBindings.fromJson(retained.toJson());
        bindings.retained = restored;
        bindings.globals.put("#phase", new JsonPrimitive("New"));
        bindings.globals.put("#rows", new JsonPrimitive(2));
        final var returned = ui.resolve("example.root", bindings).root().getAsJsonArray("children");
        assertEquals(List.of("New:first-0", "New:first-1"), returned.get(1).getAsJsonObject().getAsJsonArray("children").asList()
                .stream().map(row -> row.getAsJsonObject().get("text").getAsString()).toList());
        assertEquals("Old", returned.get(0).getAsJsonObject().get("text").getAsString());
        assertEquals("Old:second-0", returned.get(2).getAsJsonObject().getAsJsonArray("children")
                .get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void shrinkingOneFactoryGridKeepsAnotherCreationsOnceValues() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"details":{"type":"factory","control_name":"@example.card"}}
                ]},"card":{"type":"grid","collection_name":"first","grid_rescaling_type":"horizontal",
                  "grid_item_template":"cell","bindings":[{
                    "binding_name":"$count_source","binding_name_override":"#maximum_grid_items"}]},
                 "cell":{"type":"label","text":"#kept","bindings":[{
                    "binding_type":"view","source_property_name":"(#phase + ':' + #caption)",
                    "target_property_name":"#kept","binding_condition":"once"}]}}
                """);
        final var bindings = new Bindings();
        bindings.retained = new UiRetainedBindings();
        bindings.factories.put("details", List.of(
                new UiFactoryInstances.Instance(1, JsonParser.parseString("{\"name\":\"card\",\"$count_source\":\"#rows_a\"}").getAsJsonObject()),
                new UiFactoryInstances.Instance(2, JsonParser.parseString("{\"name\":\"card\",\"$count_source\":\"#rows_b\"}").getAsJsonObject())));
        bindings.globals.put("#phase", new JsonPrimitive("Old"));
        bindings.globals.put("#rows_a", new JsonPrimitive(2));
        bindings.globals.put("#rows_b", new JsonPrimitive(2));
        ui.resolve("example.root", bindings);
        bindings.globals.put("#rows_a", new JsonPrimitive(0));
        bindings.globals.put("#phase", new JsonPrimitive("New"));
        ui.resolve("example.root", bindings);
        bindings.globals.put("#rows_a", new JsonPrimitive(2));
        final var cards = ui.resolve("example.root", bindings).root().getAsJsonArray("children")
                .get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals("New:first-0", cards.get(0).getAsJsonObject().getAsJsonArray("children")
                .get(0).getAsJsonObject().get("text").getAsString());
        assertEquals("Old:first-0", cards.get(1).getAsJsonObject().getAsJsonArray("children")
                .get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void templateGridsHonorTheBoundMaximumWithoutFactories() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"grid","collection_name":"first",
                  "grid_item_template":"cell","bindings":[{"binding_name":"#one","binding_name_override":"#maximum_grid_items"}]},
                 "cell":{"type":"label","text":"#caption"}}
                """);
        final var rows = ui.resolve("example.root", new Bindings()).root().getAsJsonArray("children");
        assertEquals(1, rows.size());
        assertEquals("first-0", rows.get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void aViewBindingReadsTheNamedToggleAliasInsteadOfItsOwnPropertyBag() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"selector":{"type":"toggle","toggle_view_binding_name":"selected_topic",
                    "property_bag":{"#toggle_state":true}}},
                  {"topic":{"type":"panel","property_bag":{"#toggle_state":false},"bindings":[
                    {"binding_type":"view","source_control_name":"selected_topic",
                      "source_property_name":"#toggle_state","target_property_name":"#visible"}]}}
                ]}}
                """);
        final var root = ui.resolve("example.root", new Bindings()).root();
        assertTrue(root.getAsJsonArray("children").get(1).getAsJsonObject().get("visible").getAsBoolean());
    }

    @Test
    void constantBindingSourcesKeepTheAuthoredDefaultUnlessTheyNamePropertyReferences() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"source":{"type":"panel","property_bag":{"#value":5}}},
                  {"number":{"type":"label","property_bag":{"#text":0},"bindings":[{"binding_type":"view",
                    "source_control_name":"source","source_property_name":"(2)","target_property_name":"#text"}]}},
                  {"named":{"type":"label","property_bag":{"#text":0},"bindings":[{"binding_type":"view",
                    "source_control_name":"source","source_property_name":"('#value')","target_property_name":"#text"}]}},
                  {"plain":{"type":"label","property_bag":{"#text":0},"bindings":[{"binding_type":"view",
                    "source_control_name":"source","source_property_name":"('value')","target_property_name":"#text"}]}},
                  {"computed":{"type":"label","property_bag":{"#text":0},"bindings":[{"binding_type":"view",
                    "source_control_name":"source","source_property_name":"(#value + 1)","target_property_name":"#text"}]}},
                  {"ratio":{"type":"label","$hundred":100.0,"property_bag":{"#text":0,"#progress":5},"bindings":[{"binding_type":"view",
                    "source_property_name":"(#progress / $hundred)","target_property_name":"#text"}]}}
                ]}}
                """);
        final var children = ui.resolve("example.root", new Bindings()).root().getAsJsonArray("children");
        assertEquals(0, children.get(1).getAsJsonObject().get("text").getAsInt());
        assertEquals(5, children.get(2).getAsJsonObject().get("text").getAsInt());
        assertEquals(0, children.get(3).getAsJsonObject().get("text").getAsInt());
        assertEquals(6, children.get(4).getAsJsonObject().get("text").getAsInt());
        // CubeCraft's game selector divides a bound value by an element variable.
        assertEquals(0.05F, children.get(5).getAsJsonObject().get("text").getAsFloat());
    }

    @Test
    void itemFilterBindingsSurviveProgramTransportWithoutReplacingOpacity() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"custom","renderer":"inventory_item_renderer","alpha":0.7,
                 "bindings":[{"binding_name":"#unavailable","binding_name_override":"#disabled_filter_visible"},
                   {"binding_name":"#filter","binding_name_override":"#filtered_light_multiplier"}]}}
                """);
        final var bindings = new Bindings();
        bindings.globals().put("#unavailable", new JsonPrimitive(true));
        bindings.globals().put("#filter", new JsonPrimitive(.63F));
        final var node = ui.resolve("example.root", bindings).root();
        assertTrue(node.get("disabled_filter_visible").getAsBoolean());
        assertEquals(.63F, node.get("filtered_light_multiplier").getAsFloat());
        assertEquals(.7F, node.get("alpha").getAsFloat());
    }

    @Test
    void boundOpacityAndPropagationRemainLocalToEachControl() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","alpha":0.9,"bindings":[
                  {"binding_name":"#opacity","binding_name_override":"#alpha"},
                  {"binding_name":"#propagate","binding_name_override":"#propagateAlpha"}],"controls":[
                  {"icon":{"type":"image","texture":"textures/ui/icon"}},
                  {"caption":{"type":"label","alpha":0.8,"bindings":[{"binding_type":"view",
                    "source_property_name":"(#opacity / 2)","target_property_name":"#alpha"}]}}]}}
                """);
        final var bindings = new Bindings();
        bindings.globals().put("#opacity", new JsonPrimitive(0.4F));
        bindings.globals().put("#propagate", new JsonPrimitive(true));
        final var resolved = ui.resolve("example.root", bindings).root();
        assertEquals(0.4F, resolved.get("alpha").getAsFloat());
        assertTrue(resolved.get("propagate_alpha").getAsBoolean());
        final var children = resolved.getAsJsonArray("children");
        assertEquals(1, children.get(0).getAsJsonObject().get("alpha").getAsDouble());
        assertFalse(children.get(0).getAsJsonObject().get("propagate_alpha").getAsBoolean());
        assertEquals(0.2F, children.get(1).getAsJsonObject().get("alpha").getAsFloat());

        bindings.globals().put("#opacity", new JsonPrimitive(0));
        bindings.globals().put("#propagate", new JsonPrimitive(false));
        final var hidden = ui.resolve("example.root", bindings).root();
        assertEquals(0, hidden.get("alpha").getAsDouble());
        assertFalse(hidden.get("propagate_alpha").getAsBoolean());
    }

    @Test
    void namedCollectionsKeepIndependentLengthsAndNestedParentBindings() {
        final var resolved = program(UI).resolve("example.root", new Bindings());
        final var children = resolved.root().getAsJsonArray("children");
        assertEquals(3, children.size());
        assertEquals(2, children.get(0).getAsJsonObject().getAsJsonArray("children").size());
        assertEquals(1, children.get(1).getAsJsonObject().getAsJsonArray("children").size());
        assertEquals(2, children.get(0).getAsJsonObject().get("maximum_grid_items").getAsInt());
        final var first = children.get(0).getAsJsonObject().getAsJsonArray("children").get(1).getAsJsonObject();
        assertEquals("first-1", first.getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
        final var option = first.getAsJsonArray("children").get(1).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals("first-1-option", option.get("text").getAsString());
        assertEquals("first", option.get("parent_collection").getAsString());
        assertEquals(1, option.get("parent_index").getAsInt());
        assertEquals(2, option.get("maximum_grid_items").getAsInt());
        final var cross = first.getAsJsonArray("children").get(2).getAsJsonObject();
        assertEquals("second-0", cross.get("text").getAsString());
        assertEquals("first", cross.get("parent_collection").getAsString());
        assertEquals(1, cross.get("parent_index").getAsInt());
        assertEquals(java.util.Set.of("example.absent"), resolved.missingTemplates());
        assertEquals("Still here", children.get(2).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void typedFactoriesAndProgramsResolveWithoutFormResponseData() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","collection_name":"first","factory":{"control_ids":{"caption":"example.cell"}},
                  "bindings":[{"binding_name":"#kinds","binding_name_override":"#collection_length"}]},
                 "cell":{"type":"label","text":"#caption"}}
                """);
        final var bindings = new Bindings();
        final var first = ui.resolve("example.root", bindings);
        assertEquals(1, bindings.collectionReads.get("first"));
        final var replay = ui.resolve("example.root", new Bindings());
        assertEquals(first.root(), replay.root());
        assertEquals(2, replay.root().getAsJsonArray("children").size());
        assertEquals("first-1", replay.root().getAsJsonArray("children").get(1).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void exportedProgramsRetainRelativeTemplatesSelectedThroughVariables() {
        final var ui = program("""
                {"namespace":"example",
                 "root":{"type":"panel","$template":"button@first","controls":[{"$template":{}}],
                   "variables":[{"requires":"($container_title = 'Second')","$template":"button@example.second"}]},
                 "first":{"type":"button","size":[10,20]},
                 "second":{"type":"button","size":[30,40]}}
                """);
        final var exported = ui;
        for (final String title : List.of("First", "Second")) {
            final var bindings = new Bindings();
            bindings.globals().put("$container_title", new JsonPrimitive(title));
            final var expected = ui.resolve("example.root", bindings);
            final var actual = exported.resolve("example.root", bindings);
            assertTrue(actual.missingTemplates().isEmpty());
            assertEquals(expected.root(), actual.root());
        }
    }

    @Test
    void controllerGridDimensionsResolveBeforeLayoutAndRejectInvalidPairs() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"grid","collection_name":"first",
                  "grid_dimension_binding":"#dimensions","grid_item_template":"example.cell"},
                 "cell":{"type":"label","text":"#caption"}}
                """);
        final var bindings = new Bindings();
        bindings.globals().put("#dimensions", JsonParser.parseString("[3,1]"));
        assertEquals(JsonParser.parseString("[3,1]"), ui.resolve("example.root", bindings).root().get("grid_dimensions"));
        for (final var dimensions : List.of("null", "3", "[]", "[3,1,2]", "[3,-1]", "[1.5,2]", "[2147483648,1]")) {
            bindings.globals().put("#dimensions", JsonParser.parseString(dimensions));
            assertThrows(IllegalArgumentException.class, () -> ui.resolve("example.root", bindings));
        }
    }

    @Test
    void unsupportedCollectionRetainsAnError() {
        assertThrows(IllegalArgumentException.class, () -> program("""
                {"namespace":"example","root":{"type":"grid","collection_name":"unavailable","grid_item_template":"example.cell"},
                 "cell":{"type":"label"}}
                """).resolve("example.root", new Bindings()));
    }

    @Test
    void singletonFactoriesKeepTheirScopeWithoutRepeatingEveryCollectionEntry() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"factory","control_name":"example.cell"},
                 "cell":{"type":"label","text":"Global caption"}}
                """);
        final var result = ui.resolve("example.root", new Bindings());
        assertEquals(1, result.root().getAsJsonArray("children").size());
        assertEquals("Global caption", result.root().getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void partialDefinitionsRetainLabelBindingsAndImageTypesAcrossLayers() {
        final String lower = """
                {"namespace":"example","root":{"type":"panel","collection_name":"first","collection_index":0,"controls":[
                  {"caption@example.caption":{}},{"icon@example.icon":{}}]},
                 "caption":{"type":"label","text":"#caption","offset":[0,1]},
                 "icon":{"type":"image","texture":"textures/ui/lower","size":[16,16]}}
                """;
        final String upper = """
                {"namespace":"example","caption":{"font_size":"small","offset":[2,3]},
                 "icon":{"texture":"textures/ui/upper"}}
                """;
        final var ui = new JsonUiProgram(List.of(Map.of("ui/example.json", lower.getBytes(StandardCharsets.UTF_8)),
                Map.of("ui/example.json", upper.getBytes(StandardCharsets.UTF_8))));
        final var scene = ui.resolve("example.root", new Bindings());
        final var children = scene.root().getAsJsonArray("children");
        final var caption = children.get(0).getAsJsonObject();
        assertEquals("label", caption.get("type").getAsString());
        assertEquals("first-0", caption.get("text").getAsString());
        assertEquals("small", caption.get("font_size").getAsString());
        assertEquals(2, caption.getAsJsonArray("offset").get(0).getAsInt());
        final var icon = children.get(1).getAsJsonObject();
        assertEquals("image", icon.get("type").getAsString());
        assertEquals(JsonUiProgram.textureId("textures/ui/upper"), icon.get("texture").getAsString());
        assertEquals(16, icon.getAsJsonArray("size").get(0).getAsInt());
    }

    @Test
    void selfReferencingDefinitionsPreserveTheirControlsAcrossExport() {
        final var ui = program("""
                {"namespace":"example","root@example.root":{"type":"panel","size":[80,40],"controls":[
                  {"caption":{"type":"label","text":"Ready"}}]}}
                """);
        final var scene = ui.resolve("example.root", new Bindings());
        assertEquals(80, scene.root().getAsJsonArray("size").get(0).getAsInt());
        assertEquals("Ready", scene.root().getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
        assertEquals(Set.of("example.root"), scene.requiredDefinitions());
    }

    @Test
    void cyclicInheritanceRetainsEachDefinitionsNearestValues() {
        final var ui = program("""
                {"namespace":"example","first@second":{"type":"panel","alpha":0.25},
                 "second@third":{"alpha":0.75},"third@first":{"size":[80,40]}}
                """);
        for (final var expected : Map.of("first", 0.25, "second", 0.75, "third", 0.25).entrySet()) {
            final String name = "example." + expected.getKey();
            final var scene = ui.resolve(name, new Bindings());
            assertEquals(expected.getValue(), scene.root().get("alpha").getAsDouble());
            assertEquals(80, scene.root().getAsJsonArray("size").get(0).getAsInt());
            assertEquals(Set.of("example.first", "example.second", "example.third"), scene.requiredDefinitions());
        }
    }

    @Test
    void absentParentsAndAncestorNullsDoNotDiscardDeclaredControls() {
        final var ui = program("""
                {"namespace":"example","first@absent":{"type":"label","text":"Inherited"},
                 "second@first":{"text":null},"third@second":{}}
                """);
        assertEquals("Inherited", ui.resolve("example.first", new Bindings()).root().get("text").getAsString());
        assertTrue(ui.resolve("example.second", new Bindings()).root().get("text").isJsonNull());
        final var scene = ui.resolve("example.third", new Bindings());
        assertFalse(scene.root().has("text"));
        assertEquals(Set.of("example.first", "example.second", "example.third"), scene.requiredDefinitions());
        final var reversed = program("""
                {"namespace":"example","third@second":{},"second@first":{"text":null},
                 "first@absent":{"type":"label","text":"Inherited"}}
                """);
        final var forward = reversed.resolve("example.third", new Bindings());
        assertEquals("Inherited", forward.root().get("text").getAsString());
    }

    @Test
    void longInheritanceChainsResolveWithoutAllowingRecursiveControlExpansion() {
        final JsonObject document = new JsonObject();
        document.addProperty("namespace", "example");
        final JsonObject base = new JsonObject();
        base.addProperty("type", "label");
        base.addProperty("text", "Inherited");
        document.add("base", base);
        String parent = "base";
        for (int depth = 0; depth < 96; depth++) {
            final String name = "ancestor_" + depth;
            document.add(name + "@" + parent, new JsonObject());
            parent = name;
        }
        final var ui = program(document.toString());
        final String root = "example." + parent;
        final var scene = ui.resolve(root, new Bindings());
        assertEquals("Inherited", scene.root().get("text").getAsString());
        assertEquals(97, scene.requiredDefinitions().size());
        final var recursive = program("""
                {"namespace":"example","root":{"type":"panel","controls":[{"child@example.root":{}}]}}
                """);
        assertThrows(IllegalArgumentException.class, () -> recursive.resolve("example.root", new Bindings()));
    }

    @Test
    void partialDefinitionsPreserveTheirParentUntilAnExplicitParentChangesIt() {
        final String lower = """
                {"namespace":"example","first":{"type":"label","text":"First","size":[10,10]},
                 "second":{"type":"image","texture":"textures/ui/second","size":[20,20]},
                 "root@first":{"offset":[1,2]}}
                """;
        final Map<String, byte[]> base = Map.of("ui/example.json", lower.getBytes(StandardCharsets.UTF_8));
        final Map<String, byte[]> partial = Map.of("ui/example.json", """
                {"namespace":"example","root":{"offset":[3,4]}}
                """.getBytes(StandardCharsets.UTF_8));
        final var inherited = new JsonUiProgram(List.of(base, partial)).resolve("example.root", new Bindings()).root();
        assertEquals("label", inherited.get("type").getAsString());
        assertEquals("First", inherited.get("text").getAsString());
        assertEquals(3, inherited.getAsJsonArray("offset").get(0).getAsInt());
        final Map<String, byte[]> replacementParent = Map.of("ui/example.json", """
                {"namespace":"example","root@second":{"alpha":0.5}}
                """.getBytes(StandardCharsets.UTF_8));
        final var replaced = new JsonUiProgram(List.of(base, partial, replacementParent))
                .resolve("example.root", new Bindings()).root();
        assertEquals("image", replaced.get("type").getAsString());
        assertFalse(replaced.has("text"));
        assertEquals(20, replaced.getAsJsonArray("size").get(0).getAsInt());
        assertEquals(3, replaced.getAsJsonArray("offset").get(0).getAsInt());
        assertEquals(0.5, replaced.get("alpha").getAsDouble());
    }

    @Test
    void upperControlsArraysReplaceLowerArraysWithoutMergingTheirChildren() {
        final var ui = new JsonUiProgram(List.of(Map.of("ui/example.json", """
                {"namespace":"example","root":{"type":"panel","size":[90,40],"controls":[
                  {"old":{"type":"label","text":"Old"}}]}}
                """.getBytes(StandardCharsets.UTF_8)), Map.of("ui/example.json", """
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"new":{"type":"label","text":"New"}}]}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var root = ui.resolve("example.root", new Bindings()).root();
        assertEquals(90, root.getAsJsonArray("size").get(0).getAsInt());
        final var children = root.getAsJsonArray("children");
        assertEquals(1, children.size());
        assertEquals("New", children.get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void descendantOverridesRemainScopedAcrossSharedTemplatesAndExport() {
        final var ui = program("""
                {"namespace":"example","root@base":{},
                 "base":{"type":"panel","controls":[{"left@group":{}},{"right@group":{}}]},
                 "group":{"type":"panel","controls":[{"leaf@icon":{}}]},
                 "icon":{"type":"image","texture":"textures/ui/probe","size":[8,8]},
                 "group/leaf":{"size":[17,9]},
                 "root/left/leaf":{"alpha":0.25},"root/right/leaf":{"alpha":0.75}}
                """);
        final var resolved = ui.resolve("example.root", new Bindings());
        final var children = resolved.root().getAsJsonArray("children");
        final var left = children.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        final var right = children.get(1).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(0.25F, left.get("alpha").getAsFloat());
        assertEquals(0.75F, right.get("alpha").getAsFloat());
        assertEquals(JsonParser.parseString("[17,9]"), left.get("size"));
        assertEquals(left.get("size"), right.get("size"));
        final var exported = ui;
        assertEquals(resolved.root(), exported.resolve("example.root", new Bindings()).root());
        final var untouched = ui.resolve("example.group", new Bindings()).root().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(1F, untouched.get("alpha").getAsFloat());
    }

    @Test
    void descendantParentReplacementUsesItsNewTemplateAndRetainsLocalProperties() {
        final var ui = new JsonUiProgram(List.of(Map.of("ui/example.json", """
                {"namespace":"example","root":{"type":"panel","controls":[{"child@old":{"size":[3,4]}}]},
                 "old":{"type":"label","alpha":0.4},
                 "replacement":{"type":"image","texture":"textures/ui/~probe"}}
                """.getBytes(StandardCharsets.UTF_8)), Map.of("ui/example.json", """
                {"namespace":"example","root/child@replacement":{}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var child = ui.resolve("example.root", new Bindings()).root().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(1F, child.get("alpha").getAsFloat());
        assertEquals(JsonParser.parseString("[3,4]"), child.get("size"));
        assertEquals(JsonUiProgram.textureId("textures/ui/~probe"), child.get("texture").getAsString());
    }

    @Test
    void descendantParentReplacementUsesTheReplacementNamespaceForRelativeChildren() {
        final var ui = new JsonUiProgram(List.of(Map.of("ui/example.json", """
                {"namespace":"example","root":{"type":"panel","controls":[{"child@old":{}}]},
                 "old":{"type":"panel"},"leaf":{"type":"image","alpha":0.2},
                 "root/child@other.replacement":{}}
                """.getBytes(StandardCharsets.UTF_8), "ui/other.json", """
                {"namespace":"other","replacement":{"type":"panel","controls":[{"leaf@leaf":{}}]},
                 "leaf":{"type":"image","alpha":0.8}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var resolved = ui.resolve("example.root", new Bindings());
        final var leaf = resolved.root().getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(0.8F, leaf.get("alpha").getAsFloat());
        final var exported = ui;
        assertEquals(resolved.root(), exported.resolve("example.root", new Bindings()).root());
    }

    @Test
    void countedFactoriesKeepSiblingLocalScopesSeparateAcrossProgramExport() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"first@factory":{"$count":2}},{"second@factory":{"$count":3}}]},
                 "factory":{"type":"collection_panel","collection_name":"local_rows",
                   "bindings":[{"binding_name":"($count * 1)","binding_name_override":"#collection_length"}],
                   "factory":{"control_name":"example.row"}},
                 "row":{"type":"panel","offset":["#collection_index",0],"controls":[
                   {"selected@leaf":{"collection_name":"local_rows","collection_index":0}}]},
                 "leaf":{"type":"image","alpha":"(#collection_index / 10.0)"}}
                """);
        final var bindings = new Bindings();
        final var resolved = ui.resolve("example.root", bindings);
        final var factories = resolved.root().getAsJsonArray("children");
        for (int index = 0; index < factories.size(); index++) {
            final var rows = factories.get(index).getAsJsonObject().getAsJsonArray("children");
            assertEquals(index + 2, rows.size());
            for (int row = 0; row < rows.size(); row++) {
                final var node = rows.get(row).getAsJsonObject();
                assertEquals(row, node.getAsJsonArray("offset").get(0).getAsInt());
                assertEquals(0F, node.getAsJsonArray("children").get(0).getAsJsonObject().get("alpha").getAsFloat());
            }
        }
        assertFalse(bindings.collectionReads.containsKey("local_rows"));
        final var exported = ui;
        assertEquals(resolved.root(), exported.resolve("example.root", new Bindings()).root());
    }

    @Test
    void localFactoryCountsUseNativeIntegerAndListTypesWithoutInheritingParentLengths() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"collection_panel","collection_name":"outer",
                  "property_bag":{"#collection_length":3},"factory":{"control_name":"example.inner"}},
                 "inner":{"type":"collection_panel","collection_name":"first",
                  "factory":{"control_name":"example.leaf"}},"leaf":{"type":"image"},
                 "typed":{"type":"collection_panel","collection_name":"local_rows",
                  "property_bag":{"#collection_length":"$count"},"factory":{"control_name":"example.leaf"}}}
                """);
        final var resolved = ui.resolve("example.root", new Bindings()).root().getAsJsonArray("children");
        assertEquals(3, resolved.size());
        assertEquals(2, resolved.get(0).getAsJsonObject().getAsJsonArray("children").size());
        for (final String value : List.of("0", "1", "3", "-1", "-2", "1.0", "1.5", "[]", "[\"a\",\"b\"]")) {
            final var bindings = new Bindings();
            final var count = JsonParser.parseString(value);
            bindings.globals.put("$count", count);
            final int expected = count.isJsonArray() ? count.getAsJsonArray().size()
                    : value.contains(".") ? 0 : Math.max(0, count.getAsInt());
            assertEquals(expected, ui.resolve("example.typed", bindings).root().getAsJsonArray("children").size());
        }
        final var excessive = new Bindings();
        excessive.globals.put("$count", new JsonPrimitive(JsonUiProgram.MAX_NODES + 1));
        assertThrows(IllegalArgumentException.class, () -> ui.resolve("example.typed", excessive));
    }

    @Test
    void renderedPropertiesStayLocalWhileExplicitControlBindingsCanReadTheirSource() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel",
                  "property_bag":{"#texture":"https://example.com/image.png","#text":15},"controls":[
                    {"label":{"type":"label","text":"(3 + 4)"}},
                    {"image":{"type":"image","texture":"textures/ui/icon"}},
                    {"bound":{"type":"label","bindings":[{"binding_type":"view",
                      "source_control_name":"example.root","source_property_name":"#text",
                      "target_property_name":"#text"}]}}]}}
                """);
        final var root = ui.resolve("example.root", new Bindings()).root();
        assertFalse(root.has("texture"));
        final var children = root.getAsJsonArray("children");
        assertFalse(children.get(0).getAsJsonObject().has("texture"));
        assertEquals(7, children.get(0).getAsJsonObject().get("text").getAsInt());
        assertEquals(JsonUiProgram.textureId("textures/ui/icon"), children.get(1).getAsJsonObject().get("texture").getAsString());
        assertEquals(15, children.get(2).getAsJsonObject().get("text").getAsInt());
    }

    @Test
    void generatedControlIdListsPreserveIndicesAcrossMissingTemplates() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"collection_panel","collection_name":"local_rows",
                  "property_bag":{"#collection_length":["image","unused","image"]},
                  "factory":{"control_ids":{"image":"example.image"}}},
                 "image":{"type":"image","offset":["#collection_index",0]}}
                """);
        final var resolved = ui.resolve("example.root", new Bindings());
        final var rows = resolved.root().getAsJsonArray("children");
        assertEquals(2, rows.size());
        assertEquals(0, rows.get(0).getAsJsonObject().getAsJsonArray("offset").get(0).getAsInt());
        assertEquals(2, rows.get(1).getAsJsonObject().getAsJsonArray("offset").get(0).getAsInt());
        final var imported = ui;
        assertEquals(resolved.root(), imported.resolve("example.root", new Bindings()).root());
    }

    @Test
    void controllerFactoryEventsRemainAvailableWithoutLocalCountBinding() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","collection_name":"first",
                  "factory":{"control_ids":{"image":"example.image"}}},"image":{"type":"image"}}
                """);
        final var bindings = new Bindings();
        bindings.globals.put("#collection_length", JsonParser.parseString("[\"image\"]"));
        assertEquals(1, ui.resolve("example.root", bindings).root().getAsJsonArray("children").size());
    }

    @Test
    void dynamicControlArraysReceiveTheSameDescendantOverrides() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":"$rows"},
                 "icon":{"type":"image","texture":"textures/ui/probe","size":[8,8]},
                 "root/leaf":{"alpha":0.3}}
                """);
        final var bindings = new Bindings();
        bindings.globals().put("$rows", JsonParser.parseString("[{\"leaf@example.icon\":{}}]"));
        final var child = ui.resolve("example.root", bindings).root().getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(0.3F, child.get("alpha").getAsFloat());
        assertEquals(JsonParser.parseString("[8,8]"), child.get("size"));
    }

    @Test
    void eventFactoriesStayDormantAndKeepEachCreationsPropertiesAndControlBindingsLocal() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"details":{"type":"factory","control_name":"@example.popup"}},
                  {"outside":{"type":"label","text":"#selected_hover_text"}}]},
                 "popup":{"type":"panel","$offset|default":[0,-16],"offset":"$offset","controls":[
                  {"text":{"type":"label","text":"#selected_hover_text","localize":false,
                    "property_bag":{"#selected_hover_text":"template"}}},
                  {"copy":{"type":"label","bindings":[{"binding_type":"view","source_control_name":"text",
                    "source_property_name":"#selected_hover_text","target_property_name":"#text"}]}}]}}
                """);
        final var bindings = new Bindings();
        bindings.globals.put("#selected_hover_text", new JsonPrimitive("outside"));
        bindings.factories.put("details", List.of());
        assertTrue(ui.resolve("example.root", bindings).root().getAsJsonArray("children").get(0).getAsJsonObject().getAsJsonArray("children").isEmpty());
        final var factory = new UiFactoryInstances();
        final var first = factory.create(JsonParser.parseString("""
                {"name":"popup_tip_text","#selected_hover_text":"First","$offset":[4,5]}
                """).getAsJsonObject());
        factory.create(JsonParser.parseString("""
                {"name":"popup_tip_text","#selected_hover_text":"Second"}
                """).getAsJsonObject());
        bindings.factories.put("details", factory.instances());
        final var resolved = ui.resolve("example.root", bindings);
        final var controls = resolved.root().getAsJsonArray("children");
        final var children = controls.get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals(2, children.size());
        for (int index = 0; index < children.size(); index++) {
            final var child = children.get(index).getAsJsonObject();
            assertEquals("popup_tip_text", child.get("name").getAsString());
            assertEquals(index == 0 ? "First" : "Second", child.getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
            assertEquals(index == 0 ? "First" : "Second", child.getAsJsonArray("children").get(1).getAsJsonObject().get("text").getAsString());
        }
        assertEquals(first.id(), children.get(0).getAsJsonObject().get("factory_instance_id").getAsLong());
        assertEquals(JsonParser.parseString("[4,5]"), children.get(0).getAsJsonObject().get("offset"));
        assertEquals(JsonParser.parseString("[0,-16]"), children.get(1).getAsJsonObject().get("offset"));
        assertEquals("outside", controls.get(1).getAsJsonObject().get("text").getAsString());
        final var imported = ui;
        assertEquals(resolved.root(), imported.resolve("example.root", bindings).root());
    }

    @Test
    void eventFactoriesSelectControlIdsWithoutChangingTheControllersOtherFactories() {
        final var ui = program("""
                {"namespace":"example","root":{"type":"factory","control_ids":{"text":"example.caption","other":"example.other"}},
                 "caption":{"type":"label","text":"#selected_hover_text"},"other":{"type":"label","text":"Other"}}
                """);
        final var bindings = new Bindings();
        final var factory = new UiFactoryInstances();
        factory.create(JsonParser.parseString("""
                {"control_id":"missing","name":"unresolved"}
                """).getAsJsonObject());
        factory.create(JsonParser.parseString("""
                {"control_id":"text","name":"caption","#selected_hover_text":"Selected"}
                """).getAsJsonObject());
        bindings.factories.put("example.root", factory.instances());
        final var root = ui.resolve("example.root", bindings).root();
        assertEquals(1, root.getAsJsonArray("children").size());
        assertEquals("Selected", root.getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
        assertThrows(IllegalArgumentException.class, () -> {
            bindings.factories.put("example.root", List.of(factory.instances().get(1), factory.instances().get(1)));
            ui.resolve("example.root", bindings);
        });
    }

    @Test
    void removeModificationsDropOnlyTheirTargetsAndKeepSiblingOrder() {
        final var nativeFiles = Map.of("ui/example.json", """
                {"namespace":"example","root":{"type":"panel","controls":[
                  {"first":{"type":"label","text":"First"}},
                  {"vanilla_chat@example.caption":{}},
                  {"last":{"type":"label","text":"Last"}}]},
                 "caption":{"type":"label","text":"Authored",
                  "bindings":[{"binding_name":"#title","binding_name_override":"#text"}]}}
                """.getBytes(StandardCharsets.UTF_8));
        final var override = Map.of("ui/example.json", """
                {"root":{"modifications":[
                  {"array_name":"controls","operation":"insert_front","value":[{"custom_chat@example.caption":{}}]},
                  {"control_name":"vanilla_chat","operation":"remove"},
                  {"control_name":"absent","operation":"remove"}]},
                 "root/vanilla_chat":{"visible":false},
                 "caption":{"modifications":[{"array_name":"bindings","operation":"remove","where":{"binding_name":"#title"}}]}}
                """.getBytes(StandardCharsets.UTF_8));
        final var bindings = new Bindings();
        bindings.globals.put("#title", new JsonPrimitive("Bound"));
        final var children = new JsonUiProgram(nativeFiles, List.of(override)).resolve("example.root", bindings)
                .root().getAsJsonArray("children");
        assertEquals(List.of("custom_chat", "first", "last"),
                children.asList().stream().map(child -> child.getAsJsonObject().get("name").getAsString()).toList());
        assertEquals(List.of("Authored", "First", "Last"),
                children.asList().stream().map(child -> child.getAsJsonObject().get("text").getAsString()).toList());
        final var untargeted = program("""
                {"namespace":"example","root":{"type":"panel","controls":[],"modifications":[{"operation":"remove"}]}}
                """);
        assertThrows(IllegalArgumentException.class, () -> untargeted.resolve("example.root", new Bindings()));
    }

    private static final class Bindings implements UiBindings {

        private final Map<String, List<UiFactoryInstances.Instance>> factories = new HashMap<>();
        private final Map<String, Integer> collectionReads = new HashMap<>();
        private final Map<String, JsonElement> globals = new HashMap<>(Map.of("#kinds", JsonParser.parseString("[\"caption\",\"caption\"]"),
                "#one", new JsonPrimitive(1)));
        private UiRetainedBindings retained;

        @Override
        public UiRetainedBindings retainedBindings() {
            return this.retained;
        }

        @Override
        public Map<String, JsonElement> globals() {
            return this.globals;
        }

        @Override
        public String defaultCollection() {
            return "first";
        }

        @Override
        public boolean ownsCollection(final String name) {
            return Set.of("first", "second", "options").contains(name);
        }

        @Override
        public Collection collection(final String name, final Scope parent) {
            this.collectionReads.merge(name, 1, Integer::sum);
            final List<Map<String, JsonElement>> rows = switch (name) {
                case "first" -> List.of(Map.of("#caption", new JsonPrimitive("first-0")), Map.of("#caption", new JsonPrimitive("first-1")));
                case "second" -> List.of(Map.of("#caption", new JsonPrimitive("second-0")));
                case "options" -> List.of(Map.of("#caption", new JsonPrimitive(parent.collection() + "-" + parent.index() + "-option")));
                default -> throw new IllegalArgumentException("Unsupported collection");
            };
            return new Collection(rows, Map.of("#total", new JsonPrimitive(rows.size())));
        }

        @Override
        public Map<String, JsonElement> variables(final Scope scope) {
            if (scope == null) {
                return Map.of();
            }
            final String caption = scope.collection().equals("options")
                    ? scope.parent().collection() + "-" + scope.parent().index() + "-option" : scope.collection() + "-" + scope.index();
            return Map.of("#caption", new JsonPrimitive(caption));
        }

        @Override
        public Map<String, JsonElement> bindings(final Scope scope) {
            final Map<String, JsonElement> result = new HashMap<>(this.globals());
            result.putAll(this.variables(scope));
            return result;
        }

        @Override
        public String factoryKey() {
            return "";
        }

        @Override
        public List<UiFactoryInstances.Instance> factoryInstances(final String name, final Scope scope) {
            return this.factories.get(name);
        }

        @Override
        public void decorate(final JsonObject node, final JsonObject control, final Map<String, JsonElement> resolved, final Scope scope) {
            if (scope != null && scope.parent() != null) {
                node.addProperty("parent_collection", scope.parent().collection());
                node.addProperty("parent_index", scope.parent().index());
            }
        }
    }

}
