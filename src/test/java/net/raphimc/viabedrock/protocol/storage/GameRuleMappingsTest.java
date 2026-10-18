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
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GameRuleMappingsTest {

    @Test
    void mapsOnlyEditableRulesWithCompatibleJavaTypes() {
        final List<GameRule> rules = List.of(
                new GameRule("doDayLightCycle", true, false),
                new GameRule("randomTickSpeed", true, 4),
                new GameRule("keepInventory", false, true),
                new GameRule("customRule", true, true));

        assertEquals(Map.of("minecraft:advance_time", "false", "minecraft:random_tick_speed", "4"),
                GameRuleMappings.toJavaValues(rules));
    }

    @Test
    void acceptsOnlyKnownEditableRuleChangesWithValidValues() {
        final GameRule rule = new GameRule("doDayLightCycle", true, true);
        final Map<String, GameRule> rules = Map.of("dodaylightcycle", rule);

        assertEquals("/gamerule doDayLightCycle false",
                GameRuleMappings.command(rules, "minecraft:advance_time", "false"));
        assertNull(GameRuleMappings.command(rules, "minecraft:advance_time", "false; stop"));
        assertNull(GameRuleMappings.command(rules, "minecraft:keep_inventory", "false"));
        assertNull(GameRuleMappings.command(Map.of("dodaylightcycle", new GameRule("doDayLightCycle", false, true)),
                "minecraft:advance_time", "false"));
    }

    @Test
    void playerWaypointsIntRuleBacksTheJavaLocatorBarSwitch() {
        assertEquals(Map.of("minecraft:locator_bar", "false"),
                GameRuleMappings.toJavaValues(List.of(new GameRule("playerWaypoints", true, 0), new GameRule("locatorBar", true, true))));
        assertEquals(Map.of("minecraft:locator_bar", "true"),
                GameRuleMappings.toJavaValues(List.of(new GameRule("playerWaypoints", true, 1))));
        assertEquals(Map.of(), GameRuleMappings.toJavaValues(List.of(new GameRule("playerWaypoints", true, 2))));

        final Map<String, GameRule> rules = Map.of("playerwaypoints", new GameRule("playerWaypoints", true, 1));
        assertEquals("/gamerule playerWaypoints 0", GameRuleMappings.command(rules, "minecraft:locator_bar", "false"));
        assertEquals("/gamerule playerWaypoints 1", GameRuleMappings.command(rules, "minecraft:locator_bar", "true"));
        assertNull(GameRuleMappings.command(rules, "minecraft:locator_bar", "1"));
    }

}
