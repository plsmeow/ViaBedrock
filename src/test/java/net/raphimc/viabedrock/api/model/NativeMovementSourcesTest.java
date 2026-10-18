/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NativeMovementSourcesTest {

    private static final UUID UUID_VALUE = UUID.randomUUID();
    private static final UUID LIFETIME = UUID.randomUUID();
    private static final Position3f FIRST = new Position3f(10.25F, 20.5F, 30.75F);
    private static final Position3f SECOND = new Position3f(-11.5F, 25F, 42F);

    @Test
    void retainsAdmittedHistoryAcrossTicksAndDuplicateOrStaleCommands() {
        final var sources = new NativeMovementSources(command(0, FIRST, true, false, false, 0, 0));
        sources.apply(command(2, SECOND, true, false, false, 0, 0));
        sources.beforePhysics(Position3f.ZERO);
        sources.apply(command(1, FIRST, true, false, false, 0, 0));
        sources.apply(command(2, SECOND, true, false, false, 0, 0));
        assertEquals(SECOND, sources.position(NativeMovementSources.Interpolation.EMPTY));
        assertFalse(sources.interpolation().active());
    }

    @Test
    void queuesUnforcedTargetsUntilForcedPositionCompletesAndAgesTheQueue() {
        final var sources = new NativeMovementSources(command(1, FIRST, false, true, false, 8, 3));
        sources.apply(command(2, SECOND, false, true, false, 0, 9));
        assertEquals(FIRST, sources.interpolation().target());
        sources.beforePhysics(Position3f.ZERO);
        sources.beforePhysics(Position3f.ZERO);
        sources.beforePhysics(Position3f.ZERO);
        assertEquals(SECOND, sources.interpolation().target());
        assertEquals(7, sources.interpolation().positionSteps());
        assertEquals(7, sources.interpolation().rotationSteps());
        assertEquals(0, sources.interpolation().headSteps());
        assertFalse(sources.interpolation().mustComplete());
    }

    @Test
    void unsignedDurationKeepsLowSignedCountersAndIndependentHeadOverrides() {
        final var negative = new NativeMovementSources(command(1, FIRST, false, false, false, 0, 0x8000_0000L));
        negative.beforePhysics(Position3f.ZERO);
        assertEquals(Integer.MIN_VALUE, negative.interpolation().positionSteps());
        assertEquals(FIRST, negative.position(negative.interpolation()));
        final var zero = new NativeMovementSources(command(1, FIRST, false, false, false, 0, 0x1_0000_0000L));
        assertNull(zero.position(zero.interpolation()));
        final var head = new NativeMovementSources(command(1, FIRST, false, true, false, 0, 0x1_0000_0000L));
        assertEquals(0, head.interpolation().positionSteps());
        assertEquals(3, head.interpolation().rotationSteps());
        assertEquals(3, head.interpolation().headSteps());
        assertEquals(FIRST, head.position(head.interpolation()));
    }

    @Test
    void clientPredictionClearsHistoryAndTargetsThenSeedsTheCurrentPoseOnRelease() {
        final var sources = new NativeMovementSources(command(0, FIRST, true, true, true, 0, 0));
        sources.beforePhysics(Position3f.ZERO);
        assertNull(sources.position(sources.interpolation()));
        sources.apply(command(1, SECOND, true, true, true, 8, 3));
        assertEquals(SECOND, sources.position(sources.interpolation()));
        sources.beforePhysics(Position3f.ZERO);
        assertNull(sources.position(sources.interpolation()));
        sources.apply(command(1, SECOND, true, true, false, 8, 3));
        sources.beforePhysics(FIRST);
        assertEquals(FIRST, sources.position(sources.interpolation()));
    }

    @Test
    void historicalInterpolationDoesNotReadTheNewLiveTarget() {
        final var sources = new NativeMovementSources(command(1, FIRST, false, false, false, 0, 3));
        final var historical = sources.interpolation();
        sources.apply(command(2, SECOND, false, false, false, 0, 3));
        assertEquals(FIRST, sources.position(historical));
        assertEquals(SECOND, sources.position(sources.interpolation()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_COLLIDER_REFRESH", matches = ".+")
    void matchesOriginalNativeSourcePriorityAndFloatBoxes() throws Exception {
        final var input = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_COLLIDER_REFRESH")))).getAsJsonObject();
        assertEquals(256, input.get("cases").getAsInt());
        for (var value : input.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var counters = row.getAsJsonArray("interpolationWords");
            final var interpolation = new NativeMovementSources.Interpolation(point(row.getAsJsonArray("interpolationTarget")),
                    counters.get(0).getAsInt(), counters.get(1).getAsInt(), counters.get(2).getAsInt(), false);
            final boolean eligible = row.get("predictionComponent").getAsBoolean() && !row.get("predictionDisabled").getAsBoolean()
                    && row.get("predictionHistoryEnabled").getAsBoolean() && row.get("historyCount").getAsInt() != 0;
            final var source = NativeMovementSources.select(point(row.getAsJsonArray("predictionPosition")), eligible,
                    row.get("interpolatorComponent").getAsBoolean() ? interpolation : NativeMovementSources.Interpolation.EMPTY);
            final var actual = source != null && row.get("shapePresent").getAsBoolean() && row.get("offsetPresent").getAsBoolean()
                    ? NativeMovementSources.bounds(source, row.get("width").getAsFloat(), row.get("height").getAsFloat(), row.get("originOffset").getAsFloat())
                    : box(row.getAsJsonArray("retained"));
            assertEquals(box(row.getAsJsonArray("result")), actual, () -> "Native case " + row.get("id"));
        }
    }

    private static ActorSpatialCommand command(final long revision, final Position3f position, final boolean prediction,
                                                final boolean head, final boolean clientPredicted, final int flags, final long duration) {
        return new ActorSpatialCommand(ActorSpatialCommand.Action.MOVE, 7, UUID_VALUE, LIFETIME, false, revision, position, (short) flags, duration, prediction, head, clientPredicted, .375F);
    }

    private static Position3f point(final JsonArray values) {
        return new Position3f(values.get(0).getAsFloat(), values.get(1).getAsFloat(), values.get(2).getAsFloat());
    }

    private static CollisionContact.Box box(final JsonArray values) {
        return new CollisionContact.Box(values.get(0).getAsFloat(), values.get(1).getAsFloat(), values.get(2).getAsFloat(),
                values.get(3).getAsFloat(), values.get(4).getAsFloat(), values.get(5).getAsFloat());
    }

}
