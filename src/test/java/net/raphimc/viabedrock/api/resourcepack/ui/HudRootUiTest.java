package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HudRootUiTest {

    @Test
    void retainsOnlyAcceptedVisualChangesAndTheirAncestorLayout() {
        final Map<String, byte[]> nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[
                  {"default":{"type":"label","size":[31,9]}},
                  {"custom_host":{"type":"panel","size":[97,42],"controls":[{"unchanged":{"type":"image","size":[8,8]}}]}},
                  {"renderer":{"type":"custom","renderer":"unsupported"}}
                ]}}
                """));
        final Map<String, byte[]> accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"modifications":[
                  {"array_name":"controls","operation":"insert_back","value":[{"addition":{"type":"image","size":[13,17]}}]}
                ]}}
                """));
        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));
        final var root = new HudRootUi().resolve(program);
        assertNotNull(root);
        final var visuals = visuals(root.getAsJsonObject("root"));
        assertEquals(1, visuals.size());
        assertEquals(13, visuals.getFirst().getAsJsonArray("size").get(0).getAsInt());
        assertEquals(17, visuals.getFirst().getAsJsonArray("size").get(1).getAsInt());
        assertNull(new HudRootUi().resolve(new JsonUiProgram(nativeFiles, List.of())));
    }

    @Test
    void resolvesAcceptedHudNamespaceDefinitionsFromAnotherFile() {
        final var nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[
                  {"default":{"type":"image","size":[8,8]}}
                ]}}
                """));
        final var acceptedFiles = Map.of("ui/custom_hud.json", bytes("""
                {"namespace":"hud","root_panel":{"controls":[
                  {"addition":{"type":"label","size":[23,7]}}
                ]}}
                """));
        final var root = new HudRootUi().resolve(new JsonUiProgram(nativeFiles, List.of(acceptedFiles)));
        assertNotNull(root);
        final var visuals = visuals(root.getAsJsonObject("root"));
        assertEquals(1, visuals.size());
        assertEquals(23, visuals.getFirst().getAsJsonArray("size").get(0).getAsInt());
        assertEquals(7, visuals.getFirst().getAsJsonArray("size").get(1).getAsInt());
    }

    @Test
    void excludesFactoriesAndUnknownControllersWithoutDroppingSupportedSiblings() {
        final var program = new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[
                  {"independent":{"type":"label","size":[11,5]}},
                  {"dynamic":{"type":"label","bindings":[{"binding_name":"#unavailable_controller"}],"size":[29,8]}},
                  {"factory":{"type":"panel","factory":{"name":"hud_title_text_factory","control_name":"hud.title"}}}
                ]},"title":{"type":"label","size":[41,9]}}
                """))));
        final var root = new HudRootUi().resolve(program);
        assertNotNull(root);
        final var visuals = visuals(root.getAsJsonObject("root"));
        assertEquals(1, visuals.size());
        assertEquals(11, visuals.getFirst().getAsJsonArray("size").get(0).getAsInt());
    }

    @Test
    void authoredBossBarControlsReplaceTheNativeBossPanelForPrefixedBars() {
        final var nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[
                  {"boss_health_grid@hud.boss_health_grid":{}}
                ]},
                "boss_health_grid":{"type":"grid","grid_dimension_binding":"#boss_grid_dimension","grid_item_template":"hud.boss_health_panel",
                  "collection_name":"boss_bars","bindings":[{"binding_name":"(not #on_new_death_screen)","binding_name_override":"#visible"}]},
                "boss_health_panel":{"type":"panel","size":[182,20],"controls":[
                  {"boss_name":{"type":"label","text":"#bossName","bindings":[{"binding_name":"#bossName","binding_type":"collection","binding_collection_name":"boss_bars"}]}},
                  {"bar":{"type":"image","texture":"textures/ui/empty_progress_bar"}}
                ],"bindings":[{"binding_name":"#bar_visible","binding_type":"collection","binding_collection_name":"boss_bars","binding_name_override":"#visible"}]}}
                """));
        final var accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","boss_health_panel":{"$prefix":"tip*","bindings":[
                  {"binding_name":"#bossName","binding_type":"collection","binding_collection_name":"boss_bars"},
                  {"binding_type":"view","source_property_name":"((#bossName - $prefix) = #bossName)","target_property_name":"#visible"}]},
                "root_panel":{"modifications":[{"array_name":"controls","operation":"insert_back","value":[{"tips":{"type":"panel",
                  "bindings":[{"binding_name":"#exp_bar_and_text_offset_y","binding_name_override":"#anchored_offset_value_y"}],"controls":[
                  {"grid":{"type":"grid","grid_dimensions":[1,8],"grid_item_template":"hud.tip","collection_name":"boss_bars",
                    "bindings":[{"binding_name":"(not #on_new_death_screen)","binding_name_override":"#visible"}]}}]}}]}]},
                "tip":{"type":"label","$prefix":"tip*","text":"#text","bindings":[
                  {"binding_name":"#bossName","binding_type":"collection","binding_collection_name":"boss_bars"},
                  {"binding_type":"view","source_property_name":"(not ((#bossName - $prefix) = #bossName))","target_property_name":"#visible"},
                  {"binding_type":"view","source_property_name":"(#bossName - ('%.7s' * #bossName))","target_property_name":"#text"}]}}
                """));
        final var names = List.of("tip*100Go!", "Ender Dragon");
        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));

        // The accepted panel owns every cell: it hides prefixed bars and draws the others itself.
        assertEquals(List.of(false, false), HudRootUi.bossBarVisibility(program, names));
        assertEquals(List.of(true, true), HudRootUi.bossBarVisibility(new JsonUiProgram(nativeFiles, List.of()), names));

        final var root = new HudRootUi(names).resolve(program);
        assertNotNull(root);
        final var labels = visuals(root.getAsJsonObject("root")).stream()
                .filter(node -> node.get("type").getAsString().equals("label") && node.get("visible").getAsBoolean())
                .map(node -> node.get("text").getAsString()).toList();
        assertEquals(List.of("Ender Dragon", "Go!"), labels);
        assertNotNull(new HudRootUi().resolve(program), "Authored decorations remain without boss bars");
    }

    @Test
    void anAuthoredBossGridReplacesTheJavaBarWhileUnchangedGridsRetainIt() {
        final var nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[{"boss_health_grid@hud.boss_health_grid":{}}]},
                 "boss_health_grid":{"type":"grid","grid_dimension_binding":"#boss_grid_dimension",
                   "grid_item_template":"hud.ordinary","collection_name":"boss_bars"},
                 "ordinary":{"type":"label","text":"#bossName","bindings":[{"binding_name":"#bossName",
                   "binding_type":"collection","binding_collection_name":"boss_bars"}]}}
                """));
        final var accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","boss_health_grid":{"grid_item_template":"hud.authored"},
                 "authored":{"type":"panel","controls":[{"name@hud.ordinary":{}},
                   {"bar":{"type":"image","texture":"textures/ui/custom_bar","clip_direction":"left","bindings":[
                   {"binding_type":"collection","binding_collection_name":"boss_bars","binding_name":"#progress_percentage",
                     "binding_name_override":"#clip_ratio"}]}}]}}
                """));
        final var names = List.of("Capture the objective");
        assertEquals(List.of(true), HudRootUi.bossBarVisibility(new JsonUiProgram(nativeFiles, List.of()), names));
        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));
        final var root = new HudRootUi(names, List.of(0.25F)).resolve(program);
        assertNotNull(root);
        assertEquals(List.of(0.75F), visuals(root.getAsJsonObject("root")).stream()
                .filter(node -> node.get("type").getAsString().equals("image"))
                .map(node -> node.get("clip_ratio").getAsFloat()).toList());
        assertEquals(List.of("Capture the objective"), visuals(root.getAsJsonObject("root")).stream()
                .filter(node -> node.get("type").getAsString().equals("label"))
                .map(node -> node.get("text").getAsString()).toList());
        assertEquals(List.of(false), HudRootUi.bossBarVisibility(program, names));
    }

    @Test
    void packPanelReplacesNamedSidebarWithRowsItCreates() {
        // Mineville's Earth HUD mounts in root_panel/chat_stack and shows its own rows for the 'earth:hud' sidebar.
        final var nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[
                  {"chat_stack":{"type":"stack_panel","bindings":[{"binding_name":"#editor_chat_offset","binding_name_override":"#offset"}],
                    "controls":[{"chat_panel":{"type":"panel"}}]}}]}}
                """));
        final var accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel/chat_stack":{"controls":[{"card@hud.card":{}}]},
                 "card":{"type":"panel","visible":false,"property_bag":{"#title":""},"bindings":[
                   {"binding_name":"#objective_sidebar_name","binding_name_override":"#title"},
                   {"binding_type":"view","source_property_name":"(#scoreboard_sidebar_visible and (#title / 'earth:hud'))",
                     "target_property_name":"#visible"}],
                   "controls":[{"heads":{"type":"stack_panel","collection_name":"scoreboard_players",
                     "factory":{"name":"player_list_factory","control_name":"hud.head"}}},
                     {"rows":{"type":"stack_panel","collection_name":"scoreboard_players",
                     "factory":{"name":"player_list_factory","control_name":"hud.row"},
                     "bindings":[{"binding_name":"#scoreboard_sidebar_size","binding_type":"global","binding_name_override":"#collection_length"}]}}]},
                 "head":{"type":"custom","renderer":"profile_image_renderer"},
                 "row":{"type":"label","text":"#v","property_bag":{"#v":"","#t":""},"bindings":[
                   {"binding_name":"#player_name_sidebar","binding_type":"collection","binding_collection_name":"scoreboard_players","binding_name_override":"#t"},
                   {"binding_type":"view","source_property_name":"(#t - '~j~')","target_property_name":"#v"}]}}
                """));
        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));
        final var rows = List.of(new ScoreboardUi.Row("~j~No active job", 2), new ScoreboardUi.Row("~j~Miner", 1));
        final var root = new HudRootUi(List.of(), List.of(), "", "", null, new HudRootUi.Sidebar("earth:hud", rows)).resolve(program);
        assertNotNull(root);
        assertEquals(List.of("No active job", "Miner"), shownLabels(root.getAsJsonObject("root")));
        // Factory rows expand without the decoration filter, so a custom renderer row stays out of the root.
        assertFalse(root.toString().contains("\"custom\""));
        final var other = new HudRootUi(List.of(), List.of(), "", "", null, new HudRootUi.Sidebar("lobby", rows)).resolve(program);
        assertTrue(other == null || shownLabels(other.getAsJsonObject("root")).isEmpty());
    }

    @Test
    void theNativeSidebarMountStaysWithTheScoreboardScene() {
        // Lifeboat restyles scoreboard_sidebar; the HUD root drew its rows a second time below the sidebar scene.
        final var nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[{"sidebar@scoreboard.scoreboard_sidebar":{}}]}}
                """), "ui/scoreboards.json", bytes("""
                {"namespace":"scoreboard","scoreboard_sidebar":{"type":"panel"}}
                """));
        final var accepted = Map.of("ui/scoreboards.json", bytes("""
                {"namespace":"scoreboard","scoreboard_sidebar":{"type":"panel","controls":[{"rows":{"type":"stack_panel",
                  "collection_name":"scoreboard_players","factory":{"name":"player_list_factory","control_name":"scoreboard.row"}}}]},
                 "row":{"type":"label","text":"#player_name_sidebar","bindings":[{"binding_name":"#player_name_sidebar",
                   "binding_type":"collection","binding_collection_name":"scoreboard_players"}]}}
                """));
        final var root = new HudRootUi(List.of(), List.of(), "", "", null,
                new HudRootUi.Sidebar("Skywars", List.of(new ScoreboardUi.Row("Team: Yellow", 1))))
                .resolve(new JsonUiProgram(nativeFiles, List.of(accepted)));
        assertTrue(root == null || shownLabels(root.getAsJsonObject("root")).isEmpty());
    }

    private static List<String> shownLabels(final JsonObject node) {
        if (node.has("visible") && !node.get("visible").getAsBoolean()) {
            return List.of();
        }
        final var result = new ArrayList<String>();
        if (node.get("type").getAsString().equals("label")) {
            result.add(node.get("text").getAsString());
        }
        if (node.has("children")) {
            for (final var child : node.getAsJsonArray("children")) {
                result.addAll(shownLabels(child.getAsJsonObject()));
            }
        }
        return result;
    }

    @Test
    void aRestyledBarInsideTheNativeBossPanelReplacesTheJavaBar() {
        final var nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","root_panel":{"type":"panel","controls":[{"boss_health_grid@hud.boss_health_grid":{}}]},
                 "boss_health_grid":{"type":"grid","grid_dimension_binding":"#boss_grid_dimension",
                   "grid_item_template":"hud.boss_health_panel","collection_name":"boss_bars"},
                 "boss_health_panel":{"type":"panel","controls":[{"bar@hud.filled_bar":{}}]},
                 "filled_bar":{"type":"image","texture":"textures/ui/pink_progress","clip_direction":"left","bindings":[
                   {"binding_type":"collection","binding_collection_name":"boss_bars","binding_name":"#progress_percentage",
                     "binding_name_override":"#clip_ratio"}]}}
                """));
        final var accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","filled_bar":{"texture":"textures/ui/server/cyan_progress"}}
                """));
        final var names = List.of("Lobby");
        assertEquals(List.of(true), HudRootUi.bossBarVisibility(new JsonUiProgram(nativeFiles, List.of()), names));
        assertNull(new HudRootUi(names).resolve(new JsonUiProgram(nativeFiles, List.of())));

        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));
        assertEquals(List.of(false), HudRootUi.bossBarVisibility(program, names));
        final var root = new HudRootUi(names, List.of(0.5F)).resolve(program);
        assertNotNull(root);
        final var bars = visuals(root.getAsJsonObject("root")).stream()
                .filter(node -> node.get("type").getAsString().equals("image")).toList();
        assertEquals(1, bars.size());
        assertEquals(JsonUiProgram.textureId("textures/ui/server/cyan_progress"), bars.getFirst().get("texture").getAsString());
        assertEquals(0.5F, bars.getFirst().get("clip_ratio").getAsFloat());
    }

    @Test
    void anAuthoredScreenBackgroundKeepsTheLastPrefixedTitleThroughUnrelatedTitles() {
        final Map<String, byte[]> nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","hud_screen":{"type":"screen","$screen_content":"hud.root_panel"},
                 "root_panel":{"type":"panel","controls":[{"default":{"type":"label","size":[31,9]}}]}}
                """));
        // Mirrors an accepted MegaSMP objective panel, including the trailing comma it ships.
        final Map<String, byte[]> accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","hud_screen":{"$screen_bg_content":"objective.root"}}
                """), "ui/objective.json", bytes("""
                {"namespace":"objective","root":{"type":"panel","controls":[
                  {"data":{"type":"panel","size":[0,0],"bindings":[
                    {"binding_name":"#hud_title_text_string"},
                    {"binding_name":"#hud_title_text_string","binding_name_override":"#kept","binding_condition":"visibility_changed"},
                    {"binding_type":"view","target_property_name":"#visible","source_property_name":
                      "(not (#hud_title_text_string = #kept) and not ((#hud_title_text_string - '%obj%') = #hud_title_text_string))"}]}},
                  {"text":{"type":"label","font_scale_factor":0.5,"text":"#shown","bindings":[
                    {"binding_type":"view","source_control_name":"data","resolve_sibling_scope":true,
                      "source_property_name":"#kept","target_property_name":"#kept"},
                    {"binding_type":"view","source_property_name":"(#kept - '%obj%')","target_property_name":"#shown"},
                    {"binding_type":"view","source_property_name":"(not (#kept = ''))","target_property_name":"#visible"}]}},
                ]}}
                """));
        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));
        final var state = new UiRetainedBindings();
        assertEquals(List.of("Chop 5 logs"), shownText(program, "%obj%Chop 5 logs", state));
        assertEquals(0.5F, shownLabels(program, "%obj%Chop 5 logs", state).getFirst().get("font_scale_factor").getAsFloat());
        assertEquals(List.of("Chop 5 logs"), shownText(program, "%note%Welcome back", state));
        assertEquals(List.of("Chop 5 logs"), shownText(program, "Arena opens", state));
        assertEquals(List.of("Sell them in /shop"), shownText(program, "%obj%Sell them in /shop", state));
        assertEquals(List.of(), shownText(program, "Arena opens", new UiRetainedBindings()));
    }

    @Test
    void aPersistentOnceControlKeepsTheInitialEmptyTitleWhileAlwaysFollowsUpdates() {
        // The installed native A/B/C pair: ONCE consumes the valid empty initial title and stays empty.
        final Map<String, byte[]> nativeFiles = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","hud_screen":{"type":"screen","$screen_content":"hud.root_panel"},
                 "root_panel":{"type":"panel","controls":[{"default":{"type":"label","size":[31,9]}}]}}
                """));
        final Map<String, byte[]> accepted = Map.of("ui/hud_screen.json", bytes("""
                {"namespace":"hud","hud_screen":{"$screen_bg_content":"observer.root"}}
                """), "ui/observer.json", bytes("""
                {"namespace":"observer","root":{"type":"panel","controls":[
                  {"once":{"type":"label","font_scale_factor":1,"text":"#once","bindings":[
                    {"binding_name":"#hud_title_text_string","binding_name_override":"#once","binding_condition":"once"}]}},
                  {"always":{"type":"label","font_scale_factor":2,"text":"#always","bindings":[
                    {"binding_name":"#hud_title_text_string","binding_name_override":"#always","binding_condition":"always"}]}}]}}
                """));
        final var program = new JsonUiProgram(nativeFiles, List.of(accepted));
        final var state = new UiRetainedBindings();
        // An all-empty root presents nothing, but its controls still evaluate their bindings.
        new HudRootUi(List.of(), List.of(), "", "", state).resolve(program);
        for (final String title : List.of("A", "B", "C")) {
            assertEquals(List.of("", title), shownText(program, title, state));
            assertEquals(List.of("", title), shownText(program, title, UiRetainedBindings.fromJson(state.toJson())));
        }
        assertEquals(List.of("A", "A"), shownText(program, "A", new UiRetainedBindings()));
    }

    private static List<String> shownText(final JsonUiProgram program, final String title, final UiRetainedBindings state) {
        return shownLabels(program, title, state).stream().map(node -> node.get("text").getAsString()).toList();
    }

    private static List<JsonObject> shownLabels(final JsonUiProgram program, final String title, final UiRetainedBindings state) {
        final var root = new HudRootUi(List.of(), List.of(), title, "", state).resolve(program);
        assertNotNull(root);
        return visuals(root.getAsJsonObject("root")).stream()
                .filter(node -> node.get("type").getAsString().equals("label") && node.get("visible").getAsBoolean()
                        && node.has("font_scale_factor"))
                .toList();
    }

    private static byte[] bytes(final String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static List<JsonObject> visuals(final JsonObject root) {
        final var result = new ArrayList<JsonObject>();
        if (root.get("type").getAsString().equals("label") || root.get("type").getAsString().equals("image")) {
            result.add(root);
        }
        if (root.has("children")) {
            for (final var child : root.getAsJsonArray("children")) {
                result.addAll(visuals(child.getAsJsonObject()));
            }
        }
        return result;
    }

}
