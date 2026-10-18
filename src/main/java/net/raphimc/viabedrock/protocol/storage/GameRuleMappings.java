/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import net.raphimc.viabedrock.protocol.model.GameRule;

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class GameRuleMappings {

    private static final Map<String, String> BEDROCK_TO_JAVA = Map.ofEntries(
            Map.entry("commandblockoutput", "command_block_output"),
            Map.entry("commandblocksenabled", "command_blocks_work"),
            Map.entry("dodaylightcycle", "advance_time"),
            Map.entry("doweathercycle", "advance_weather"),
            Map.entry("dotiledrops", "block_drops"),
            Map.entry("doentitydrops", "entity_drops"),
            Map.entry("domobloot", "mob_drops"),
            Map.entry("domobspawning", "spawn_mobs"),
            Map.entry("drowningdamage", "drowning_damage"),
            Map.entry("falldamage", "fall_damage"),
            Map.entry("firedamage", "fire_damage"),
            Map.entry("freezedamage", "freeze_damage"),
            Map.entry("doimmediaterespawn", "immediate_respawn"),
            Map.entry("keepinventory", "keep_inventory"),
            Map.entry("dolimitedcrafting", "limited_crafting"),
            Map.entry("mobgriefing", "mob_griefing"),
            Map.entry("naturalregeneration", "natural_health_regeneration"),
            Map.entry("playerssleepingpercentage", "players_sleeping_percentage"),
            Map.entry("playerwaypoints", "locator_bar"),
            Map.entry("projectilescanbreakblocks", "projectiles_can_break_blocks"),
            Map.entry("pvp", "pvp"),
            Map.entry("randomtickspeed", "random_tick_speed"),
            Map.entry("sendcommandfeedback", "send_command_feedback"),
            Map.entry("showdeathmessages", "show_death_messages"),
            Map.entry("spawnradius", "respawn_radius"),
            Map.entry("tntexplodes", "tnt_explodes"),
            Map.entry("tntexplosiondropdecay", "tnt_explosion_drop_decay")
    );

    // Bedrock 1.26.60.5 registers playerWaypoints as an int rule that accepts only 0 (off) and 1 (on).
    // It replaced the legacy locatorBar boolean, which the game rule registry migrates on load.
    private static final String PLAYER_WAYPOINTS = "playerwaypoints";

    private static final Map<String, String> JAVA_TO_BEDROCK = BEDROCK_TO_JAVA.entrySet().stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(entry -> "minecraft:" + entry.getValue(), Map.Entry::getKey));

    static Map<String, String> toJavaValues(final Collection<GameRule> gameRules) {
        final Map<String, String> values = new HashMap<>();
        for (GameRule rule : gameRules) {
            final String bedrockName = rule.name().toLowerCase(Locale.ROOT);
            final String javaName = BEDROCK_TO_JAVA.get(bedrockName);
            if (javaName == null || !rule.editable()) {
                continue;
            }
            if (bedrockName.equals(PLAYER_WAYPOINTS)) {
                if (rule.value() instanceof Integer enabled && (enabled == 0 || enabled == 1)) {
                    values.put("minecraft:" + javaName, Boolean.toString(enabled == 1));
                }
            } else if (rule.value() instanceof Boolean || rule.value() instanceof Integer) {
                values.put("minecraft:" + javaName, rule.value().toString());
            }
        }
        return values;
    }

    static String command(final Map<String, GameRule> gameRules, final String javaName, final String value) {
        final String bedrockName = JAVA_TO_BEDROCK.get(javaName);
        final GameRule rule = gameRules.get(bedrockName);
        if (rule == null || !rule.editable()) {
            return null;
        }
        if (PLAYER_WAYPOINTS.equals(bedrockName)) {
            if (!(rule.value() instanceof Integer) || !validValue(Boolean.FALSE, value)) {
                return null;
            }
            return "/gamerule " + rule.name() + " " + ("true".equals(value) ? 1 : 0);
        }
        if (!validValue(rule.value(), value)) {
            return null;
        }
        return "/gamerule " + rule.name() + " " + value;
    }

    private static boolean validValue(final Object currentValue, final String value) {
        if (currentValue instanceof Boolean) {
            return "true".equals(value) || "false".equals(value);
        }
        if (currentValue instanceof Integer) {
            try {
                Integer.parseInt(value);
                return true;
            } catch (final NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    private GameRuleMappings() {
    }

}
