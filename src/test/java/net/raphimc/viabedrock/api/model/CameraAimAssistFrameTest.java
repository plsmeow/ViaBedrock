/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.api.model.CameraAimAssistFrame.Angles;
import net.raphimc.viabedrock.api.model.CameraAimAssistFrame.Rotation;
import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistFrameTest {

    @Test
    void eyeMaterialAndInteractionOriginAreIndependentAndEvenTicksKeepTheWholeSample() {
        final var frame = new CameraAimAssistFrame();
        final var initial = frame.sample();
        final var input = new Input(new Vector(10, 70, 20), new Vector(10.5F, 71.5F, 20.5F), new Rotation(new Angles(0, 0), new Angles(0, 0)), true);
        frame.capture(0, input);
        assertSame(initial, frame.sample());
        assertTrue(input.calls.isEmpty());
        frame.capture(1, input);
        assertEquals(List.of("position", "eye", "rotation", "liquid"), input.calls);
        assertEquals(List.of(List.of(10, 71, 20)), input.queries);
        final var sampled = frame.sample();
        assertEquals(input.eye, sampled.eye());
        assertEquals(input.position, sampled.interactionOrigin());
        assertTrue(sampled.inLiquid());
        frame.capture(2, new Input(Vector.ZERO, null, new Rotation(new Angles(90, 180), new Angles(-90, -180)), false));
        assertSame(sampled, frame.sample());
        final var current = new Angles(15, 270);
        assertSame(current, CameraAimAssistFrame.interaction(current, sampled.interactionOrigin(), null));
        assertEquals(new Angles(-0F, 0F), CameraAimAssistFrame.interaction(current, sampled.interactionOrigin(), new Vector(10, 70, 25)));
    }

    @Test
    void nativeFrameBitsMaterialQueriesAndInteractionRotationsMatch() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var fixture = JsonParser.parseString(Files.readString(Path.of(source).resolve("native-frame-kernels.json"))).getAsJsonObject();
        final var frame = new CameraAimAssistFrame();
        for (final var value : fixture.getAsJsonArray("frames")) {
            final var row = value.getAsJsonObject();
            final var r = row.getAsJsonArray("rotation");
            final var input = new Input(vector(row.getAsJsonArray("position")), row.get("eyeOverride").isJsonNull() ? null : vector(row.getAsJsonArray("eyeOverride")),
                    new Rotation(new Angles(r.get(0).getAsFloat(), r.get(1).getAsFloat()), new Angles(r.get(2).getAsFloat(), r.get(3).getAsFloat())), row.get("liquid").getAsBoolean());
            frame.capture(row.get("tick").getAsInt(), input);
            assertVector(row.getAsJsonArray("eye"), frame.sample().eye());
            assertVector(row.getAsJsonArray("direction"), frame.sample().direction());
            assertVector(row.getAsJsonArray("interactionOrigin"), frame.sample().interactionOrigin());
            assertEquals(row.get("inLiquid").getAsInt() != 0, frame.sample().inLiquid());
            final var query = row.getAsJsonArray("queries").get(0).getAsJsonArray();
            assertEquals(List.of(List.of(query.get(0).getAsInt(), query.get(1).getAsInt(), query.get(2).getAsInt())), input.queries);
            final var retained = frame.sample();
            frame.capture(row.get("tick").getAsInt() + 1, input);
            assertSame(retained, frame.sample());
            assertEquals(4, input.calls.size());
        }
        for (final var value : fixture.getAsJsonArray("rotations")) {
            final var row = value.getAsJsonObject();
            final var current = row.getAsJsonArray("current");
            final var result = CameraAimAssistFrame.interaction(new Angles(current.get(0).getAsFloat(), current.get(1).getAsFloat()),
                    vector(row.getAsJsonArray("origin")), row.get("selected").getAsInt() == 0 ? null : vector(row.getAsJsonArray("target")));
            assertBits(row.getAsJsonArray("rotation").get(0).getAsFloat(), result.pitch());
            assertBits(row.getAsJsonArray("rotation").get(1).getAsFloat(), result.yaw());
        }
        assertEquals(192, fixture.getAsJsonArray("frames").size());
        assertEquals(96, fixture.getAsJsonArray("rotations").size());
    }

    private static Vector vector(final JsonArray v) {
        return new Vector(v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat());
    }

    private static void assertVector(final JsonArray expected, final Vector actual) {
        assertBits(expected.get(0).getAsFloat(), actual.x());
        assertBits(expected.get(1).getAsFloat(), actual.y());
        assertBits(expected.get(2).getAsFloat(), actual.z());
    }

    private static void assertBits(final float expected, final float actual) {
        assertEquals(Float.floatToRawIntBits(expected), Float.floatToRawIntBits(actual), () -> "Expected " + expected + ", got " + actual);
    }

    private record Input(Vector position, Vector eye, Rotation rotation, boolean liquid, List<String> calls, List<List<Integer>> queries) implements CameraAimAssistFrame.Input {
        private Input(final Vector position, final Vector eye, final Rotation rotation, final boolean liquid) {
            this(position, eye, rotation, liquid, new ArrayList<>(), new ArrayList<>());
        }

        @Override
        public Vector position() {
            this.calls.add("position");
            return this.position;
        }

        @Override
        public Vector eye(final Vector position) {
            assertEquals(this.position, position);
            this.calls.add("eye");
            return this.eye;
        }

        @Override
        public Rotation rotation() {
            this.calls.add("rotation");
            return this.rotation;
        }

        @Override
        public boolean liquid(final int x, final int y, final int z) {
            this.calls.add("liquid");
            this.queries.add(List.of(x, y, z));
            return this.liquid;
        }
    }

}
