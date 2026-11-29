/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ScriptModuleMinecraft_ScriptPrimitiveShapeType;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Expected points come from the native 1.26.60.5 builders (vtable slot 7 of each shape renderer) run under
 * emulation with the same inputs, relative to the shape location.
 */
class PrimitiveShapeGeometryTest {

    private static final float EPSILON = 1.0E-4F;

    @Test
    void rotatesTheLineEndAroundItsStartInDegrees() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Line, new Position3f(0F, 0F, 0F),
                1F, new Position3f(30F, 40F, 50F), new PrimitiveShape.Line(new Position3f(1F, 2F, 3F))));

        assertArrayEquals(new float[]{0F, 0F, 0F, 1.24712F, .34187F, 3.5111F}, lines, EPSILON);
    }

    @Test
    void centersTheBoxOnItsLocationAndTurnsItThere() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Box, new Position3f(5F, 6F, 7F),
                1F, new Position3f(0F, 90F, 0F), new PrimitiveShape.Box(new Position3f(1F, 2F, 3F))));

        assertEquals(12 * 6, lines.length);
        final Set<String> corners = new HashSet<>();
        for (int i = 0; i < lines.length; i += 3) {
            corners.add(Math.round(lines[i] * 2) + "," + Math.round(lines[i + 1] * 2) + "," + Math.round(lines[i + 2] * 2));
        }
        // The corners (+-0.5, +-1, +-1.5) turned right-handed around Y swap x and z, in half blocks here.
        assertEquals(Set.of("-3,-2,-1", "-3,-2,1", "3,-2,-1", "3,-2,1", "-3,2,-1", "-3,2,1", "3,2,-1", "3,2,1"), corners);
    }

    @Test
    void drawsSphereAsThreeTableCircles() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Sphere, null,
                2F, null, new PrimitiveShape.Segments(4)));

        assertArrayEquals(new float[]{
            2, 0, 0, 0, 0, 2, 0, 0, 2, -2, 0, 0, -2, 0, 0, 0, 0, -2, 0, 0, -2, 2, 0, 0,
            -2, 0, 0, 0, 2, 0, 0, 2, 0, 2, 0, 0, 2, 0, 0, 0, -2, 0, 0, -2, 0, -2, 0, 0,
            0, -2, 0, 0, 0, 2, 0, 0, 2, 0, 2, 0, 0, 2, 0, 0, 0, -2, 0, 0, -2, 0, -2, 0
        }, lines, EPSILON);
    }

    @Test
    void drawsTheArrowHeadWithAnUnnormalizedBasis() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Arrow, new Position3f(1F, 1F, 1F),
                3F, null, new PrimitiveShape.Arrow(new Position3f(2F, 3F, 4F), .5F, 1F, (short) 4)));

        assertEquals(13 * 6, lines.length);
        // Base circle, then tip and base-center spokes, then the shaft. The arrow ignores the shape scale.
        assertArrayEquals(new float[]{.86637F, 2.53452F, 2.06459F, 1.79494F, 1.58988F, 2.38482F}, slice(lines, 0), EPSILON);
        assertArrayEquals(new float[]{.86637F, 2.53452F, 2.06459F, 1F, 2F, 3F}, slice(lines, 4), EPSILON);
        assertArrayEquals(new float[]{.86637F, 2.53452F, 2.06459F, .86637F, 1.73274F, 2.59911F}, slice(lines, 5), EPSILON);
        assertArrayEquals(new float[]{0F, 0F, 0F, 1F, 2F, 3F}, slice(lines, 12), EPSILON);
    }

    @Test
    void addsCylinderSideLinesAtEveryFourthSegment() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Cylinder, null,
                1F, null, new PrimitiveShape.Cylinder(1F, 1F, 2F, 8)));

        assertEquals(18 * 6, lines.length);
        assertArrayEquals(new float[]{1F, 1F, 0F, .70711F, 1F, .70711F}, slice(lines, 0), EPSILON);
        assertArrayEquals(new float[]{1F, 1F, 0F, 1F, -1F, 0F}, slice(lines, 16), EPSILON);
        assertArrayEquals(new float[]{-1F, 1F, 0F, -1F, -1F, 0F}, slice(lines, 17), EPSILON);
    }

    @Test
    void leavesThePyramidDepthUnscaled() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Pyramid, null,
                2F, null, new PrimitiveShape.Pyramid(1F, 4F, 1.5F)));

        assertEquals(8 * 6, lines.length);
        assertArrayEquals(new float[]{-1F, -1.5F, -2F, 1F, -1.5F, -2F}, slice(lines, 0), EPSILON);
        assertArrayEquals(new float[]{0F, 1.5F, 0F, -1F, -1.5F, -2F}, slice(lines, 4), EPSILON);
    }

    @Test
    void drawsEllipsoidLinesOnEveryFourthBandAndStep() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Ellipsoid, null,
                1F, null, new PrimitiveShape.Ellipsoid(new Position3f(1F, 2F, 3F), 8)));

        assertEquals(64 * 6, lines.length);
        assertArrayEquals(new float[]{0F, 2F, 0F, 0F, 2F, 0F}, slice(lines, 0), EPSILON);
        assertArrayEquals(new float[]{0F, 2F, 0F, .38268F, 1.84776F, 0F}, slice(lines, 1), EPSILON);
        assertArrayEquals(new float[]{0F, 1.84776F, 1.14805F, 0F, 1.41421F, 2.12132F}, slice(lines, 21), EPSILON);
    }

    @Test
    void connectsEveryConeBasePointToTheApex() {
        final float[] lines = PrimitiveShapeGeometry.lines(shape(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Cone, null,
                1F, null, new PrimitiveShape.Cone(1F, .5F, 2F, 2)));

        assertArrayEquals(new float[]{
            0, 1, 0, 1, -1, 0, 1, -1, 0, -1, -1, 0,
            0, 1, 0, -1, -1, 0, -1, -1, 0, 1, -1, 0
        }, lines, EPSILON);
    }

    private static float[] slice(final float[] lines, final int line) {
        final float[] slice = new float[6];
        System.arraycopy(lines, line * 6, slice, 0, 6);
        return slice;
    }

    private static PrimitiveShape shape(final ScriptModuleMinecraft_ScriptPrimitiveShapeType type, final Position3f location, final float scale,
                                        final Position3f rotation, final PrimitiveShape.Data data) {
        return new PrimitiveShape(1L, type, location, scale, rotation, null, null, null, null, null, data);
    }

}
