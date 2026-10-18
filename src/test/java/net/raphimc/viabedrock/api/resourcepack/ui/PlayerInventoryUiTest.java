/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import net.raphimc.viabedrock.api.model.NativeBundleTooltipData;
import net.raphimc.viabedrock.api.model.NativeItemStorageData;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class PlayerInventoryUiTest {

    @Test
    void contextualPlayerAndWorkbenchKeepFirstCountUntilReopened() {
        for (final boolean table : new boolean[]{false, true}) {
            final String host = table ? "crafting_screen" : "inventory_screen";
            final String document = """
                    {"namespace":"crafting","%s":{"type":"screen","controls":[
                      {"observer":{"type":"grid","grid_dimensions":[1,1],"collection_name":"inventory_items",
                        "grid_item_template":"crafting.observer_cell"}}]},
                     "observer_cell":{"type":"panel","controls":[
                       {"once":{"type":"label","text":"#observed_count","bindings":[{
                         "binding_type":"collection","binding_collection_name":"inventory_items",
                         "binding_name":"#inventory_stack_count","binding_name_override":"#observed_count","binding_condition":"once"}]}},
                       {"always":{"type":"label","text":"#observed_count","bindings":[{
                         "binding_type":"collection","binding_collection_name":"inventory_items",
                         "binding_name":"#inventory_stack_count","binding_name_override":"#observed_count","binding_condition":"always"}]}}
                     ]}}
                    """.formatted(host);
            final var program = new JsonUiProgram(List.of(Map.of("ui/inventory_screen.json", document.getBytes(StandardCharsets.UTF_8))));
            final var ui = PlayerInventoryUi.forContext(program, table);
            final var state = new PlayerInventoryUi.State(table, false, 2, 2, 5, 2, true, "", "Recipes", "Crafting",
                    List.of(0, 0, 0, 0), List.of(), "", -1);
            PlayerInventoryUi.MenuView last = null;
            for (final int amount : List.of(2, 5, 0, 7)) {
                final var slots = IntStream.range(0, 46).mapToObj(slot -> new ContainerUi.Slot(slot,
                        Map.<String, JsonElement>of("#inventory_stack_count", new JsonPrimitive(slot == (table ? 10 : 9) ? amount : 0)))).toList();
                last = new PlayerInventoryUi.MenuView(table ? 7 : 0, state, slots, Map.of());
                final var controls = nodes(ui.resolve(last).getAsJsonObject("root"));
                assertEquals("2", controls.stream().filter(node -> "once".equals(JsonUiProgram.string(node, "name")))
                        .findFirst().orElseThrow().get("text").getAsString());
                assertEquals(amount == 0 ? "" : Integer.toString(amount), controls.stream().filter(node -> "always".equals(JsonUiProgram.string(node, "name")))
                        .findFirst().orElseThrow().get("text").getAsString());
            }
            final var reopened = PlayerInventoryUi.forContext(program, table).resolve(last);
            assertEquals("7", nodes(reopened.getAsJsonObject("root")).stream().filter(node -> "once".equals(JsonUiProgram.string(node, "name")))
                    .findFirst().orElseThrow().get("text").getAsString());
        }
    }

    @Test
    void authoredPlayerAndWorkbenchTooltipsKeepPhysicalContentsSeparateFromMenuActions() {
        final var ui = new PlayerInventoryUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var slots = IntStream.range(0, 46).mapToObj(id -> new ContainerUi.Slot(id, Map.<String, JsonElement>of(
                "#inventory_stack_count", new JsonPrimitive(0)))).toList();
        final var data = new NativeBundleTooltipData(17, 12, List.of(1, 0, 2)).withPresentation("§dRetained bundle", "Native description");
        final var items = IntStream.range(0, 3).mapToObj(slot -> new BundleTooltipUi.Item("Native item " + slot,
                Map.of("#inventory_stack_count", new JsonPrimitive(data.amounts().get(slot))))).toList();
        final var tooltip = new BundleTooltipUi.View(2, 1, false, 2, data, new NativeItemStorageData(4, 3, 64), items);
        for (final boolean table : new boolean[]{false, true}) {
            final var state = new PlayerInventoryUi.State(table, false, 2, 2, 5, 2, true, "", "Recipes", "Crafting",
                    List.of(0, 0, 0, 0), List.of(), "", -1);
            final var view = new PlayerInventoryUi.MenuView(table ? 7 : 0, state, slots, Map.of());
            final var scene = ui.resolve(view, null, tooltip);
            final var controls = nodes(scene.getAsJsonObject("root"));
            final var contents = controls.stream().filter(node -> node.has("bundle_slot")).toList();
            assertFalse(contents.isEmpty());
            assertEquals(Set.of(-1, 0, 2), contents.stream().map(node -> node.get("bundle_slot").getAsInt()).collect(Collectors.toSet()));
            assertTrue(contents.stream().noneMatch(node -> node.has("inventory_slot") || node.has("inventory_actions") || node.has("recipe_actions")));
            assertTrue(controls.stream().anyMatch(node -> "bundle_label".equals(JsonUiProgram.string(node, "name"))
                    && "§dRetained bundle".equals(JsonUiProgram.string(node, "text"))));
        }
    }

    @Test
    void aFullCreativeSourceRetainsOriginalActionsAndMenuSlotsAcrossDistantViewWindows() {
        final var ui = new PlayerInventoryUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var slots = IntStream.range(0, 46).mapToObj(id -> new ContainerUi.Slot(id, Map.<String, JsonElement>of(
                "#inventory_stack_count", new JsonPrimitive(0)))).toList();
        final var cells = IntStream.range(0, 2000).mapToObj(id -> new PlayerInventoryUi.Cell(id, id + 10, -1, 0, 0, 1, false, false, "", Map.of())).toList();
        final var state = new PlayerInventoryUi.State(false, true, 2, 2, 5, 2, false, "", "All", "Crafting",
                List.of(2000, 0, 0, 0), cells, "", -1);
        final var view = new PlayerInventoryUi.MenuView(0, state, slots, Map.of());
        final var initial = ui.resolve(view, Map.of());
        final var grid = nodes(initial.getAsJsonObject("root")).stream().filter(node -> node.has("collection_window_key")).findFirst().orElseThrow();
        assertEquals(2000, grid.get("collection_size").getAsInt());
        assertEquals(1, grid.getAsJsonArray("children").size());
        final var windows = Map.of(grid.get("collection_window_key").getAsString(), new UiBindings.Window(1700, 40));
        final var scene = ui.resolve(view, windows);
        final var visible = nodes(scene.getAsJsonObject("root"));
        assertEquals(IntStream.range(1700, 1740).boxed().collect(Collectors.toSet()), visible.stream()
                .filter(node -> node.has("recipe_id")).map(node -> node.get("recipe_id").getAsInt()).collect(Collectors.toSet()));
        assertTrue(visible.stream().filter(node -> node.has("inventory_slot")).map(node -> node.get("inventory_slot").getAsInt())
                .collect(Collectors.toSet()).containsAll(IntStream.range(9, 45).boxed().toList()));
        assertEquals(2000, state.cells().size());
    }

    @Test
    void actualAuthoredPlayerAndWorkbenchProgramsRetainRealInventoryAndRecipeIdentities() {
        final var ui = new PlayerInventoryUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var slots = IntStream.range(0, 46).mapToObj(id -> new ContainerUi.Slot(id, Map.<String, JsonElement>of(
                "#inventory_stack_count", new JsonPrimitive(0)))).toList();
        for (final boolean table : new boolean[]{false, true}) {
            final var state = new PlayerInventoryUi.State(table, false, 2, 2, 5, 2, true, "oak", "Recipes", "Crafting",
                    List.of(1, 0, 0, 0), List.of(new PlayerInventoryUi.Cell(0, -1, -1, 0, 1, 44, false, false, "", Map.of())), "recipe_book", 0);
            final var view = new PlayerInventoryUi.MenuView(table ? 7 : 0, state, slots, Map.of());
            final var scene = ui.resolve(view);
            final Set<Integer> inventory = new HashSet<>();
            final Set<Integer> recipes = new HashSet<>();
            for (final var node : nodes(scene.getAsJsonObject("root"))) {
                if (node.has("inventory_slot")) {
                    inventory.add(node.get("inventory_slot").getAsInt());
                }
                if (node.has("recipe_id")) {
                    recipes.add(node.get("recipe_id").getAsInt());
                }
            }
            assertTrue(inventory.containsAll(IntStream.range(table ? 10 : 9, table ? 46 : 45).boxed().toList()), inventory.toString());
            assertEquals(Set.of(0), recipes);
        }
    }

    @Test
    void uncraftableRecipeIconsKeepTheirLightingAndOnlyTheBackgroundTurnsRed() {
        // The native 1.26.60.5 player controller binds no #inactive_item; Mystrick's red recipe cells show full-color icons.
        final var ui = new PlayerInventoryUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var slots = IntStream.range(0, 46).mapToObj(id -> new ContainerUi.Slot(id, Map.<String, JsonElement>of(
                "#inventory_stack_count", new JsonPrimitive(0)))).toList();
        final var state = new PlayerInventoryUi.State(false, false, 2, 2, 5, 2, false, "", "Recipes", "Crafting",
                List.of(1, 1, 1, 1), List.of(new PlayerInventoryUi.Cell(0, -1, -1, 0, 0, 0, true, false, "", Map.of(
                        "#container_item_background_texture", new JsonPrimitive("textures/ui/recipe_book_red_button")))),
                "recipe_book", -1);
        final var scene = ui.resolve(new PlayerInventoryUi.MenuView(0, state, slots, Map.of()));
        final var renderers = nodes(scene.getAsJsonObject("root")).stream()
                .filter(node -> node.has("recipe_id") && "inventory_item_renderer".equals(node.has("renderer") ? node.get("renderer").getAsString() : ""))
                .toList();
        assertFalse(renderers.isEmpty());
        for (final var renderer : renderers) {
            final var filter = renderer.get("disabled_filter_visible");
            assertFalse(filter != null && filter.isJsonPrimitive() && filter.getAsJsonPrimitive().isBoolean() && filter.getAsBoolean(),
                    renderer.toString());
        }
    }

    @Test
    void nativeHelpSelectsTheAuthoredCraftingTopicAndResolvesFromSources() {
        final var ui = new PlayerInventoryUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var creativeScene = ui.help(true, 47);
        assertTrue(nodes(creativeScene.getAsJsonObject("root")).stream().anyMatch(node -> node.has("help_topic")
                && node.get("help_topic").getAsInt() == 47 && node.get("toggle_state").getAsBoolean()));
        final var scene = ui.help(false, 5);
        final var controls = nodes(scene.getAsJsonObject("root"));
        final var selected = controls.stream().filter(node -> node.has("help_topic") && node.get("toggle_state").getAsBoolean()).toList();
        assertEquals(1, selected.size());
        assertEquals(5, selected.getFirst().get("help_topic").getAsInt());
        assertTrue(controls.stream().anyMatch(node -> node.has("help_close")));
    }

    @Test
    void translatedHelpParagraphsReplaceTheirRenderedBindingKeyAndKeepNativeColors() {
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                + "\",\"version\":[1,0,0],\"name\":\"test\"}}");
        content.putString("texts/en_US.lang", "howtoplay.yourFirstCraft.text.1=Native §ggrid§f instructions\n"
                + "howtoplay.yourFirstCraft=Your First Craft\nhowtoplay.category.gettingStarted=Getting Started\n");
        final var ui = new PlayerInventoryUi(new ResourcePackStorage(List.of(new ResourcePack(content))).getJsonUiProgram());
        final var scene = ui.help(false, 5);
        final var paragraph = nodes(scene.getAsJsonObject("root")).stream()
                .filter(node -> node.has("text") && node.get("text").getAsString().equals("Native §ggrid§f instructions"))
                .findFirst().orElseThrow();
        assertTrue(paragraph.get("text_component").toString().contains("#efce16"));
        assertFalse(paragraph.get("text_component").toString().contains("#pre_process_"));
        final var labels = nodes(scene.getAsJsonObject("root")).stream().filter(node -> node.has("text"))
                .map(node -> node.get("text").getAsString()).toList();
        assertTrue(labels.contains("Your First Craft"));
        assertTrue(labels.contains("Getting Started"));
    }

    private static List<JsonObject> nodes(final JsonObject node) {
        final List<JsonObject> result = new ArrayList<>();
        result.add(node);
        if (node.has("children")) {
            for (final var child : node.getAsJsonArray("children")) {
                result.addAll(nodes(child.getAsJsonObject()));
            }
        }
        return result;
    }

}
