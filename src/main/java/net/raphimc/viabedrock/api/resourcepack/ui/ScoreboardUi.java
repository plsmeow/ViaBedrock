/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The sidebar controller supplies raw names to authored bindings before text formatting. */
public final class ScoreboardUi extends HudFactoryUi {

    private static final String PLAYERS = "scoreboard_players";
    /** The native sidebar draws names and scores as two parallel collections over the same rows. */
    private static final String SCORES = "scoreboard_scores";
    private final List<Map<String, JsonElement>> rows;

    public ScoreboardUi(final String title, final List<Row> rows) {
        // The sidebar controller publishes its visibility too; Lifeboat's panel binds #visible to it.
        // Its background opacities follow the default HUD text background opacity of 0.6. Native 1.26.60.5 lets
        // 0.52 of the sky through the vanilla sidebar body and 0.21 through its title row, which also draws the
        // body, so the body is 0.48 and the title layer 0.6. Unbound, both drew opaque black on SunRealms.
        super("", "", Map.of("#objective_sidebar_name", new JsonPrimitive(title),
                "#scoreboard_sidebar_size", new JsonPrimitive(rows.size()),
                "#scoreboard_sidebar_visible", new JsonPrimitive(true),
                "#objective_background_opacity", new JsonPrimitive(0.48),
                "#scoreboard_objective_background_opacity", new JsonPrimitive(0.6)));
        if (rows.size() > ServerFormUi.MAX_BUTTONS) {
            throw new IllegalArgumentException("Too many sidebar rows");
        }
        this.rows = rows.stream().map(row -> Map.<String, JsonElement>of(
                "#player_name_sidebar", new JsonPrimitive(row.name()),
                "#player_score_sidebar", new JsonPrimitive(row.score()))).toList();
    }

    @Override
    public JsonObject resolve(final JsonUiProgram program) {
        try {
            final String host = program.hudSidebarTemplate();
            if (host == null || host.equals("scoreboard.scoreboard_sidebar") && !program.customizes("ui/scoreboards.json")) {
                return null;
            }
            final var resolution = program.resolve(host, this);
            if (resolution.root() == null || !resolution.missingTemplates().isEmpty()) {
                return null;
            }
            final JsonObject scene = new JsonObject();
            scene.addProperty("format", 1);
            scene.add("root", resolution.root());
            return scene.toString().getBytes(StandardCharsets.UTF_8).length <= JsonUiProgram.MAX_PAYLOAD_BYTES ? scene : null;
        } catch (final RuntimeException unsupported) {
            return null;
        }
    }

    @Override
    public boolean ownsCollection(final String name) {
        return PLAYERS.equals(name) || SCORES.equals(name);
    }

    @Override
    public Collection collection(final String name, final Scope parent) {
        return this.ownsCollection(name) ? new Collection(this.rows, this.globals()) : super.collection(name, parent);
    }

    @Override
    public Map<String, JsonElement> bindings(final Scope scope) {
        if (scope == null || !this.ownsCollection(scope.collection()) || scope.index() < 0 || scope.index() >= this.rows.size()) {
            return super.bindings(scope);
        }
        final Map<String, JsonElement> values = new HashMap<>(this.globals());
        values.putAll(this.rows.get(scope.index()));
        return values;
    }

    public record Row(String name, int score) { }

}
