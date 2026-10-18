/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import net.raphimc.viabedrock.api.model.CameraRaycast.Box;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistFrustumTest {

    @Test
    void nearestPointControlsEligibilityWhileCentersAndBoxPrecedenceControlCandidates() {
        final var frustum = CameraAimAssistFrustum.create(Vector.ZERO, new Vector(0, 0, 1), 30, 50, 8.5F);
        final var visible = new Box(-.5F, -.5F, 3, .5F, .5F, 4);
        final var wide = new Box(.5F, -1, 2, 20, 1, 4);
        final var behind = new Box(-1, -1, -4, 1, 1, -2);
        assertFalse(frustum.contains(Vector.ZERO));
        assertFalse(frustum.contains(new Vector(0, 0, 8.5F)));
        assertFalse(frustum.accepts(new Box(-1, -1, -1, 1, 1, 1)));
        final var candidates = frustum.candidates(1, List.of(), List.of(visible, wide), behind, 100, 1);
        assertEquals(2, candidates.size());
        assertEquals(new Vector(10.25F, 0, 3), candidates.getLast().points().getFirst());
        assertFalse(frustum.contains(candidates.getLast().points().getFirst()));
        assertTrue(frustum.candidates(1, List.of(behind), List.of(visible), visible, 0, 1).isEmpty());
        assertTrue(frustum.candidates(1, List.of(), List.of(behind), visible, 0, 1).isEmpty());
        assertTrue(frustum.candidates(1, List.of(), List.of(visible, wide), visible, 101, 1).isEmpty());
        assertEquals(1, frustum.candidates(1, List.of(), List.of(), visible, 0, 1).size());
    }

    @Test
    void nativeFrustumBasisPlanesAndPointEligibilityMatch() throws Exception {
        final var rows = fixture("native-frustum.json").getAsJsonArray("cases");
        int points = 0;
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var frustum = frustum(row);
            final var basis = row.getAsJsonArray("basis");
            assertVector(basis, 0, frustum.direction(), row);
            assertVector(basis, 3, frustum.origin(), row);
            assertVector(basis, 6, frustum.farCenter(), row);
            assertVector(basis, 9, frustum.right(), row);
            assertVector(basis, 12, frustum.up(), row);
            assertFloat(basis.get(15).getAsFloat(), frustum.horizontalExtent(), row);
            assertFloat(basis.get(16).getAsFloat(), frustum.verticalExtent(), row);
            final var planes = row.getAsJsonArray("planes");
            for (int i = 0; i < planes.size(); i++) {
                final var expected = planes.get(i).getAsJsonArray();
                final var actual = frustum.planes().get(i);
                assertFloat(expected.get(0).getAsFloat(), actual.x(), row);
                assertFloat(expected.get(1).getAsFloat(), actual.y(), row);
                assertFloat(expected.get(2).getAsFloat(), actual.z(), row);
                assertFloat(expected.get(3).getAsFloat(), actual.offset(), row);
            }
            for (final var sample : row.getAsJsonArray("samples")) {
                final var point = sample.getAsJsonObject();
                assertEquals(point.get("inside").getAsBoolean(), frustum.contains(vector(point.getAsJsonArray("point"))), point.toString());
                points++;
            }
        }
        assertEquals(48, rows.size());
        assertEquals(2016, points);
    }

    @Test
    void nativeSubHitboxFallbackDistanceAndCapBranchesMatch() throws Exception {
        final var rows = fixture("native-entity-geometry.json").getAsJsonArray("cases");
        int generated = 0;
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var actual = frustum(row).candidates(1, boxes(row.getAsJsonArray("subBoxes")), boxes(row.getAsJsonArray("boxes")),
                    box(row.getAsJsonArray("fallback")), row.get("existing").getAsInt(), 1);
            final var expected = row.getAsJsonArray("candidates");
            assertEquals(expected.size(), actual.size(), row.toString());
            for (int i = 0; i < actual.size(); i++) {
                assertVector(expected.get(i).getAsJsonObject().getAsJsonArray("center"), 0, actual.get(i).points().getFirst(), row);
                generated++;
            }
        }
        assertEquals(432, rows.size());
        assertEquals(136, generated);
    }

    private static CameraAimAssistFrustum frustum(final JsonObject row) {
        final var angle = row.getAsJsonArray("angle");
        return CameraAimAssistFrustum.create(vector(row.getAsJsonArray("origin")), vector(row.getAsJsonArray("direction")),
                angle.get(0).getAsFloat(), angle.get(1).getAsFloat(), row.get("distance").getAsFloat());
    }

    private static JsonObject fixture(final String name) throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        return JsonParser.parseString(Files.readString(Path.of(source).resolve(name))).getAsJsonObject();
    }

    private static List<Box> boxes(final JsonArray values) {
        final var boxes = new ArrayList<Box>();
        for (final var value : values) {
            boxes.add(box(value.getAsJsonArray()));
        }
        return boxes;
    }

    private static Box box(final JsonArray v) {
        return new Box(v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat(),
                v.get(3).getAsFloat(), v.get(4).getAsFloat(), v.get(5).getAsFloat());
    }

    private static Vector vector(final JsonArray v) {
        return new Vector(v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat());
    }

    private static void assertVector(final JsonArray v, final int offset, final Vector actual, final JsonObject row) {
        assertFloat(v.get(offset).getAsFloat(), actual.x(), row);
        assertFloat(v.get(offset + 1).getAsFloat(), actual.y(), row);
        assertFloat(v.get(offset + 2).getAsFloat(), actual.z(), row);
    }

    private static void assertFloat(final float expected, final float actual, final JsonObject row) {
        if (expected == 0 && actual == 0) {
            return;
        }
        assertEquals(Float.floatToRawIntBits(expected), Float.floatToRawIntBits(actual), row.toString());
    }

}
