/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.api.model.CameraAimAssistTargeting.Candidate;
import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistTargetingTest {

    @Test
    void angleAndDistanceModesChooseDifferentTargetsWithoutChangingTieOrder() {
        final var centered = new Candidate<>(1, List.of(new Vector(0, 0, 5)), 1);
        final var nearby = new Candidate<>(2, List.of(new Vector(1, 0, 1)), 1);
        final var direction = new Vector(0, 0, 1);
        assertEquals(1, CameraAimAssistTargeting.select(Vector.ZERO, direction, 0, List.of(centered, nearby)).identity());
        assertEquals(2, CameraAimAssistTargeting.select(Vector.ZERO, direction, 1, List.of(centered, nearby)).identity());
        assertEquals(2, CameraAimAssistTargeting.select(Vector.ZERO, direction, 255, List.of(centered, nearby)).identity());
        final var firstPoint = new Vector(-1, 0, 1);
        final var secondPoint = new Vector(1, 0, 1);
        final var first = new Candidate<>(3, List.of(firstPoint, secondPoint), 1);
        final var tied = new Candidate<>(4, List.of(secondPoint), 1);
        final var selected = CameraAimAssistTargeting.select(Vector.ZERO, direction, 1, List.of(first, tied));
        assertEquals(3, selected.identity());
        assertEquals(firstPoint, selected.position());
    }

    @Test
    void priorityClampingAndZeroPriorityToleranceExcludeUnrankedTargets() {
        assertEquals(1.1F, CameraAimAssistTargeting.priorityScale(Integer.MIN_VALUE));
        assertEquals(.1F, CameraAimAssistTargeting.priorityScale(Integer.MAX_VALUE));
        assertEquals(.8000001F, CameraAimAssistTargeting.priorityScale(30));
        assertEquals(.100000024F, CameraAimAssistTargeting.priorityScale(100));
        assertFalse(CameraAimAssistTargeting.eligible(CameraAimAssistTargeting.priorityScale(0)));
        assertFalse(CameraAimAssistTargeting.eligible(1.099999F));
        assertTrue(CameraAimAssistTargeting.eligible(CameraAimAssistTargeting.priorityScale(1)));
        assertFalse(CameraAimAssistTargeting.eligible(Float.NaN));
        assertNull(CameraAimAssistTargeting.select(Vector.ZERO, new Vector(0, 0, 1), 0,
                List.of(new Candidate<>(1, List.of(new Vector(0, 0, 1)), 1.1F))));
        assertThrows(IllegalArgumentException.class, () -> new Candidate<>(1, List.of(Vector.ZERO), Float.NaN));
    }

    @Test
    void nativeBlockAndEntityScoresMatchAtFloatPrecision() throws Exception {
        final var rows = fixture("native-scores.json").getAsJsonArray("cases");
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            // This isolated native scorer uses one for angle; the packet and selector use zero.
            final float actual = CameraAimAssistTargeting.score(vector(row, "origin"), vector(row, "direction"),
                    vector(row, "position"), row.get("weight").getAsFloat(), row.get("mode").getAsInt() == 1 ? 0 : 1);
            assertEquals(Float.floatToRawIntBits(row.get("score").getAsFloat()), Float.floatToRawIntBits(actual), row.toString());
        }
        assertEquals(384, rows.size());
    }

    @Test
    void nativePriorityConversionMatchesIncludingSignedExtremes() throws Exception {
        final var rows = fixture("native-priorities.json").getAsJsonArray("cases");
        int compared = 0;
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            if (row.get("obstructed").getAsBoolean() || row.get("odd").getAsInt() != 0) {
                continue;
            }
            final int priority = row.get("match").getAsBoolean() ? row.get("priority").getAsInt() : 0;
            assertEquals(Float.floatToRawIntBits(row.get("scale").getAsFloat()),
                    Float.floatToRawIntBits(CameraAimAssistTargeting.priorityScale(priority)), row.toString());
            compared++;
        }
        assertEquals(44, compared);
    }

    @Test
    void nativeSelectorModeEligibilityAndTieReductionMatch() throws Exception {
        final var rows = fixture("native-selection.json").getAsJsonArray("cases");
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            final var candidates = new ArrayList<Candidate<Integer>>();
            for (final var entry : row.getAsJsonArray("candidates")) {
                final var candidate = entry.getAsJsonObject();
                candidates.add(new Candidate<>(candidate.get("actor").getAsInt(), List.of(vector(candidate, "position")),
                        candidate.get("scale").getAsFloat()));
            }
            final var actual = CameraAimAssistTargeting.select(vector(row, "origin"), vector(row, "direction"),
                    row.get("mode").getAsInt(), candidates);
            final var expected = row.getAsJsonObject("selected");
            assertNotNull(actual, row.toString());
            assertEquals(expected.get("actor").getAsInt(), actual.identity(), row.toString());
            assertEquals(vector(expected, "position"), actual.position(), row.toString());
            assertEquals(Float.floatToRawIntBits(expected.get("score").getAsFloat()), Float.floatToRawIntBits(actual.score()), row.toString());
        }
        assertEquals(32, rows.size());
    }

    private static JsonObject fixture(final String name) throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        return JsonParser.parseString(Files.readString(Path.of(source).resolve(name))).getAsJsonObject();
    }

    private static Vector vector(final JsonObject object, final String field) {
        final JsonArray values = object.getAsJsonArray(field);
        return new Vector(values.get(0).getAsFloat(), values.get(1).getAsFloat(), values.get(2).getAsFloat());
    }

}
