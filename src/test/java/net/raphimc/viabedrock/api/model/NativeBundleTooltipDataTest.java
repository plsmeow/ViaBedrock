/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntArrayTag;
import net.raphimc.viabedrock.api.resourcepack.ui.BundleTooltipLayout;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeBundleTooltipDataTest {

    @Test
    void presentNonIntegerIdentitySelectsZeroContainerWhileMissingIdentityCannotPublish() {
        final var parent = item(1);
        parent.setTag(new CompoundTag());
        parent.tag().putString("bundle_id", "7");
        final var properties = new ItemStorageProperties(true, 4, 64, 12);
        final var snapshot = NativeBundleTooltipData.resolve(parent, properties, id -> {
            assertEquals(0, id);
            return new BedrockItem[]{BedrockItem.empty(), item(3)};
        });
        assertNotNull(snapshot);
        assertEquals(new NativeBundleTooltipData(0, 12, List.of(0, 3)), NativeBundleTooltipData.fromTag(snapshot.toTag()));
        parent.tag().remove("bundle_id");
        assertNull(NativeBundleTooltipData.resolve(parent, properties, id -> fail("Missing identity must not select a container")));
    }

    @Test
    void serializedSparseSnapshotRetainsPhysicalSlotsAcrossLaterContainerChanges() {
        final var parent = item(1);
        final var tag = new CompoundTag();
        tag.putInt("bundle_id", 7);
        parent.setTag(tag);
        final BedrockItem[] contents = {BedrockItem.empty(), item(2), BedrockItem.empty(), item(4)};
        final var snapshot = NativeBundleTooltipData.resolve(parent, new ItemStorageProperties(true, 4, 64, 12), id -> {
            assertEquals(7, id);
            return contents;
        });
        assertNotNull(snapshot);
        final var encoded = snapshot.toTag();
        contents[1].setAmount(9);
        contents[3] = BedrockItem.empty();
        final var received = NativeBundleTooltipData.fromTag(encoded);
        assertNotNull(received);
        assertEquals(List.of(-1, -1, 3, 1), BundleTooltipLayout.resolve(received).sourceSlots());
        assertArrayEquals(new int[]{0, 2, 0, 4}, encoded.getIntArrayTag("amounts").getValue());
    }

    @Test
    void bundleInteractionUpdatesControlAdmissionWithoutInventingAnEmptyContainer() {
        final var parent = item(1);
        final var tag = new CompoundTag();
        tag.putInt("bundle_id", 7);
        parent.setTag(tag);
        final var weights = new ItemStorageProperties(true, 4, 64);
        assertNull(NativeBundleTooltipData.resolve(parent, weights, id -> new BedrockItem[0]));
        final var components = new CompoundTag();
        final var interaction = new CompoundTag();
        interaction.putInt("num_viewable_slots", 12);
        components.put("minecraft:bundle_interaction", interaction);
        final var admitted = weights.withComponentData(components);
        assertNotNull(NativeBundleTooltipData.resolve(parent, admitted, id -> new BedrockItem[0]));
        assertNotNull(NativeBundleTooltipData.resolve(parent, admitted.withComponentData(new CompoundTag()), id -> new BedrockItem[0]));
        assertNull(NativeBundleTooltipData.resolve(parent, admitted, id -> null));
        interaction.putString("num_viewable_slots", "12");
        assertNull(NativeBundleTooltipData.resolve(parent, admitted.withComponentData(components), id -> new BedrockItem[0]));
    }

    @Test
    void malformedCountsAndUnverifiedViewLimitsCannotBecomeValidEmptyTooltips() {
        final var encoded = new NativeBundleTooltipData(7, 12, List.of(2, 0, 4)).toTag();
        encoded.put("amounts", new IntArrayTag(new int[]{2, -1, 4}));
        assertNull(NativeBundleTooltipData.fromTag(encoded));
        encoded.put("amounts", new IntArrayTag(new int[65]));
        assertNull(NativeBundleTooltipData.fromTag(encoded));
        encoded.put("amounts", new IntArrayTag(new int[]{2, 0, 4}));
        encoded.putInt("viewable_slots", 0);
        assertNull(NativeBundleTooltipData.fromTag(encoded));
        encoded.putInt("viewable_slots", 12);
        encoded.putInt("version", 99);
        assertNull(NativeBundleTooltipData.fromTag(encoded));
    }

    @Test
    void nativePresentationSurvivesTransportAndMalformedTextStaysUnavailable() {
        final var sent = new NativeBundleTooltipData(7, 12, List.of(2, 0, 4)).withPresentation("§dCustom Bag", "§7Custom storage\nText");
        final var encoded = sent.toTag();
        assertEquals(sent, NativeBundleTooltipData.fromTag(encoded));
        assertEquals("§dCustom Bag", encoded.getStringTag("primary_name").getValue());
        assertEquals("§7Custom storage\nText", encoded.getStringTag("empty_description").getValue());
        encoded.putInt("empty_description", 7);
        assertNull(NativeBundleTooltipData.fromTag(encoded));
        encoded.putString("empty_description", "Known description");
        encoded.putInt("primary_name", 7);
        assertNull(NativeBundleTooltipData.fromTag(encoded));
    }

    private static BedrockItem item(final int count) {
        final var item = new BedrockItem(1);
        item.setAmount(count);
        return item;
    }

}
