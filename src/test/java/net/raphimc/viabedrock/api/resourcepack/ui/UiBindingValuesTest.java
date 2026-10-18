/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UiBindingValuesTest {

    @Test
    void deeplyNestedScopesKeepEveryOverrideAndRemovalPastTheFlatteningBound() {
        final Map<String, JsonElement> base = new HashMap<>();
        for (int index = 0; index < 50; index++) {
            base.put("$global_" + index, new JsonPrimitive(index));
        }
        final Map<String, JsonElement> expected = new HashMap<>(base);
        Map<String, JsonElement> scope = base;
        for (int depth = 0; depth < 60; depth++) {
            final UiBindingValues values = new UiBindingValues(scope);
            values.put("$depth", new JsonPrimitive(depth));
            expected.put("$depth", new JsonPrimitive(depth));
            if (depth % 7 == 0) {
                values.remove("$global_" + depth % 50);
                expected.remove("$global_" + depth % 50);
            }
            if (depth % 11 == 0) {
                values.put("$global_" + (depth + 3) % 50, new JsonPrimitive(-depth));
                expected.put("$global_" + (depth + 3) % 50, new JsonPrimitive(-depth));
            }
            if (depth == 30) {
                // A key removed at depth 0 returns deeper in the chain.
                values.put("$global_0", new JsonPrimitive(1000));
                expected.put("$global_0", new JsonPrimitive(1000));
            }
            assertEquals(expected, new HashMap<>(values), "depth " + depth);
            for (final String key : expected.keySet()) {
                assertEquals(expected.get(key), values.get(key), key + " at depth " + depth);
            }
            scope = values;
        }
    }

}
