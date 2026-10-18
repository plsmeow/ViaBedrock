/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model.recipe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RecipeMolangExpressionTest {

    @Test
    void evaluatesExpressionsAroundTheNativeTagQueries() {
        final var tags = Set.of("minecraft:logs", "minecraft:logs_that_burn");
        assertTrue(RecipeMolangExpression.compile("query.any_tag('minecraft:planks','minecraft:logs')").orElseThrow().matches(tags));
        assertTrue(RecipeMolangExpression.compile("query.all_tags('minecraft:logs','minecraft:logs_that_burn')").orElseThrow().matches(tags));
        assertFalse(RecipeMolangExpression.compile("query.all_tags('minecraft:logs','minecraft:planks')").orElseThrow().matches(tags));
        assertTrue(RecipeMolangExpression.compile("(1+2)*3==9").orElseThrow().matches(Set.of()));
        assertTrue(RecipeMolangExpression.compile("!q.any_tag('minecraft:planks')").orElseThrow().matches(tags));
        assertFalse(RecipeMolangExpression.compile("q.any_tag('minecraft:planks') ? 2 : 0").orElseThrow().matches(tags));
    }

    @Test
    void rejectsUnavailableQueriesBeforeEvaluatingAnyBranch() {
        for (final String expression : List.of("!q.is_sneaking", "1 || q.is_sneaking", "0 ? query.frame_alpha : 1",
                "query.is_item_name_any('minecraft:oak_log')", "query.any_tag()", "query.all_tags('minecraft:logs',)")) {
            assertTrue(RecipeMolangExpression.compile(expression).isEmpty(), expression);
        }
        assertTrue(RecipeMolangExpression.compile("query.any_tag('minecraft:planks') || 1").orElseThrow().matches(Set.of()));
    }

    @Test
    void keepsEvaluationStateLocalToEachConstructedSource() {
        final var expression = RecipeMolangExpression.compile("t.x=0;t.x=t.x+1;return t.x==1;").orElseThrow();
        assertTrue(expression.matches(Set.of()));
        assertTrue(expression.matches(Set.of()));
        assertFalse(RecipeMolangExpression.compile("t.x=t.x+1;return t.x==1;").orElseThrow().matches(Set.of()));
        assertFalse(RecipeMolangExpression.compile("v.x=2;return v.x;").orElseThrow().matches(Set.of()));
        assertTrue(RecipeMolangExpression.compile("t.tag='test:actual';return q.any_tag(t.tag);").orElseThrow().matches(Set.of("test:actual")));
    }

    @Test
    void shortCircuitsTagArgumentsAndPreservesLiteralCase() {
        final var expression = RecipeMolangExpression.compile(
                "t.x=0;t.found=Q.AnY_tAg('TEST:Exact',(t.x=t.x+1));return t.found && t.x==0;").orElseThrow();
        assertTrue(RecipeMolangExpression.compile("t.x=0;return q.any_tag('TEST:Exact',t.x=t.x+1);").isEmpty());
        assertTrue(expression.matches(Set.of("TEST:Exact")));
        assertFalse(expression.matches(Set.of("test:exact")));
        assertFalse(RecipeMolangExpression.compile("QUERY.ALL_TAGS('TEST:Exact')").orElseThrow().matches(Set.of("test:exact")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_MIXED_DESCRIPTOR_COUNTER", matches = ".+")
    void matchesPacketCreatedNativeMolangPredicates() throws Exception {
        final var fixture = fixture("STACKANVIL_NATIVE_MIXED_DESCRIPTOR_COUNTER");
        final var tags = tags(fixture);
        int compared = 0;
        for (final var entry : fixture.getAsJsonArray("mixedCounterControls")) {
            final var row = entry.getAsJsonObject();
            final var descriptor = row.getAsJsonObject("input").getAsJsonArray("descriptors").get(1).getAsJsonObject();
            if (!descriptor.has("tags")) {
                continue;
            }
            final var expression = RecipeMolangExpression.compile(descriptor.get("tags").getAsString());
            for (final var candidate : row.getAsJsonArray("matches")) {
                final var expected = candidate.getAsJsonObject();
                assertEquals(expected.getAsJsonArray("ingredients").get(1).getAsBoolean(),
                        expression.map(value -> value.matches(tags.get(expected.get("name").getAsString()))).orElse(false), row::toString);
                compared++;
            }
        }
        assertEquals(1280, compared);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_EXPRESSIONS", matches = ".+")
    void matchesOriginalExpressionAdmissionAndEvaluation() throws Exception {
        final var fixture = fixture("STACKANVIL_NATIVE_RECIPE_EXPRESSIONS");
        final var tags = tags(fixture);
        final var rows = fixture.getAsJsonArray("expressionSemantics");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var expression = RecipeMolangExpression.compile(row.get("expression").getAsString());
            assertEquals(!row.get("payload").isJsonNull(), expression.isPresent(), row::toString);
            for (final var candidate : row.getAsJsonArray("matches")) {
                final var expected = candidate.getAsJsonObject();
                assertEquals(expected.get("matched").getAsBoolean(), expression.orElseThrow()
                        .matches(tags.get(expected.get("name").getAsString())), row::toString);
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_QUERY_CONTEXT", matches = ".+")
    void rejectsDefaultGroupQueriesInTheActualRecipeContext() throws Exception {
        final var fixture = fixture("STACKANVIL_NATIVE_RECIPE_QUERY_CONTEXT");
        final var rows = fixture.getAsJsonArray("queryContextDescriptors");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            assertEquals(!row.get("payload").isJsonNull(), RecipeMolangExpression.compile(row.get("expression").getAsString()).isPresent(), row::toString);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_COMPILE_ADMISSION", matches = ".+")
    void matchesNativeMathAndNamespaceAdmission() throws Exception {
        final var fixture = fixture("STACKANVIL_NATIVE_RECIPE_COMPILE_ADMISSION");
        final var rows = fixture.getAsJsonArray("expressionAdmission");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            assertEquals(!row.get("payload").isJsonNull(), RecipeMolangExpression.compile(row.get("expression").getAsString()).isPresent(), row::toString);
        }
    }

    private static JsonObject fixture(final String variable) throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv(variable)))).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        return fixture;
    }

    private static Map<String, List<String>> tags(final JsonObject fixture) {
        final Map<String, List<String>> result = new HashMap<>();
        for (final var entry : fixture.getAsJsonObject("tagDefinitions").getAsJsonObject("after").getAsJsonArray("ordinary")) {
            final var row = entry.getAsJsonObject();
            final List<String> tags = new ArrayList<>();
            row.getAsJsonArray("tags").forEach(tag -> tags.add(tag.getAsString()));
            result.put(row.get("storedName").getAsString(), tags);
        }
        return result;
    }

}
