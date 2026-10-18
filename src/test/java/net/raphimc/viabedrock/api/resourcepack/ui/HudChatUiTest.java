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

class HudChatUiTest {

    private static final String VANILLA_CHAT = """
            {"namespace":"hud",
             "chat_wait":{"anim_type":"wait","duration":"$chat_item_lifetime"},
             "chat_label":{"type":"label","text":"#text","anims":["@hud.chat_wait"],"bindings":[
               {"binding_name":"#chat_text","binding_name_override":"#text","binding_type":"collection","binding_collection_name":"chat_text_grid"}]},
             "chat_grid_item":{"type":"panel","controls":[{"chat_text@hud.chat_label":{}}]},
             "chat_panel":{"type":"panel","controls":[{"stack_panel":{"type":"stack_panel",
               "factory":{"name":"chat_item_factory","control_ids":{"chat_item":"chat_item@hud.chat_grid_item"}}}}]},
             "root_panel":{"type":"panel","controls":[{"chat_stack":{"type":"stack_panel","controls":[
               {"padding":{"type":"panel"}},{"chat_panel@hud.chat_panel":{}}]}}]}}
            """;

    @Test
    void filteredFactoryEventsKeepIndependentTextAndOrdinaryChatRemainsVisible() {
        final var program = program();
        final var first = HudChatUi.instance(1, "event:First");
        final var second = HudChatUi.instance(2, "event:Second");
        final var controller = new HudChatUi("event:Second", List.of(first, second));
        assertFalse(controller.javaVisible(program));
        assertTrue(new HudChatUi("Ordinary chat", List.of()).javaVisible(program));
        final var scene = controller.resolve(program);
        assertTrue(HudChatUi.hasContent(scene));
        final List<String> labels = new ArrayList<>();
        labels(scene.getAsJsonObject("root"), labels);
        assertEquals(List.of("First", "Second"), labels);
    }

    @Test
    void consecutiveEventsOnOneProgramEachResolveTheirOwnText() {
        // The factory host search is cached per program; every event must still expand its own instances.
        final var program = program();
        for (final String text : List.of("First", "Second", "First")) {
            final var scene = new HudChatUi("event:" + text, List.of(HudChatUi.instance(1, "event:" + text))).resolve(program);
            final List<String> labels = new ArrayList<>();
            labels(scene.getAsJsonObject("root"), labels);
            assertEquals(List.of(text), labels);
        }
    }

    @Test
    void anIntentionallyEmptyFactoryIsSupportedWhileAnUnresolvedFactoryFallsBack() {
        final var controller = new HudChatUi("Ordinary chat", List.of(HudChatUi.instance(1, "Ordinary chat")));
        final var empty = controller.resolve(program());
        assertNotNull(empty);
        assertFalse(HudChatUi.hasContent(empty));
        assertNull(controller.resolve(new JsonUiProgram(List.of())));
        assertTrue(controller.javaVisible(new JsonUiProgram(List.of())));
    }

    @Test
    void eachHostKeepsOnlyItsNewestAllowedNotificationCreations() {
        final var controller = new HudChatUi("event:Second", List.of(
                HudChatUi.instance(1, "event:First"), HudChatUi.instance(2, "event:Second")));
        final var scene = controller.resolve(program(1));
        final List<String> labels = new ArrayList<>();
        labels(scene.getAsJsonObject("root"), labels);
        assertEquals(List.of("Second"), labels);
    }

    @Test
    void ordinaryChatStaysVisibleWhenPackRowOnlyFiltersToastText() {
        final var program = new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud",
                 "chat_label":{"type":"label","text":"#text","bindings":[
                   {"binding_name":"#chat_text","binding_name_override":"#text","binding_type":"collection","binding_collection_name":"chat_text_grid"}]},
                 "chat_grid_item":{"type":"panel","controls":[{"chat_text@hud.chat_label":{"bindings":[
                   {"binding_type":"view","source_property_name":"(not(('%.7s' * #text) = '%toast%'))","target_property_name":"#visible"}]}}]}}
                """.getBytes(StandardCharsets.UTF_8))));
        assertTrue(new HudChatUi("You do not have the permission to do that.", List.of()).javaVisible(program));
        assertFalse(new HudChatUi("%toast%cCoins received", List.of()).javaVisible(program));
    }

    @Test
    void replacementChatAndKillfeedHostsShareEachEventAfterVanillaChatIsRemoved() {
        final var program = new JsonUiProgram(Map.of("ui/hud_screen.json", VANILLA_CHAT.getBytes(StandardCharsets.UTF_8)),
                List.of(Map.of("ui/hud_screen.json", """
                        {"namespace":"hud",
                         "root_panel":{"modifications":[{"array_name":"controls","operation":"insert_front","value":[
                           {"kills@hud.kill_feed":{}},{"custom_chat@hud.custom_chat":{}}]}]},
                         "root_panel/chat_stack":{"modifications":[{"control_name":"chat_panel","operation":"remove"}]},
                         "chat_label":{"visible":false},
                         "custom_chat":{"type":"panel","controls":[{"rows":{"type":"stack_panel",
                           "factory":{"name":"chat_item_factory","control_ids":{"chat_item":"chat_item@hud.custom_row"}}}}]},
                         "custom_row@hud.chat_grid_item":{"controls":[{"chat_text@chat_label":{"visible":true,"bindings":[
                           {"binding_type":"view","source_property_name":"(not (('%.6s' * #text) = 'killf.'))","target_property_name":"#visible"}]}}]},
                         "kill_feed":{"type":"stack_panel","factory":{"name":"chat_item_factory","control_ids":{"chat_item":"chat_item@hud.kill_row"}}},
                         "kill_row":{"type":"label","text":"#victim","bindings":[
                           {"binding_type":"view","source_control_name":"chat_label","source_property_name":"#text","target_property_name":"#text"},
                           {"binding_type":"view","source_property_name":"(#text - 'killf.')","target_property_name":"#victim"},
                           {"binding_type":"view","source_property_name":"(('%.6s' * #text) = 'killf.')","target_property_name":"#visible"}]}}
                        """.getBytes(StandardCharsets.UTF_8))));
        for (final String text : List.of("Player: hello", "killf.Victim")) {
            final var controller = new HudChatUi(text, List.of(HudChatUi.instance(1, text)));
            assertFalse(controller.javaVisible(program));
            final List<String> labels = new ArrayList<>();
            labels(controller.resolve(program).getAsJsonObject("root"), labels);
            assertEquals(List.of(text.startsWith("killf.") ? "Victim" : text), labels);
        }
        // Rows inheriting chat_label keep the native default 10-second chat lifetime before fading.
        final var row = new HudChatUi("Player: hello", List.of(HudChatUi.instance(1, "Player: hello"))).resolve(program).toString();
        assertTrue(row.contains("\"anim_type\":\"wait\",\"duration\":10"), row);
    }

    @Test
    void javaChatAloneShowsVanillaChatRowsThatPacksRestyle() {
        final var program = new JsonUiProgram(Map.of("ui/hud_screen.json", VANILLA_CHAT.getBytes(StandardCharsets.UTF_8)),
                List.of(Map.of("ui/hud_screen.json", """
                        {"namespace":"hud",
                         "chat_grid_item":{"controls":[{"chat_text@hud.chat_label":{"bindings":[
                           {"binding_type":"view","source_property_name":"(not(('%.7s' * #text) = '%toast%'))","target_property_name":"#visible"}]}}]}}
                        """.getBytes(StandardCharsets.UTF_8))));
        final var ordinary = new HudChatUi("Player: hello", List.of(HudChatUi.instance(1, "Player: hello")));
        assertTrue(ordinary.javaVisible(program));
        final var scene = ordinary.resolve(program);
        assertNotNull(scene);
        assertFalse(HudChatUi.hasContent(scene));
    }

    private static JsonUiProgram program() {
        return program(15);
    }

    private static JsonUiProgram program(final int limit) {
        return new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root_panel":{"type":"panel","controls":[
                  {"events":{"type":"panel","factory":{"name":"chat_item_factory","max_children_size":%s,"control_ids":{"chat_item":"hud.event"}}}}]},
                 "chat_grid_item":{"type":"label","text":"#text","bindings":[
                   {"binding_name":"#chat_text","binding_name_override":"#text"},
                   {"binding_type":"view","source_property_name":"((#text - 'event:') = #text)","target_property_name":"#visible"}]},
                 "event":{"ignored":"$absent_optional_flag","type":"label","text":"#caption","bindings":[
                   {"binding_name":"#chat_text","binding_name_override":"#text"},
                   {"binding_type":"view","source_property_name":"(#text - 'event:')","target_property_name":"#caption"},
                   {"binding_type":"view","source_property_name":"(not ((#chat_text - 'event:') = #chat_text))","target_property_name":"#visible"}]}}
                """.formatted(limit).getBytes(StandardCharsets.UTF_8))));
    }

    private static void labels(final JsonObject node, final List<String> labels) {
        if (node.has("visible") && !node.get("visible").getAsBoolean()) {
            return;
        }
        if (node.has("text") && "label".equals(JsonUiProgram.string(node, "type"))) {
            labels.add(node.get("text").getAsString());
        }
        for (final var child : node.getAsJsonArray("children")) {
            labels(child.getAsJsonObject(), labels);
        }
    }

}
