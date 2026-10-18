/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Definitions;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.ItemCategory;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Preset;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistHeldItemTest {

    @Test
    void unchangedItemsRetainNonemptyCategoriesAndLiquidClassificationAcrossDefinitionChanges() {
        final var cache = new CameraAimAssistHeldItem();
        final var first = policies("first", List.of("minecraft:bucket"));
        final var second = policies("second", List.of());
        cache.capture(1, false, "minecraft:bucket", "test:preset", first, false);
        assertEquals("first", cache.category());
        assertTrue(cache.targetLiquids());
        assertTrue(cache.recheckExclusions());
        cache.capture(2, false, "minecraft:stick", "missing", second, true);
        assertEquals("minecraft:bucket", cache.item());
        assertTrue(cache.targetLiquids());
        assertTrue(cache.recheckExclusions());
        cache.capture(3, false, "minecraft:bucket", "missing", second, true);
        assertEquals("first", cache.category());
        assertTrue(cache.liquidItem());
        assertFalse(cache.targetLiquids());
        assertFalse(cache.recheckExclusions());
        cache.capture(5, false, "minecraft:stick", "test:preset", second, false);
        assertEquals("second", cache.category());
        assertFalse(cache.liquidItem());
        assertTrue(cache.recheckExclusions());
        cache.capture(7, true, "minecraft:bucket", "test:preset", first, false);
        assertEquals("minecraft:stick", cache.item());
        assertTrue(cache.recheckExclusions());
        cache.capture(9, false, "minecraft:stick", "test:preset", second, false);
        assertFalse(cache.recheckExclusions());
        cache.capture(11, false, "minecraft:bucket", "test:preset", policies("", List.of()), false);
        assertEquals("", cache.category());
        cache.capture(13, false, "minecraft:bucket", "test:preset", first, false);
        assertEquals("first", cache.category());
        assertTrue(cache.targetLiquids());
        assertTrue(cache.recheckExclusions());
    }

    @Test
    void nativeHeldCategoryAndExclusionFlagChainsMatch() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var fixture = JsonParser.parseString(Files.readString(Path.of(source).resolve("native-held-cache.json"))).getAsJsonObject();
        int updates = 0;
        for (final var chain : fixture.getAsJsonArray("chains")) {
            final var cache = new CameraAimAssistHeldItem();
            for (final var value : chain.getAsJsonArray()) {
                final var row = value.getAsJsonObject();
                final var items = row.getAsJsonArray("items").asList().stream().map(JsonElement::getAsJsonArray)
                        .map(pair -> new ItemCategory(pair.get(0).getAsString(), pair.get(1).getAsString())).toList();
                final var liquids = row.getAsJsonArray("liquids").asList().stream().map(JsonElement::getAsString).toList();
                final var preset = new Preset("test:preset", List.of(), List.of(), List.of(), List.of(), liquids, items,
                        row.get("default").isJsonNull() ? null : row.get("default").getAsString(), row.get("hand").isJsonNull() ? null : row.get("hand").getAsString());
                final var policies = new CameraAimAssistPolicies(new Definitions(List.of(), List.of(preset), 0));
                cache.capture(row.get("tick").getAsInt(), row.get("suppressed").getAsBoolean(), row.get("item").getAsString(), row.get("preset").getAsString(), policies, row.get("inLiquid").getAsBoolean());
                assertEquals(row.get("cachedItem").getAsString(), cache.item(), row.toString());
                assertEquals(row.get("category").getAsString(), cache.category(), row.toString());
                assertEquals(row.get("liquidItem").getAsBoolean(), cache.liquidItem(), row.toString());
                assertEquals(row.get("targetLiquids").getAsBoolean(), cache.targetLiquids(), row.toString());
                assertEquals(row.get("recheckExclusions").getAsBoolean(), cache.recheckExclusions(), row.toString());
                updates++;
            }
        }
        assertEquals(768, updates);
    }

    private static CameraAimAssistPolicies policies(final String fallback, final List<String> liquids) {
        final var preset = new Preset("test:preset", List.of(), List.of(), List.of(), List.of(), liquids, List.of(), fallback, null);
        return new CameraAimAssistPolicies(new Definitions(List.of(), List.of(preset), 0));
    }

}
