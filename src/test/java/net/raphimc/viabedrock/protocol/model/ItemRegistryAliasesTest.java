/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.libs.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class ItemRegistryAliasesTest {

    @Test
    void matchesActualNativeRegistryAliasGetters() throws Exception {
        final String path = System.getenv("STACKANVIL_NATIVE_ITEM_ALIASES");
        assumeTrue(path != null && !path.isBlank(), "Native ItemRegistry alias corpus is optional");
        final var registry = new ItemRegistry(new ItemEntry[0]);
        try (var reader = Files.newBufferedReader(Path.of(path))) {
            final var reference = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("nativeIngredientRegistry");
            for (final var value : reference.getAsJsonArray("lookupRows")) {
                final var row = value.getAsJsonObject();
                final String name = row.get("name").getAsString();
                assertEquals(row.get("hasComplexAlias").getAsBoolean(), registry.hasComplexAlias(name), name);
                assertEquals(row.getAsJsonArray("members").asList().stream().map(member -> member.getAsString()).toList(),
                        registry.complexAliasMembers(name), name);
            }
        }
    }

}
