/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HudFactoryUiTest {

    @Test
    void screenBackgroundFactoriesPresentImagesWhileRoutingTextStaysHidden() {
        final var program = new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","hud_screen":{"type":"screen","$screen_bg_content":"hud.background","$screen_content":"hud.root_panel"},
                 "background":{"type":"panel","factory":{"name":"hud_actionbar_text_factory",
                   "control_ids":{"hud_actionbar_text":"hud.image"}}},
                 "image":{"type":"image","texture":"textures/ui/crosshair","ignored":"(not ($actionbar_text = 'route.crosshair'))"},
                 "root_panel":{"type":"panel","factory":{"name":"hud_actionbar_text_factory",
                   "control_ids":{"hud_actionbar_text":"hud.label"}}},
                 "label":{"type":"label","text":"$actionbar_text","$visible|default":true,
                   "variables":[{"requires":"(($actionbar_text > 'route.') and ($actionbar_text < 'route/'))","$visible":false}],
                   "visible":"$visible"}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var routed = new HudActionbarUi("route.crosshair").resolve(program);
        assertNotNull(routed);
        final var visuals = new ArrayList<JsonObject>();
        collect(routed.getAsJsonObject("root"), visuals);
        assertEquals(List.of("image"), visuals.stream().map(node -> node.get("type").getAsString()).toList());
        assertTrue(visuals.getFirst().has("texture"));
        final var ordinary = new HudActionbarUi("Ordinary message").resolve(program);
        visuals.clear();
        collect(ordinary.getAsJsonObject("root"), visuals);
        assertEquals(List.of("Ordinary message"), visuals.stream().map(node -> node.get("text").getAsString()).toList());
    }

    @Test
    void aTrailingCommaInTheAcceptedHudStillRoutesPrefixedTitlesAwayFromTheTitleFactory() {
        final var program = new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","hud_screen":{"type":"screen","$screen_content":"hud.root_panel"},
                 "root_panel":{"type":"panel","controls":[
                   {"titles":{"type":"panel","factory":{"name":"hud_title_text_factory","control_ids":{"hud_title_text":"hud.title"}}}},
                   {"routes":{"type":"panel","controls":[{"note":{"type":"panel"}},]}},
                 ]},
                 "title":{"type":"label","text":"#text","bindings":[
                   {"binding_name":"#hud_title_text_string","binding_name_override":"#text"},
                   {"binding_type":"view","source_property_name":"(not (#text = '') and ((#text < '%') or (#text > '&')))","target_property_name":"#visible"}]}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var routed = new HudTitleUi("%obj%Chop 5 logs", "", 10, 70, 20).resolve(program);
        assertNotNull(routed, "A resolved scene replaces the Java title");
        final var visuals = new ArrayList<JsonObject>();
        collect(routed.getAsJsonObject("root"), visuals);
        assertEquals(List.of(), visuals);
        final var ordinary = new HudTitleUi("Welcome", "", 10, 70, 20).resolve(program);
        visuals.clear();
        collect(ordinary.getAsJsonObject("root"), visuals);
        assertEquals(List.of("Welcome"), visuals.stream().map(node -> node.get("text").getAsString()).toList());
    }

    @Test
    void onceKeepsTheFactoryCreationSubtitleUntilAnotherTitleCreatesTheFactory() {
        // The installed native observer fixture: subtitle-only updates keep ONCE, a new title starts it again.
        final var program = new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","hud_screen":{"type":"screen","$screen_content":"hud.root_panel"},
                 "root_panel":{"type":"panel","controls":[
                   {"titles":{"type":"panel","factory":{"name":"hud_title_text_factory","control_ids":{"hud_title_text":"hud.title"}}}}]},
                 "title":{"type":"panel","controls":[
                   {"once":{"type":"label","text":"#once","bindings":[
                     {"binding_name":"#hud_subtitle_text_string","binding_name_override":"#once","binding_condition":"once"}]}},
                   {"always":{"type":"label","text":"#always","bindings":[
                     {"binding_name":"#hud_subtitle_text_string","binding_name_override":"#always","binding_condition":"always"}]}}]}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var factory = new UiRetainedBindings();
        assertEquals(List.of("A", "A"), labels(new HudTitleUi("ONE", "A", 10, 70, 20, factory).resolve(program)));
        assertEquals(List.of("A", "BBBBBBBB"), labels(new HudTitleUi("ONE", "BBBBBBBB", 10, 70, 20, factory).resolve(program)));
        final var replacement = new UiRetainedBindings();
        assertEquals(List.of("", ""), labels(new HudTitleUi("TWO", "", 10, 70, 20, replacement).resolve(program)));
        assertEquals(List.of("", "CC"), labels(new HudTitleUi("TWO", "CC", 10, 70, 20, replacement).resolve(program)));
        // The frontend resolves from a snapshot of the same factory state.
        assertEquals(List.of("", "EEEE"), labels(new HudTitleUi("TWO", "EEEE", 10, 70, 20,
                UiRetainedBindings.fromJson(replacement.toJson())).resolve(program)));
    }

    private static List<String> labels(final JsonObject scene) {
        assertNotNull(scene);
        final var visuals = new ArrayList<JsonObject>();
        collect(scene.getAsJsonObject("root"), visuals);
        return visuals.stream().map(node -> node.get("text").getAsString()).toList();
    }

    private static void collect(final JsonObject node, final List<JsonObject> result) {
        if (node.get("type").getAsString().equals("label") || node.get("type").getAsString().equals("image")) {
            result.add(node);
        }
        for (final var child : node.getAsJsonArray("children")) {
            collect(child.getAsJsonObject(), result);
        }
    }

}
