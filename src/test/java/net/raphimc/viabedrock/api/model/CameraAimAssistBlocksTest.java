/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.api.model.CameraAimAssistBlocks.Block;
import net.raphimc.viabedrock.api.model.CameraAimAssistBlocks.Cell;
import net.raphimc.viabedrock.api.model.CameraAimAssistBlocks.Hit;
import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import net.raphimc.viabedrock.api.model.CameraRaycast.Box;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistBlocksTest {

    private static final Box EMPTY = new Box(0, 0, 0, 0, 0, 0);

    @Test
    void cacheOrderingSurvivesCollisionsGrowthDuplicatesAndClear() {
        final var cache = new CameraAimAssistBlocks.Cache();
        for (int x = 0; x < 8; x++) {
            assertTrue(cache.add(new Hit(new Cell(x, 0, 0), EMPTY, 4, x, false, false, false)));
        }
        assertFalse(cache.add(new Hit(new Cell(3, 0, 0), EMPTY, 5, 999, true, true, true)));
        assertEquals(List.of(7, 4, 3, 0, 6, 5, 2, 1), cache.targets().stream().map(hit -> hit.cell().x()).toList());
        assertTrue(cache.add(new Hit(new Cell(8, 0, 0), EMPTY, 4, 8, false, false, false)));
        assertEquals(64, cache.bucketCount());
        assertEquals(List.of(7, 4, 8, 3, 0, 6, 5, 2, 1), cache.targets().stream().map(hit -> hit.cell().x()).toList());
        final var retained = cache.targets().stream().filter(hit -> hit.cell().x() == 3).findFirst().orElseThrow();
        assertEquals(3, retained.priority());
        assertFalse(retained.liquid());
        assertFalse(retained.excluded());
        cache.clear();
        assertTrue(cache.targets().isEmpty());
        assertEquals(64, cache.bucketCount());
        assertEquals(8, new CameraAimAssistBlocks.Cache().bucketCount());
    }

    @Test
    void twoSlicesRetainTheFirstObservationThenRefreshAndRankVisibleFaces() {
        final var world = new TestWorld();
        final var cell = new Cell(0, 0, 3);
        final var old = new Block(new Box(0, 0, 3, 1, 1, 4), false, 43, false, 0);
        world.base.put(cell, old);
        final var frustum = CameraAimAssistFrustum.create(new Vector(.5F, .5F, .5F), new Vector(0, 0, 1), 90, 90, 8.5F);
        final var targets = new CameraAimAssistBlocks();
        targets.capture(1, frustum, false, world);
        assertEquals(1, targets.capturedTargets().size());
        final var changed = new Block(new Box(0, 0, 3, 1, .25F, 4), false, 79, false, 0);
        world.base.put(cell, changed);
        targets.capture(2, frustum, false, world);
        assertEquals(old.bounds(), targets.capturedTargets().getFirst().bounds());
        assertEquals(43, targets.capturedTargets().getFirst().priority());
        final var visible = targets.visibleTargets(frustum.origin(), frustum.distance(), false, world);
        assertEquals(1, visible.size());
        final var selected = CameraAimAssistTargeting.select(frustum.origin(), frustum.direction(), 0,
                visible.stream().map(CameraAimAssistBlocks.Target::candidate).toList());
        assertNotNull(selected);
        assertEquals(new Vector(.5F, .5F, 3), selected.position());
        assertEquals(2, selected.identity().points().getFirst().face());
        targets.capture(3, frustum, false, world);
        targets.capture(4, frustum, false, world);
        assertEquals(changed.bounds(), targets.capturedTargets().getFirst().bounds());
        assertEquals(79, targets.capturedTargets().getFirst().priority());
        assertEquals(List.of(1, 2), targets.visibleTargets(frustum.origin(), frustum.distance(), false, world)
                .getFirst().points().stream().map(CameraAimAssistBlocks.Point::face).toList());
        targets.reset();
        assertTrue(targets.capturedTargets().isEmpty());
    }

    @Test
    void discoveryObstructionAndLayerFallbackUseDifferentRules() {
        final var world = new TestWorld();
        final var cell = new Cell(0, 0, 0);
        final var start = new Vector(-1, .75F, .5F);
        final var end = new Vector(2, .75F, .5F);
        final var slab = new Box(.125F, 0, .25F, .875F, .5F, .75F);
        world.base.put(cell, new Block(slab, false, 43, true, 0));
        final var discovered = CameraAimAssistBlocks.cast(start, end, 16, false, false, world);
        assertNotNull(discovered);
        assertEquals(slab, discovered.bounds());
        assertTrue(discovered.excluded());
        assertNull(CameraAimAssistBlocks.cast(start, end, 16, true, false, world));
        final var water = new Block(new Box(0, 0, 0, 1, 1, 1), true, 19, false, 7);
        world.extra.put(cell, water);
        final var extra = CameraAimAssistBlocks.cast(start, end, 16, true, true, world);
        assertNotNull(extra);
        assertTrue(extra.liquid());
        assertFalse(extra.nonzeroLiquidDepth());
        world.extra.clear();
        world.base.put(cell, water);
        final var base = CameraAimAssistBlocks.cast(start, end, 16, true, true, world);
        assertNotNull(base);
        assertTrue(base.nonzeroLiquidDepth());
        assertNull(CameraAimAssistBlocks.cast(start, end, 16, true, false, world));
        assertNull(CameraAimAssistBlocks.cast(new Vector(.5F, .5F, .5F), end, 16, true, true, world));
        assertEquals(4, CameraAimAssistBlocks.intersect(water.bounds(), new Vector(-1, -1, -1), new Vector(2, 2, 2)).face());
    }

    @Test
    void nativeGridEndpointBitsAndTraversalOrderMatch() throws Exception {
        final var cases = fixture("native-block-grid.json");
        int rays = 0;
        for (final var value : cases) {
            final var row = value.getAsJsonObject();
            final var angles = row.getAsJsonArray("angles");
            final var frustum = CameraAimAssistFrustum.create(vector(row.getAsJsonArray("origin")), vector(row.getAsJsonArray("direction")),
                    angles.get(0).getAsFloat(), angles.get(1).getAsFloat(), row.get("distance").getAsFloat());
            final var actual = CameraAimAssistBlocks.rays(frustum, (row.get("tick").getAsInt() & 1) == 0);
            final var expected = row.getAsJsonArray("rays");
            assertEquals(expected.size(), actual.size());
            for (int index = 0; index < actual.size(); index++) {
                assertVector(expected.get(index).getAsJsonObject().getAsJsonArray("end"), actual.get(index));
                rays++;
            }
        }
        assertEquals(864, cases.size());
        assertEquals(76608, rays);
    }

    @Test
    void nativeTraceHitsFlagsGeometryAndLayerQueryOrderMatch() throws Exception {
        final var cases = fixture("native-block-trace.json");
        int hits = 0;
        for (final var value : cases) {
            final var row = value.getAsJsonObject();
            final var world = new TestWorld();
            readCells(row.getAsJsonArray("cells"), world.base);
            readCells(row.getAsJsonArray("extras"), world.extra);
            final var actual = CameraAimAssistBlocks.cast(vector(row.getAsJsonArray("start")), vector(row.getAsJsonArray("end")),
                    row.get("maxSteps").getAsInt(), row.get("exact").getAsBoolean(), row.get("liquid").getAsBoolean(), world);
            final var expected = row.getAsJsonObject("hit");
            if (expected.getAsJsonArray("flags").get(0).getAsInt() == 0) {
                assertNull(actual, row.toString());
            } else {
                assertNotNull(actual, row.toString());
                assertEquals(cell(expected.getAsJsonArray("position")), actual.cell());
                assertBox(expected.getAsJsonArray("bounds"), actual.bounds());
                assertEquals(expected.get("face").getAsInt(), actual.face());
                assertEquals(expected.get("priority").getAsInt(), actual.priority());
                final var flags = expected.getAsJsonArray("flags");
                assertEquals(flags.get(1).getAsInt() != 0, actual.liquid());
                assertEquals(flags.get(2).getAsInt() != 0, actual.nonzeroLiquidDepth());
                assertEquals(flags.get(3).getAsInt() != 0, actual.excluded());
                hits++;
            }
            final List<Query> queries = new ArrayList<>();
            for (final var query : row.getAsJsonArray("queries")) {
                final var q = query.getAsJsonObject();
                queries.add(new Query(q.get("layer").getAsString().equals("extra"), cell(q.getAsJsonArray("position"))));
            }
            assertEquals(queries, world.queries, row.toString());
        }
        assertEquals(948, cases.size());
        assertEquals(379, hits);
    }

    @Test
    void nativeWorldSpaceSurfaceCoordinatesAndTieFacesMatch() throws Exception {
        final var cases = fixture("native-block-surfaces.json");
        int hits = 0;
        for (final var value : cases) {
            final var row = value.getAsJsonObject();
            final var actual = CameraAimAssistBlocks.intersect(box(row.getAsJsonArray("bounds")),
                    vector(row.getAsJsonArray("start")), vector(row.getAsJsonArray("end")));
            if (!row.get("hit").getAsBoolean()) {
                assertNull(actual);
            } else {
                assertNotNull(actual);
                assertEquals(row.get("face").getAsInt(), actual.face());
                assertVector(row.getAsJsonArray("point"), actual.position());
                hits++;
            }
        }
        assertEquals(304, cases.size());
        assertEquals(50, hits);
    }

    @Test
    void nativeVisibleFacePrefixMatchesPointsAndObstructionRays() throws Exception {
        final var cases = fixture("native-block-faces.json");
        int points = 0;
        for (final var value : cases) {
            final var row = value.getAsJsonObject();
            if ((row.get("tick").getAsInt() & 1) != 0) {
                continue;
            }
            final var rays = row.getAsJsonArray("rays");
            final var world = new TestWorld() {
                private int index;

                @Override
                public boolean obstructed(final Vector start, final Vector end, final int maximumSteps, final boolean liquids) {
                    final var ray = rays.get(this.index++).getAsJsonObject();
                    assertVector(ray.getAsJsonArray("start"), start);
                    assertVector(ray.getAsJsonArray("end"), end);
                    assertEquals(ray.get("distance").getAsInt(), maximumSteps);
                    assertEquals(ray.get("liquid").getAsInt() != 0, liquids);
                    return ray.get("blocked").getAsBoolean();
                }
            };
            final var target = new Hit(new Cell(2, 4, -6), box(row.getAsJsonArray("bounds")), 4, 43, true, false, false);
            final var actual = CameraAimAssistBlocks.visiblePoints(target, vector(row.getAsJsonArray("eye")), 16,
                    row.get("liquid").getAsBoolean(), world);
            assertEquals(rays.size(), world.index);
            final var candidates = row.getAsJsonArray("candidates");
            final var expected = candidates.isEmpty() ? new JsonArray() : candidates.get(0).getAsJsonObject().getAsJsonArray("points");
            assertEquals(expected.size(), actual.size());
            for (int index = 0; index < actual.size(); index++) {
                final var p = expected.get(index).getAsJsonObject();
                assertEquals(p.get("face").getAsInt(), actual.get(index).face());
                assertVector(p.getAsJsonArray("point"), actual.get(index).position());
                points++;
            }
        }
        assertEquals(2304, cases.size());
        assertEquals(688, points);
    }

    @Test
    void nativeConstructorClearDuplicateAndRehashIterationMatch() throws Exception {
        final var cases = fixture("native-block-cache.json");
        final var cache = new CameraAimAssistBlocks.Cache();
        for (final var value : cases) {
            final var row = value.getAsJsonObject();
            if (row.get("operation").getAsString().equals("clear")) {
                cache.clear();
            } else {
                assertEquals(row.get("inserted").getAsBoolean(), cache.add(new Hit(cell(row.getAsJsonArray("position")),
                        new Box(0, 0, 0, 1, 1, 1), 4, row.get("priority").getAsInt(), false, false, false)));
            }
            assertEquals(row.get("buckets").getAsInt(), cache.bucketCount());
            final var expected = row.getAsJsonArray("values");
            final var actual = cache.targets();
            assertEquals(expected.size(), actual.size());
            for (int index = 0; index < actual.size(); index++) {
                final var entry = expected.get(index).getAsJsonObject();
                assertEquals(cell(entry.getAsJsonArray("position")), actual.get(index).cell());
                assertEquals(entry.get("priority").getAsInt(), actual.get(index).priority());
                assertBox(entry.getAsJsonArray("bounds"), actual.get(index).bounds());
            }
        }
        assertEquals(203, cases.size());
    }

    private static void readCells(final JsonArray cells, final Map<Cell, Block> result) {
        for (final var value : cells) {
            final var row = value.getAsJsonObject();
            final var position = cell(row.getAsJsonArray("position"));
            if (!row.get("accepted").getAsBoolean()) {
                result.remove(position);
                continue;
            }
            final var bounds = row.get("selectionBounds");
            final Box box;
            if (bounds.isJsonNull()) {
                box = EMPTY;
            } else {
                final var b = bounds.getAsJsonArray();
                box = new Box(b.get(0).getAsFloat() + position.x(), b.get(1).getAsFloat() + position.y(), b.get(2).getAsFloat() + position.z(),
                        b.get(3).getAsFloat() + position.x(), b.get(4).getAsFloat() + position.y(), b.get(5).getAsFloat() + position.z());
            }
            result.put(position, new Block(box, row.get("liquid").getAsBoolean(), row.get("priority").getAsInt(),
                    row.get("excluded").getAsBoolean(), row.get("liquidDepth").getAsInt()));
        }
    }

    private static JsonArray fixture(final String name) throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        return JsonParser.parseString(Files.readString(Path.of(source).resolve(name))).getAsJsonObject().getAsJsonArray("cases");
    }

    private static Cell cell(final JsonArray value) {
        return new Cell(value.get(0).getAsInt(), value.get(1).getAsInt(), value.get(2).getAsInt());
    }

    private static Box box(final JsonArray value) {
        return new Box(value.get(0).getAsFloat(), value.get(1).getAsFloat(), value.get(2).getAsFloat(),
                value.get(3).getAsFloat(), value.get(4).getAsFloat(), value.get(5).getAsFloat());
    }

    private static Vector vector(final JsonArray value) {
        return new Vector(value.get(0).getAsFloat(), value.get(1).getAsFloat(), value.get(2).getAsFloat());
    }

    private static void assertBox(final JsonArray expected, final Box actual) {
        assertFloats(expected, actual.minX(), actual.minY(), actual.minZ(), actual.maxX(), actual.maxY(), actual.maxZ());
    }

    private static void assertVector(final JsonArray expected, final Vector actual) {
        assertFloats(expected, actual.x(), actual.y(), actual.z());
    }

    private static void assertFloats(final JsonArray expected, final float... actual) {
        for (int index = 0; index < actual.length; index++) {
            final float value = expected.get(index).getAsFloat();
            if (value != 0 || actual[index] != 0) {
                assertEquals(Float.floatToRawIntBits(value), Float.floatToRawIntBits(actual[index]), expected.toString());
            }
        }
    }

    private record Query(boolean extra, Cell position) {
    }

    private static class TestWorld implements CameraAimAssistBlocks.World {
        private final Map<Cell, Block> base = new HashMap<>();
        private final Map<Cell, Block> extra = new HashMap<>();
        private final List<Query> queries = new ArrayList<>();

        @Override
        public Block base(final int x, final int y, final int z) {
            final var cell = new Cell(x, y, z);
            this.queries.add(new Query(false, cell));
            return this.base.get(cell);
        }

        @Override
        public Block extra(final int x, final int y, final int z) {
            final var cell = new Cell(x, y, z);
            this.queries.add(new Query(true, cell));
            return this.extra.get(cell);
        }
    }

}
