/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import org.junit.jupiter.api.Test;
import net.raphimc.viabedrock.protocol.model.ItemAnimationData;
import net.raphimc.viabedrock.api.model.NativeItemStackData;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ItemIdentityTest {

    private static final NativeItemStackData STACK = NativeItemStackData.fromItem(new BedrockItem(1));

    @Test
    void preservesUnrelatedCustomDataAndDoesNotMutateSharedMappings() {
        final CompoundTag original = new CompoundTag();
        final CompoundTag nested = new CompoundTag();
        nested.putInt("value", 17);
        original.put("nested", nested);
        original.putInt("viabedrock:creative_entry", 23);
        original.putString(ItemDataRewriter.BEDROCK_IDENTIFIER_TAG, "old");
        final String identifier = "probe:custom_item";
        final CompoundTag result = ItemDataRewriter.withBedrockItemData(original, identifier, new ItemAnimationData(1440000, List.of("probe:tag"), 13, null, false), STACK);
        assertEquals(identifier, result.getString(ItemDataRewriter.BEDROCK_IDENTIFIER_TAG));
        assertEquals(1440000, result.getInt(ItemDataRewriter.BEDROCK_USE_DURATION_TAG));
        assertFalse(original.contains(ItemDataRewriter.BEDROCK_USE_DURATION_TAG));
        assertFalse(original.contains(ItemDataRewriter.BEDROCK_ANIMATION_TAG));
        assertEquals(13, result.getCompoundTag(ItemDataRewriter.BEDROCK_ANIMATION_TAG).getInt("swing_duration_ticks"));
        assertFalse(ItemDataRewriter.withBedrockItemData(result, identifier, ItemAnimationData.EMPTY, STACK)
                .contains(ItemDataRewriter.BEDROCK_ANIMATION_TAG));
        assertFalse(ItemDataRewriter.withBedrockItemData(result, identifier, ItemAnimationData.EMPTY, STACK)
                .contains(ItemDataRewriter.BEDROCK_USE_DURATION_TAG));
        assertEquals(original.getInt("viabedrock:creative_entry"), result.getInt("viabedrock:creative_entry"));
        assertEquals(nested, result.getCompoundTag("nested"));
        result.getCompoundTag("nested").putInt("value", 99);
        assertEquals(17, nested.getInt("value"));
        assertNotEquals(identifier, original.getString(ItemDataRewriter.BEDROCK_IDENTIFIER_TAG));
    }

    @Test
    void replacesAirContinuationMetadataWithoutMutatingThePreviousStack() {
        final CompoundTag projectile = ItemDataRewriter.withBedrockItemData(null, "probe:shared_carrier",
                ItemAnimationData.EMPTY, STACK, true, true);
        final CompoundTag ordinary = ItemDataRewriter.withBedrockItemData(projectile, "probe:shared_carrier",
                ItemAnimationData.EMPTY, STACK, false);
        assertTrue(projectile.getBoolean(ItemDataRewriter.BEDROCK_AIR_USE_TAG));
        assertTrue(projectile.getBoolean(ItemDataRewriter.BEDROCK_USE_RELEASE_TAG));
        assertFalse(ordinary.getBoolean(ItemDataRewriter.BEDROCK_USE_RELEASE_TAG));
        assertFalse(ordinary.getBoolean(ItemDataRewriter.BEDROCK_AIR_USE_TAG));
        assertTrue(ordinary.contains(ItemDataRewriter.BEDROCK_AIR_USE_TAG));
    }

    @Test
    void keepsDifferentNativeAliasesDistinctDespiteTheirSharedJavaMapping() {
        final String first = "minecraft:apple";
        final String second = "probe:apple";
        final CompoundTag a = ItemDataRewriter.withBedrockItemData(null, first, ItemAnimationData.EMPTY, STACK);
        final CompoundTag b = ItemDataRewriter.withBedrockItemData(null, second, ItemAnimationData.EMPTY, STACK);
        assertNotEquals(a, b);
        assertEquals(a, ItemDataRewriter.withBedrockItemData(a, first, ItemAnimationData.EMPTY, STACK));
        assertEquals(b, ItemDataRewriter.withBedrockItemData(a, second, ItemAnimationData.EMPTY, STACK));
    }

}
