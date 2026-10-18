/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class InventoryItemFilterTest {

    @Test
    void nativeTypedOverridesAndColorOverflowKeepLightingSeparateFromAlpha() throws Exception {
        try (var stream = getClass().getResourceAsStream("/ui/native-inventory-item-filter.json")) {
            assertNotNull(stream);
            final var reference = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (final var value : reference.getAsJsonArray("rows")) {
                final var row = value.getAsJsonObject();
                final float multiplier = InventoryItemFilter.lightMultiplier(row.get("disabled").getAsBoolean(), row.get("value"));
                assertEquals(row.get("multiplierBits").getAsInt(), Float.floatToRawIntBits(multiplier), row.toString());
                assertEquals(row.get("color").getAsInt(), InventoryItemFilter.color(0xFFFFFFFF, multiplier), row.toString());
            }
        }
        assertEquals(0x80081020, InventoryItemFilter.color(0x80102040, .5F));
    }

}
