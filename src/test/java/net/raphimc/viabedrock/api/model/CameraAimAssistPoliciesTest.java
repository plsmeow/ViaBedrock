/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.api.model.CameraAimAssistBlocks.Block;
import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import net.raphimc.viabedrock.api.model.CameraRaycast.Box;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Category;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Definitions;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.ItemCategory;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Preset;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Priority;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistRegistry;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistPoliciesTest {

    private static final Box BOX = new Box(0, 0, 0, 1, 1, 1);

    @Test
    void declaredDefaultsUnknownNamesAndExplicitEmptyCategoriesStayDistinct() {
        final var preset = preset(List.of(), List.of(), List.of("minecraft:bucket"), List.of(new ItemCategory("minecraft:stick", "tools")), null, null);
        final var registry = new CameraAimAssistRegistry();
        registry.apply(new Definitions(List.of(category(null, List.of(), List.of())), List.of(preset), 0));
        final var original = new CameraAimAssistPolicies(registry.definitions());
        assertEquals("minecraft:empty_hand", original.category("test:preset", ""));
        assertEquals("minecraft:default", original.category("test:preset", "minecraft:other"));
        assertEquals("tools", original.category("test:preset", "minecraft:stick"));
        assertEquals("", original.category("missing", "minecraft:stick"));
        assertTrue(original.liquidItem("test:preset", "minecraft:bucket"));
        assertFalse(original.liquidItem("missing", "minecraft:bucket"));
        assertEquals(1, block(original, "test:category", List.of()).priority());
        assertEquals(0, block(original, "missing", List.of()).priority());
        registry.apply(new Definitions(List.of(category(-2, List.of(), List.of())),
                List.of(preset(List.of(), List.of(), List.of(), List.of(), "", "")), 1));
        final var replaced = new CameraAimAssistPolicies(registry.definitions());
        assertEquals("", replaced.category("test:preset", ""));
        assertEquals("", replaced.category("test:preset", "minecraft:other"));
        assertEquals(-2, block(replaced, "test:category", List.of()).priority());
        assertEquals(1, block(original, "test:category", List.of()).priority());
    }

    @Test
    void signedTagPrioritiesUseTheExplicitMatchBeforeTheFallback() {
        for (final int fallback : new int[]{Integer.MIN_VALUE, -2, 0, 200, Integer.MAX_VALUE}) {
            final var negativeTags = List.of(new Priority("low", Integer.MIN_VALUE), new Priority("target", -1));
            final var unmatched = policies(category(fallback, List.of(), negativeTags), preset(List.of(), List.of(), List.of(), List.of(), null, null));
            assertEquals(fallback, block(unmatched, "test:category", List.of("low", "target")).priority());
            final var matched = policies(category(fallback, List.of(new Priority("minecraft:stone", Integer.MIN_VALUE)), negativeTags),
                    preset(List.of(), List.of(), List.of(), List.of(), null, null));
            assertEquals(-1, block(matched, "test:category", List.of("target", "low")).priority());
            final var raised = policies(category(fallback, List.of(new Priority("minecraft:stone", -2)), List.of(new Priority("target", 3), new Priority("high", 8))),
                    preset(List.of(), List.of(), List.of(), List.of(), null, null));
            assertEquals(8, block(raised, "test:category", List.of("target", "high")).priority());
            assertEquals(8, block(raised, "test:category", List.of("high", "target")).priority());
            assertEquals(-2, block(raised, "test:category", List.of()).priority());
        }
    }

    @Test
    void exclusionsStopDiscoveryBeforeHigherPriorityTargetsBehindThem() {
        final var policies = policies(category(1, List.of(new Priority("minecraft:stone", 80)), List.of()),
                preset(List.of(), List.of("blocked"), List.of(), List.of(), null, null));
        final var selection = policies.select("test:preset", "test:category");
        final var front = selection.block("minecraft:stone", List.of("blocked"), BOX, false, 0);
        final var back = selection.block("minecraft:stone", List.of(), new Box(1, 0, 0, 2, 1, 1), false, 0);
        final CameraAimAssistBlocks.World world = new CameraAimAssistBlocks.World() {
            @Override
            public Block base(final int x, final int y, final int z) {
                return y == 0 && z == 0 ? x == 0 ? front : x == 1 ? back : null : null;
            }

            @Override
            public Block extra(final int x, final int y, final int z) {
                return null;
            }
        };
        final var frustum = CameraAimAssistFrustum.create(new Vector(-1, .5F, .5F), new Vector(1, 0, 0), 90, 90, 8);
        final var hit = CameraAimAssistBlocks.cast(frustum.origin(), new Vector(3, .5F, .5F), 16, false, false, world);
        assertNotNull(hit);
        assertTrue(hit.excluded());
        assertEquals(80, hit.priority());
        final var blocks = new CameraAimAssistBlocks();
        blocks.capture(1, frustum, false, world);
        blocks.capture(2, frustum, false, world);
        assertTrue(blocks.capturedTargets().isEmpty());
    }

    @Test
    void nativePolicyBuildersAndLookupKernelsMatch() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var fixture = JsonParser.parseString(Files.readString(Path.of(source).resolve("native-policies.json"))).getAsJsonObject();
        for (final var value : fixture.getAsJsonArray("priorities")) {
            final var row = value.getAsJsonObject();
            final Integer explicit = integer(row, "explicit");
            final Integer tagged = integer(row, "tagPriority");
            final var policy = policies(category(integer(row, "default"), explicit == null ? List.of() : List.of(new Priority("minecraft:stone", explicit)),
                    tagged == null ? List.of() : List.of(new Priority("test:target", tagged))), preset(List.of(), List.of(), List.of(), List.of(), null, null));
            assertEquals(row.get("priority").getAsInt(), block(policy, "test:category", row.get("matching").getAsBoolean() ? List.of("test:target") : List.of("test:other")).priority(), row.toString());
        }
        for (final var value : fixture.getAsJsonArray("exclusions")) {
            final var row = value.getAsJsonObject();
            final var policy = policies(category(null, List.of(), List.of()), preset(strings(row.get("names")), strings(row.get("tags")), List.of(), List.of(), null, null));
            assertEquals(row.get("excluded").getAsBoolean(), policy.select("test:preset", "test:category")
                    .block(row.get("identifier").getAsString(), strings(row.get("targetTags")), BOX, false, 0).excluded(), row.toString());
        }
        for (final var value : fixture.getAsJsonArray("multiple")) {
            final var row = value.getAsJsonObject();
            final Integer explicit = integer(row, "explicit");
            final var tags = row.getAsJsonArray("tags").asList().stream().map(JsonElement::getAsJsonArray)
                    .map(pair -> new Priority(pair.get(0).getAsString(), pair.get(1).getAsInt())).toList();
            final var policy = policies(category(integer(row, "default"), explicit == null ? List.of() : List.of(new Priority("minecraft:stone", explicit)), tags),
                    preset(List.of(), List.of(), List.of(), List.of(), null, null));
            assertEquals(row.get("priority").getAsInt(), block(policy, "test:category", strings(row.get("targetTags"))).priority(), row.toString());
        }
        for (final var value : fixture.getAsJsonArray("held")) {
            final var row = value.getAsJsonObject();
            final var items = row.getAsJsonArray("items").asList().stream().map(JsonElement::getAsJsonArray)
                    .map(pair -> new ItemCategory(pair.get(0).getAsString(), pair.get(1).getAsString())).toList();
            final var policy = policies(category(null, List.of(), List.of()), preset(List.of(), List.of(), List.of(), items, string(row, "default"), string(row, "hand")));
            assertEquals(row.get("category").getAsString(), policy.category("test:preset", row.get("item").getAsString()), row.toString());
        }
        assertEquals(512, fixture.getAsJsonArray("priorities").size());
        assertEquals(200, fixture.getAsJsonArray("multiple").size());
        assertEquals(72, fixture.getAsJsonArray("exclusions").size());
        assertEquals(36, fixture.getAsJsonArray("held").size());
    }

    private static Integer integer(final JsonObject row, final String name) {
        return row.get(name).isJsonNull() ? null : row.get(name).getAsInt();
    }

    private static String string(final JsonObject row, final String name) {
        return row.get(name).isJsonNull() ? null : row.get(name).getAsString();
    }

    private static List<String> strings(final JsonElement value) {
        return value.getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList();
    }

    private static Block block(final CameraAimAssistPolicies policies, final String category, final Collection<String> tags) {
        return policies.select("test:preset", category).block("minecraft:stone", tags, BOX, false, 0);
    }

    private static CameraAimAssistPolicies policies(final Category category, final Preset preset) {
        return new CameraAimAssistPolicies(new Definitions(List.of(category), List.of(preset), 0));
    }

    private static Category category(final Integer fallback, final List<Priority> blocks, final List<Priority> tags) {
        return new Category("test:category", List.of(), blocks, tags, List.of(), null, fallback);
    }

    private static Preset preset(final List<String> blocks, final List<String> tags, final List<String> liquids, final List<ItemCategory> items, final String fallback, final String hand) {
        return new Preset("test:preset", blocks, List.of(), tags, List.of(), liquids, items, fallback, hand);
    }

}
