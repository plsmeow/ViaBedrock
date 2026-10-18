/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiExpressionTest {

    @Test
    void stringDivisionCountsNonOverlappingOccurrencesLikeNative() {
        // Native 1.26.60 HUD labels showed these values; Mineville's Earth tutorial reads its step marker this way.
        final var values = Map.<String, JsonElement>of("#t", new JsonPrimitive("%obj%Tutorial [3/9]]x"),
                "#a", new JsonPrimitive("aaaa"));
        assertEquals(2, UiExpression.evaluate("(#t / ']')", values).getAsInt());
        assertEquals(0, UiExpression.evaluate("('%.5s' * #t / ']')", values).getAsInt());
        assertEquals(-1, UiExpression.evaluate("(1 - (#t / ']'))", values).getAsInt());
        assertEquals(2, UiExpression.evaluate("(#a / 'aa')", values).getAsInt());
        assertEquals(1, UiExpression.evaluate("(#a / 'aaa')", values).getAsInt());
    }

    @Test
    void nestedClosingTokensKeepTheNativeLogicalResult() {
        final var values = Map.<String, JsonElement>of("#count", new JsonPrimitive(2));
        assertEquals(new JsonPrimitive(true), UiExpression.evaluate("(((#count = 2) or (#count = 0)) * 2)", values));
        assertEquals(new JsonPrimitive(2), UiExpression.evaluate("((((#count = 2) or (#count = 0)) * 2) + 1)", values));
        assertEquals(new JsonPrimitive(2), UiExpression.evaluate("((true or false) * 2)", values));
        assertEquals(7, UiExpression.evaluate("((1 + (2)) * 3)", values).getAsInt());
        assertEquals(9, UiExpression.evaluate("((1 + (2))) * 3", values).getAsInt());
        assertEquals(7, UiExpression.evaluate("((1 + (2) ) ) * 3", values).getAsInt());
        assertEquals("a)b", UiExpression.evaluate("('a)b')", values).getAsString());
        assertEquals("a)b", UiExpression.evaluate("((\"a)b\"))", values).getAsString());
    }

    @Test
    void logicalOperatorsSharePrecedenceAndAssociateFromTheLeft() {
        assertFalse(UiExpression.evaluate("(true or true and false)", Map.of()).getAsBoolean());
        assertTrue(UiExpression.evaluate("(true or (true and false))", Map.of()).getAsBoolean());
    }

    @Test
    void booleanPredicatesUseTheTruthOfNumericState() {
        final var values = Map.<String, JsonElement>of("#count", new JsonPrimitive(2),
                "#enabled", new JsonPrimitive(true), "#fraction", new JsonPrimitive(0.25F));
        assertTrue(UiExpression.evaluate("(#count = true)", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("(#enabled = 3)", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("(#fraction = true)", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("(0 = false)", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("(#count = false)", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("(#enabled = '2')", values).getAsBoolean());
    }

    @Test
    void numericEqualityUsesNativeFloatPrecisionForIntegerBindings() {
        final var values = Map.<String, JsonElement>of("#wide", new JsonPrimitive(16_777_217),
                "#different", new JsonPrimitive(16_777_218));
        assertTrue(UiExpression.evaluate("(#wide = 16777216)", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("(#different = 16777216)", values).getAsBoolean());
    }

    @Test
    void stringRangesSelectRoutingTextWithoutNumericCoercion() {
        final var values = Map.<String, JsonElement>of("$text", new JsonPrimitive("route.crosshair.1"));
        assertTrue(UiExpression.evaluate("(($text > 'route.') and ($text < 'route/'))", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("('route.' <= 'route.')", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("('route/' >= 'route/')", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("('route.' > 'route.')", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("('Hello' > 'route.')", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("(10 > 2)", values).getAsBoolean());
    }

    @Test
    void nestedCollectionConditionsAndDataSlicingPreservePayloadBoundaries() {
        final Map<String, JsonElement> values = Map.of("#payload", new JsonPrimitive("``````````Amber`Blue`Green"),
                "$flag", new JsonPrimitive("Amber"), "#using_gamepad", new JsonPrimitive(false));
        assertTrue(UiExpression.evaluate("(not ((#payload - $flag) = #payload) and not #using_gamepad)", values).getAsBoolean());
        assertEquals("Amber", UiExpression.evaluate("(('%.15s' * #payload) - ('%.10s' * #payload))", values).getAsString());
        assertEquals("BlueGreen", UiExpression.evaluate("(#payload - ('%.16s' * #payload) - '`')", values).getAsString());
        assertEquals(7, UiExpression.evaluate("(1 + 2 * 3)", values).getAsInt());
        assertFalse(UiExpression.evaluate("(false and true or false)", values).getAsBoolean());
    }

    @Test
    void originalNativeStringOperatorsReparseOutputsAndRetainTypedVariableNumbers() {
        final var values = Map.<String, JsonElement>of("$floating", new JsonPrimitive(1.5F));
        assertFalse(UiExpression.evaluate("('123' = 123)", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("(true = 1)", values).getAsBoolean());
        assertTrue(UiExpression.evaluate("($missing = '')", values).getAsBoolean());
        assertEquals(123, UiExpression.evaluate("('00123' - '`')", values).getAsInt());
        assertEquals(123, UiExpression.evaluate("(1 * ('`123`' - '`'))", values).getAsInt());
        assertEquals(1, UiExpression.evaluate("(1 * '123')", values).getAsInt());
        assertEquals(1231, UiExpression.evaluate("('123' + 1)", values).getAsInt());
        assertEquals(123, UiExpression.evaluate("('123x' - 'x')", values).getAsInt());
        assertEquals(123, UiExpression.evaluate("('%.3s' * '123abc')", values).getAsInt());
        assertFalse(UiExpression.evaluate("('false' - '')", values).getAsBoolean());
        assertEquals(1, UiExpression.evaluate("(1.5 + 0.5)", values).getAsInt());
        assertEquals(0.75F, UiExpression.evaluate("($floating / 2)", values).getAsFloat());
        assertEquals("é", UiExpression.evaluate("('%.2s' * 'éé')", values).getAsString());
    }

    /** CubeCraft shows a tooltip control only when the item's hover text reaches a fixed byte width. */
    @Test
    void stringFormatWidthLeavesWideValuesUnchangedAndPadsNarrowOnes() {
        final var values = Map.<String, JsonElement>of("#short", new JsonPrimitive("Back"), "#wide", new JsonPrimitive("é".repeat(4) + "tail"));
        assertTrue(UiExpression.evaluate("(('%012s' * #wide) = #wide)", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("(('%013s' * #wide) = #wide)", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("(('%0250s' * #short) = #short)", values).getAsBoolean());
        assertEquals("  Back", UiExpression.evaluate("('%6s' * #short)", values).getAsString());
    }

    @Test
    void booleanArithmeticRetainsTheNativeIntegerTypeUsedByFactoryCounts() {
        final var values = Map.<String, JsonElement>of("#enabled", new JsonPrimitive(true), "$real", new JsonPrimitive(1.5F));
        final var enabled = UiExpression.evaluate("(1 * #enabled)", values).getAsJsonPrimitive();
        assertInstanceOf(Integer.class, enabled.getAsNumber());
        assertEquals(1, enabled.getAsInt());
        assertEquals(0, UiExpression.evaluate("(true / 2)", values).getAsInt());
        final var mixed = UiExpression.evaluate("($real * #enabled)", values).getAsJsonPrimitive();
        assertInstanceOf(Float.class, mixed.getAsNumber());
        assertEquals(1.5F, mixed.getAsFloat());
    }

    @Test
    void authoredCaptionPredicatesAcceptRawFormattingValuesAndTrailingGroups() {
        final var values = Map.<String, JsonElement>of("#caption", new JsonPrimitive("§a§rHeader"));
        assertTrue(UiExpression.evaluate("(not((#caption - §a§r) = (#caption - ''))))", values).getAsBoolean());
        assertEquals("Header", UiExpression.evaluate("((#caption) - (§a§r))", values).getAsString());
        assertTrue(UiExpression.evaluate("(plain_value = plain_value)", values).getAsBoolean());
        assertFalse(UiExpression.evaluate("(plain_value = another_value)", values).getAsBoolean());
    }

    @Test
    void unmatchedClosingParenthesisContinuesWithTheCompletedOperand() {
        // Authored boss bar predicates close one group too many between conjunctions.
        final String predicate = "(((#name - $red) = #name)) and ((#name - $prefix) = #name)) and ((#name - $score) = #name))";
        final var plain = Map.<String, JsonElement>of("#name", new JsonPrimitive("Boss"), "$red", new JsonPrimitive("§4§m"),
                "$prefix", new JsonPrimitive("hotbar*"), "$score", new JsonPrimitive("score*"));
        assertTrue(UiExpression.evaluate(predicate, plain).getAsBoolean());
        final var prefixed = Map.<String, JsonElement>of("#name", new JsonPrimitive("hotbar*100Tip"), "$red", new JsonPrimitive("§4§m"),
                "$prefix", new JsonPrimitive("hotbar*"), "$score", new JsonPrimitive("score*"));
        assertFalse(UiExpression.evaluate(predicate, prefixed).getAsBoolean());
        assertEquals(7, UiExpression.evaluate("(1)) + 2 * 3", Map.of()).getAsInt());
    }

    @Test
    void endOfExpressionPublishesTheCurrentUnfinishedGroup() {
        // The EggWars shop cannot-afford button omits its last parenthesis; natively it shows only on priced rows.
        final String predicate = "((not (#hover_text = '')) and (#inventory_stack_count = '')";
        assertTrue(UiExpression.evaluate(predicate, Map.of("#hover_text", new JsonPrimitive("Buy"),
                "#inventory_stack_count", new JsonPrimitive(""))).getAsBoolean());
        assertFalse(UiExpression.evaluate(predicate, Map.of("#hover_text", new JsonPrimitive(""),
                "#inventory_stack_count", new JsonPrimitive(""))).getAsBoolean());
        assertEquals(9, UiExpression.evaluate("((1 + 2) * 3", Map.of()).getAsInt());
        assertEquals(6, UiExpression.evaluate("(1 + (2 * 3", Map.of()).getAsInt());
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("(1 2)", Map.of()));
    }

    @Test
    void boundsAndSyntaxCannotEscapeTheBindingEvaluator() {
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("(".repeat(65) + "1" + ")".repeat(65), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("(1 / 0)", Map.of()));
        final var large = Map.<String, JsonElement>of("$text", new JsonPrimitive("x".repeat(600_000)));
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("($text + $text)", large));
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("(1) external", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("'unterminated", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("'trailing\\", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> UiExpression.evaluate("'" + "x".repeat(8192) + "'", Map.of()));
    }

}
