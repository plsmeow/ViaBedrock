/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class UiCollectionWindowTest {

    private static final String UI = """
            {"namespace":"example","root":{"type":"grid","size":[72,"default"],
             "collection_name":"items","grid_rescaling_type":"horizontal","grid_item_template":"example.item",
             "bindings":[{"binding_name":"#recipe_book_total_items","binding_name_override":"#maximum_grid_items"}]},
             "item":{"type":"panel","size":"$cell_size","$cell_size|default":[18,18],"controls":[
               {"caption":{"type":"label","text":"#value"}}, {"icon":{"type":"image","size":[16,16]}}]}}
            """;

    @Test
    void aLargeCollectionKeepsItsFullExtentAndOriginalRowBindingsAcrossWindows() {
        final var program = program(UI);
        // Without a window, 5000 rows of eight-node cells exceed the scene node bound.
        final String extra = ",{\"a\":{\"type\":\"label\"}},{\"b\":{\"type\":\"label\"}},{\"c\":{\"type\":\"label\"}},"
                + "{\"d\":{\"type\":\"label\"}},{\"e\":{\"type\":\"label\"}}";
        final var heavy = program(UI.replace("{\"icon\":{\"type\":\"image\",\"size\":[16,16]}}",
                "{\"icon\":{\"type\":\"image\",\"size\":[16,16]}}" + extra));
        assertThrows(IllegalArgumentException.class, () -> heavy.resolve("example.root", new Rows(5000, null)));
        final var resolved = program.resolve("example.root", new Rows(5000, new UiBindings.Window(4500, 6)));
        final var root = resolved.root();
        assertEquals(5000, root.get("collection_size").getAsInt());
        final var children = root.getAsJsonArray("children");
        assertEquals(List.of(4500, 4501, 4502, 4503, 4504, 4505), children.asList().stream()
                .map(child -> child.getAsJsonObject().get("collection_index").getAsInt()).toList());
        assertEquals("4500", children.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
        final var imported = program;
        assertEquals(root, imported.resolve("example.root", new Rows(5000, new UiBindings.Window(4500, 6))).root());
        final var retained = imported.resolve("example.root", new Rows(5000, new UiBindings.Window(4500, 6, 0, 8))).root();
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 4500, 4501, 4502, 4503, 4504, 4505), retained.getAsJsonArray("children").asList().stream()
                .map(child -> child.getAsJsonObject().get("collection_index").getAsInt()).toList());
        final var replaced = imported.resolve("example.root", new Rows(3, new UiBindings.Window(4500, 6))).root();
        assertEquals(3, replaced.get("collection_size").getAsInt());
        assertEquals(2, replaced.getAsJsonArray("children").get(0).getAsJsonObject().get("collection_index").getAsInt());
    }

    @Test
    void rowDependentCellsCannotUseUniformGridWindows() {
        final var source = UI.replace("\"$cell_size|default\":[18,18]", "\"$cell_size|default\":[\"(#value + 1)\",18]");
        assertThrows(IllegalArgumentException.class,
                () -> program(source).resolve("example.root", new Rows(3, new UiBindings.Window(0, 1))));
        final var conditional = UI.replace("\"$cell_size|default\":[18,18]", """
                "$cell_size|default":[18,18],"variables":{"requires":"(#value > 10)","$cell_size":[20,18]}
                """.strip());
        assertThrows(IllegalArgumentException.class,
                () -> program(conditional).resolve("example.root", new Rows(40, new UiBindings.Window(0, 1))));
    }

    @Test
    void offscreenRowsKeepTheirOnceValues() {
        final var program = program(UI.replace("\"text\":\"#value\"", """
                "text":"#kept","bindings":[{"binding_type":"view",
                  "source_property_name":"(#phase + ':' + #value)",
                  "target_property_name":"#kept","binding_condition":"once"}]
                """.strip()));
        final var retained = new UiRetainedBindings();
        program.resolve("example.root", new Rows(2, new UiBindings.Window(0, 1), retained, "Old"));
        program.resolve("example.root", new Rows(2, new UiBindings.Window(1, 1), retained, "New"));
        final var returned = program.resolve("example.root", new Rows(2, new UiBindings.Window(0, 1), retained, "Latest")).root();
        assertEquals("Old:0", returned.getAsJsonArray("children").get(0).getAsJsonObject()
                .getAsJsonArray("children").get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void windowingCannotRedirectCellsToAnotherSourceRow() {
        final var source = UI.replace("\"item\":{\"type\":\"panel\"", "\"item\":{\"collection_index\":0,\"type\":\"panel\"");
        assertThrows(IllegalArgumentException.class,
                () -> program(source).resolve("example.root", new Rows(3, new UiBindings.Window(1, 1))));
    }

    @Test
    void theAuthoredInventoryGridRetainsItsFixedCellGeometryWhileWindowed() {
        final var program = new ResourcePackStorage(List.of()).getJsonUiProgram();
        final var root = program.resolve("crafting.scroll_grid", new Rows(2000, new UiBindings.Window(1700, 6))).root();
        assertEquals(2000, root.get("collection_size").getAsInt());
        final var children = root.getAsJsonArray("children");
        assertEquals(6, children.size());
        assertEquals(1700, children.get(0).getAsJsonObject().get("collection_index").getAsInt());
        assertEquals(18, root.getAsJsonArray("collection_cell_size").get(0).getAsInt());
        assertEquals(18, root.getAsJsonArray("collection_cell_size").get(1).getAsInt());
    }

    private static JsonUiProgram program(final String source) {
        return new JsonUiProgram(List.of(Map.of("ui/example.json", source.getBytes(StandardCharsets.UTF_8))));
    }

    private record Rows(int count, Window selected, UiRetainedBindings retainedBindings, String phase) implements UiBindings {
        private Rows(final int count, final Window selected) {
            this(count, selected, null, "");
        }

        @Override
        public Map<String, JsonElement> globals() {
            return Map.of("$collection_name", new JsonPrimitive("items"), "#phase", new JsonPrimitive(this.phase),
                    "#recipe_book_total_items", new JsonPrimitive(this.count));
        }

        @Override
        public String defaultCollection() {
            return "items";
        }

        @Override
        public boolean ownsCollection(final String name) {
            return name.equals("items");
        }

        @Override
        public Collection collection(final String name, final Scope parent) {
            return new Collection(IntStream.range(0, this.count).mapToObj(index -> Map.<String, JsonElement>of("#value", new JsonPrimitive(index))).toList(), Map.of());
        }

        @Override
        public Window window(final String key, final String collection, final Scope parent) {
            return this.selected;
        }

        @Override
        public Map<String, JsonElement> variables(final Scope scope) {
            return scope == null ? Map.of() : Map.of("#value", new JsonPrimitive(scope.index()));
        }

        @Override
        public Map<String, JsonElement> bindings(final Scope scope) {
            return this.variables(scope);
        }

        @Override
        public String factoryKey() {
            return "";
        }

        @Override
        public void decorate(final JsonObject node, final JsonObject control, final Map<String, JsonElement> resolved, final Scope scope) { }
    }

}
