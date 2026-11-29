/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ArmorTrimItemDataTest {

    @Test
    void nativeTrimIdsSelectTheJavaRegistryEntriesInRegistryOrder() {
        final var trim = ItemDataRewriter.armorTrim(trimmed("quartz", "coast"), registries());
        assertEquals(1, trim.material().id());
        assertEquals(2, trim.pattern().id());
    }

    @Test
    void incompleteOrUnregisteredTrimsLeaveTheJavaItemUntrimmed() {
        final CompoundTag missingPattern = trimmed("quartz", "coast");
        missingPattern.getCompoundTag("Trim").remove("Pattern");
        assertNull(ItemDataRewriter.armorTrim(missingPattern, registries()));
        final CompoundTag numericMaterial = trimmed("quartz", "coast");
        numericMaterial.getCompoundTag("Trim").put("Material", new IntTag(1));
        assertNull(ItemDataRewriter.armorTrim(numericMaterial, registries()));
        assertNull(ItemDataRewriter.armorTrim(trimmed("ruby", "coast"), registries()));
        assertNull(ItemDataRewriter.armorTrim(new CompoundTag(), registries()));
    }

    private static CompoundTag trimmed(final String material, final String pattern) {
        final CompoundTag trim = new CompoundTag();
        trim.putString("Material", material);
        trim.putString("Pattern", pattern);
        final CompoundTag tag = new CompoundTag();
        tag.put("Trim", trim);
        return tag;
    }

    private static CompoundTag registries() {
        final CompoundTag materials = new CompoundTag();
        materials.put("minecraft:amethyst", new CompoundTag());
        materials.put("minecraft:quartz", new CompoundTag());
        final CompoundTag patterns = new CompoundTag();
        patterns.put("minecraft:sentry", new CompoundTag());
        patterns.put("minecraft:dune", new CompoundTag());
        patterns.put("minecraft:coast", new CompoundTag());
        final CompoundTag registries = new CompoundTag();
        registries.put("minecraft:trim_material", materials);
        registries.put("minecraft:trim_pattern", patterns);
        return registries;
    }

}
