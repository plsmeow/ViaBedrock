/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.nbt.tag.ListTag;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;

/**
 * Native selection components use a reflected, clamped origin/size box rather than collision endpoints.
 */
final class NativeBlockSelection {

    private NativeBlockSelection() {
    }

    static CustomBlockVisual.Box decode(final CompoundTag component) {
        if (!(component.get("enabled") instanceof ByteTag enabled) || enabled.asByte() == 0) {
            return null;
        }
        if (!(component.get("origin") instanceof ListTag<?> origin) || !(component.get("size") instanceof ListTag<?> size)) {
            // The wire description supplies both lists. Do not turn malformed descriptions into full blocks.
            return null;
        }
        final float[] minimum = new float[3];
        final float[] maximum = new float[3];
        for (int axis = 0; axis < 3; axis++) {
            final float offset = coordinate(origin, axis) + (axis == 1 ? 0F : 8F);
            final float first = clamp(offset * 0.0625F);
            final float second = clamp((coordinate(size, axis) + offset) * 0.0625F);
            final float low = Math.min(first, second);
            final float high = Math.max(first, second);
            final float half = (high - low) * 0.5F;
            final float center = low + half;
            minimum[axis] = (axis == 0 ? 1F - center : center) - half;
            maximum[axis] = (axis == 0 ? 1F - center : center) + half;
        }
        return new CustomBlockVisual.Box(minimum[0], minimum[1], minimum[2], maximum[0], maximum[1], maximum[2]);
    }

    private static float coordinate(final ListTag<?> list, final int index) {
        return index < list.size() && list.get(index) instanceof FloatTag number ? number.asFloat() : 0F;
    }

    private static float clamp(final float value) {
        return value > 1F ? 1F : value > 0F ? value : 0F;
    }

}
