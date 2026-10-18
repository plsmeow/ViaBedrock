/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.google.common.collect.ImmutableBiMap;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ShieldItemDataTest {

    private final Map<Field, Object> previousMappings = new LinkedHashMap<>();

    @BeforeEach
    void installRegistry() throws Exception {
        final CompoundTag patterns = new CompoundTag();
        patterns.put("minecraft:stripe_top", new CompoundTag());
        patterns.put("minecraft:stripe_bottom", new CompoundTag());
        patterns.put("minecraft:base", new CompoundTag());
        final CompoundTag registries = new CompoundTag();
        registries.put("minecraft:banner_pattern", patterns);
        this.mapping("javaRegistries", registries);
        this.mapping("bedrockToJavaBannerPatterns", ImmutableBiMap.of(
                "bs", "minecraft:stripe_bottom", "ts", "minecraft:stripe_top"));
    }

    @AfterEach
    void restoreRegistry() throws Exception {
        for (final var entry : this.previousMappings.entrySet()) {
            entry.getKey().set(BedrockProtocol.MAPPINGS, entry.getValue());
        }
    }

    @Test
    void shieldCarriesItsBaseColorAndOrderedPatternsWithoutChangingNativeData() throws Exception {
        // The 1.26.60.5 native fixture shows a red front with a white bottom stripe.
        final CompoundTag tag = patternedTag();
        final CompoundTag before = tag.copy();
        final Item result = convert("minecraft:shield", tag);
        assertEquals(14, result.dataContainer().get(StructuredDataKey.BASE_COLOR));
        final var layers = result.dataContainer().get(StructuredDataKey.BANNER_PATTERNS);
        assertEquals(2, layers.length);
        assertEquals(1, layers[0].pattern().id());
        assertEquals(0, layers[0].dyeColor());
        assertEquals(0, layers[1].pattern().id());
        assertEquals(11, layers[1].dyeColor());
        assertEquals(before, tag);
    }

    @Test
    void plainShieldsAndUnrelatedItemsKeepTheirUndyedBase() throws Exception {
        assertNull(convert("minecraft:shield", null).dataContainer().get(StructuredDataKey.BASE_COLOR));
        final Item plain = convert("minecraft:shield", new CompoundTag());
        assertNull(plain.dataContainer().get(StructuredDataKey.BASE_COLOR));
        assertEquals(0, plain.dataContainer().get(StructuredDataKey.BANNER_PATTERNS).length);
        final Item other = convert("minecraft:stone", patternedTag());
        assertNull(other.dataContainer().get(StructuredDataKey.BASE_COLOR));
        assertNull(other.dataContainer().get(StructuredDataKey.BANNER_PATTERNS));
        final Item banner = convert("minecraft:banner", patternedTag());
        assertNull(banner.dataContainer().get(StructuredDataKey.BASE_COLOR));
        assertEquals(2, banner.dataContainer().get(StructuredDataKey.BANNER_PATTERNS).length);
    }

    @Test
    void matchesNativeSentinelDefaultAndInvalidColorsBeforeLimitingSourcePatterns() throws Exception {
        final CompoundTag tag = patternedTag();
        tag.putInt("Base", -1);
        assertEquals(0, convert("minecraft:shield", tag).dataContainer().get(StructuredDataKey.BASE_COLOR));
        tag.putInt("Base", 16);
        assertEquals(10, convert("minecraft:shield", tag).dataContainer().get(StructuredDataKey.BASE_COLOR));
        tag.remove("Base");
        assertEquals(15, convert("minecraft:shield", tag).dataContainer().get(StructuredDataKey.BASE_COLOR));
        final ListTag<CompoundTag> patterns = new ListTag<>(CompoundTag.class);
        for (int i = 0; i < 7; i++) {
            final var layer = new CompoundTag();
            layer.putString("Pattern", i == 0 ? "unknown" : "bs");
            layer.putInt("Color", i == 0 ? 16 : 15);
            patterns.add(layer);
        }
        tag.put("Patterns", patterns);
        final var layers = convert("minecraft:shield", tag).dataContainer().get(StructuredDataKey.BANNER_PATTERNS);
        assertEquals(6, layers.length);
        assertEquals(2, layers[0].pattern().id());
        assertEquals(10, layers[0].dyeColor());
        for (int i = 1; i < layers.length; i++) {
            assertEquals(1, layers[i].pattern().id());
            assertEquals(0, layers[i].dyeColor());
        }
    }

    private void mapping(final String name, final Object value) throws Exception {
        final Field field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(name);
        field.setAccessible(true);
        this.previousMappings.put(field, field.get(BedrockProtocol.MAPPINGS));
        field.set(BedrockProtocol.MAPPINGS, value);
    }

    private static Item convert(final String identifier, final CompoundTag tag) throws Exception {
        final StructuredDataContainer data = new StructuredDataContainer();
        final FullMappings mappings = (FullMappings) Proxy.newProxyInstance(FullMappings.class.getClassLoader(),
                new Class<?>[]{FullMappings.class}, (proxy, method, arguments) -> 0);
        final Field lookup = StructuredDataContainer.class.getDeclaredField("lookup");
        lookup.setAccessible(true);
        lookup.set(data, mappings);
        final Item result = new StructuredItem(1, 1, data);
        ItemDataRewriter.handleItem(null, identifier, new BedrockItem(358, (short) 0, (byte) 1, tag), tag, result);
        return result;
    }

    private static CompoundTag patternedTag() {
        final CompoundTag tag = new CompoundTag();
        tag.putInt("Base", 1);
        final ListTag<CompoundTag> layers = new ListTag<>(CompoundTag.class);
        final CompoundTag bottom = new CompoundTag();
        bottom.putString("Pattern", "bs");
        bottom.putInt("Color", 15);
        layers.add(bottom);
        final CompoundTag top = new CompoundTag();
        top.putString("Pattern", "ts");
        top.putInt("Color", 4);
        layers.add(top);
        tag.put("Patterns", layers);
        return tag;
    }

}
