/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;

/** Native inventory filtering changes item lighting independently of control opacity. */
public final class InventoryItemFilter {

    private InventoryItemFilter() {
    }

    public static float lightMultiplier(final boolean disabled, final JsonElement configured) {
        if (!disabled) {
            return 1;
        }
        if (configured != null && configured.isJsonPrimitive()) {
            final var value = configured.getAsJsonPrimitive();
            if (value.isBoolean()) {
                return value.getAsBoolean() ? 1 : 0;
            }
            if (value.isNumber()) {
                return value.getAsFloat();
            }
        }
        return .25F;
    }

    public static int color(final int color, final float lightMultiplier) {
        int result = color & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            final float value = ((color >>> shift) & 255) * lightMultiplier;
            // Native cvttss2si produces INT_MIN on NaN or positive overflow, then clamps to zero.
            final int channel = Float.isNaN(value) || value >= 0x1p31F ? 0 : Math.clamp((int) value, 0, 255);
            result |= channel << shift;
        }
        return result;
    }

}
