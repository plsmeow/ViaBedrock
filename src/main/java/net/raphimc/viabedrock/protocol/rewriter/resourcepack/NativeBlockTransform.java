/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.nbt.tag.IntTag;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;

/**
 * Physical block transforms selected by the protocol-2225 component decoder.
 * Keep matrix products and paired AABB sums in native float order. Model vertices use their separate coordinate transform.
 */
final class NativeBlockTransform {

    private final float[] matrix;

    NativeBlockTransform(final CompoundTag tag) {
        this.matrix = tag == null ? null : physicalMatrix(tag);
    }

    CustomBlockVisual.Box box(final double[] pixels) {
        final float[] minimum = new float[3];
        final float[] maximum = new float[3];
        for (int axis = 0; axis < 3; axis++) {
            minimum[axis] = Math.min((float) pixels[axis], (float) pixels[axis + 3]) / 16F;
            maximum[axis] = Math.max((float) pixels[axis], (float) pixels[axis + 3]) / 16F;
        }
        return this.project(minimum, maximum);
    }

    CustomBlockVisual.Box box(final CustomBlockVisual.Box normalized) {
        return this.project(new float[]{(float) normalized.minX(), (float) normalized.minY(), (float) normalized.minZ()},
                new float[]{(float) normalized.maxX(), (float) normalized.maxY(), (float) normalized.maxZ()});
    }

    private CustomBlockVisual.Box project(final float[] minimum, final float[] maximum) {
        if (this.matrix == null) {
            return bounds(minimum, maximum);
        }
        final float[] center = new float[3];
        final float[] half = new float[3];
        for (int axis = 0; axis < 3; axis++) {
            half[axis] = (maximum[axis] - minimum[axis]) * 0.5F;
            center[axis] = minimum[axis] + half[axis];
        }
        for (int axis = 0; axis < 3; axis++) {
            final float transformed = (this.matrix[axis + 4] * center[1] + this.matrix[axis] * center[0])
                + (this.matrix[axis + 12] + this.matrix[axis + 8] * center[2]);
            final float extent = (Math.abs(this.matrix[axis + 4]) * half[1] + Math.abs(this.matrix[axis]) * half[0])
                + (Math.abs(this.matrix[axis + 12]) * 0F + Math.abs(this.matrix[axis + 8]) * half[2]);
            minimum[axis] = Math.min(transformed - extent, transformed + extent);
            maximum[axis] = Math.max(transformed - extent, transformed + extent);
        }
        return bounds(minimum, maximum);
    }

    private static CustomBlockVisual.Box bounds(final float[] min, final float[] max) {
        return new CustomBlockVisual.Box(min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    private static float number(final CompoundTag tag, final String key) {
        return tag.get(key) instanceof FloatTag value ? value.asFloat() : 0F;
    }

    private static int turns(final CompoundTag tag, final String key) {
        return tag.get(key) instanceof IntTag value ? Math.max(value.asInt(), 0) % 4 : 0;
    }

    static float[] matrix(final CompoundTag tag) {
        float[] rotation = identity();
        final float[][] axes = {
            {1, 0, 0, 0, 0, 0, 1, 0, 0, -1, 0, 0, 0, 0, 0, 1},
            {0, 0, -1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1},
            {0, 1, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}
        };
        final int[] turns = {turns(tag, "RX"), turns(tag, "RY"), turns(tag, "RZ")};
        for (int axis = 2; axis >= 0; axis--) {
            for (int turn = 0; turn < turns[axis]; turn++) {
                rotation = multiply(rotation, axes[axis]);
            }
        }
        // Native quarter-turn matrices pass through quaternion extraction before scale and pivot application.
        rotation = quaternionMatrix(rotation);
        final float[] translation = {number(tag, "TX"), number(tag, "TY"), number(tag, "TZ")};
        final float[] rotationPivot = {number(tag, "RXP"), number(tag, "RYP"), number(tag, "RZP")};
        final float[] scalePivot = {number(tag, "SXP"), number(tag, "SYP"), number(tag, "SZP")};
        final float[] scale = {number(tag, "SX"), number(tag, "SY"), number(tag, "SZ")};
        float[] result = identity();
        for (int axis = 0; axis < 3; axis++) {
            result[axis + 12] = translation[axis] + rotationPivot[axis];
        }
        result = multiply(result, rotation);
        for (int row = 0; row < 4; row++) {
            final float shifted = (-rotationPivot[0] * result[row] - rotationPivot[1] * result[row + 4])
                - rotationPivot[2] * result[row + 8] + result[row + 12];
            final float unscaled = ((result[row] * scalePivot[0] + result[row + 4] * scalePivot[1])
                + result[row + 8] * scalePivot[2]) + shifted;
            result[row] *= scale[0];
            result[row + 4] *= scale[1];
            result[row + 8] *= scale[2];
            result[row + 12] = (-scalePivot[0] * result[row] - scalePivot[1] * result[row + 4])
                - scalePivot[2] * result[row + 8] + unscaled;
        }
        return result;
    }

    private static float[] physicalMatrix(final CompoundTag tag) {
        final float[] before = identity();
        final float[] after = identity();
        for (int axis = 0; axis < 3; axis++) {
            before[axis + 12] = 0.5F;
            after[axis + 12] = -0.5F;
        }
        return multiply(multiply(before, matrix(tag)), after);
    }

    private static float[] quaternionMatrix(final float[] m) {
        final float[] choices = {m[0] + m[5] + m[10], (m[0] - m[5]) - m[10], (m[5] - m[0]) - m[10], (m[10] - m[0]) - m[5]};
        int biggest = 0;
        for (int i = 1; i < choices.length; i++) {
            if (choices[i] > choices[biggest]) {
                biggest = i;
            }
        }
        final float value = (float) Math.sqrt(choices[biggest] + 1F) * 0.5F;
        final float multiplier = 0.25F / value;
        final float x;
        final float y;
        final float z;
        final float w;
        switch (biggest) {
            case 0 -> {
                w = value;
                x = (m[6] - m[9]) * multiplier;
                y = (m[8] - m[2]) * multiplier;
                z = (m[1] - m[4]) * multiplier;
            }
            case 1 -> {
                x = value;
                w = (m[6] - m[9]) * multiplier;
                y = (m[4] + m[1]) * multiplier;
                z = (m[8] + m[2]) * multiplier;
            }
            case 2 -> {
                y = value;
                w = (m[8] - m[2]) * multiplier;
                x = (m[4] + m[1]) * multiplier;
                z = (m[9] + m[6]) * multiplier;
            }
            default -> {
                z = value;
                w = (m[1] - m[4]) * multiplier;
                x = (m[8] + m[2]) * multiplier;
                y = (m[9] + m[6]) * multiplier;
            }
        }
        final float xx = x * (x + x);
        final float yy = y * (y + y);
        final float zz = z * (z + z);
        final float xy = x * (y + y);
        final float xz = x * (z + z);
        final float yz = y * (z + z);
        final float wx = w * (x + x);
        final float wy = w * (y + y);
        final float wz = w * (z + z);
        return new float[]{1F - yy - zz, xy + wz, xz - wy, 0, xy - wz, 1F - xx - zz, yz + wx, 0,
            xz + wy, yz - wx, 1F - xx - yy, 0, 0, 0, 0, 1};
    }

    private static float[] identity() {
        return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    private static float[] multiply(final float[] left, final float[] right) {
        final float[] result = new float[16];
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                result[column * 4 + row] = ((left[row] * right[column * 4] + left[row + 4] * right[column * 4 + 1])
                    + left[row + 8] * right[column * 4 + 2]) + left[row + 12] * right[column * 4 + 3];
            }
        }
        return result;
    }

}
