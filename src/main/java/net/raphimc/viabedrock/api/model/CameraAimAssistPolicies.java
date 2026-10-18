/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.model.CameraAimAssistData;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Native preset/category lookup and block policy. Geometry and the held-item cache belong to the caller. */
public final class CameraAimAssistPolicies {

    public static final CameraAimAssistPolicies EMPTY = new CameraAimAssistPolicies(new CameraAimAssistData.Definitions(List.of(), List.of(), 0));

    private static final Preset UNKNOWN_PRESET = new Preset(Set.of(), Set.of(), Set.of(), Map.of(), "", "");
    private static final Category UNKNOWN_CATEGORY = new Category(0, Map.of(), Map.of());

    private final Map<String, Preset> presets;
    private final Map<String, Category> categories;

    public CameraAimAssistPolicies(final CameraAimAssistData.Definitions definitions) {
        if (definitions.operation() != 0) {
            throw new IllegalArgumentException("Aim-assist policies require a complete definitions snapshot");
        }
        final Map<String, Preset> presets = new HashMap<>();
        for (final var preset : definitions.presets()) {
            final Map<String, String> items = new HashMap<>();
            for (final var item : preset.items()) {
                items.putIfAbsent(item.item(), item.category());
            }
            presets.put(preset.name(), new Preset(Set.copyOf(preset.blocks()), Set.copyOf(preset.blockTags()), Set.copyOf(preset.liquidItems()), Map.copyOf(items),
                    preset.handCategory() == null ? "minecraft:empty_hand" : preset.handCategory(),
                    preset.defaultCategory() == null ? "minecraft:default" : preset.defaultCategory()));
        }
        final Map<String, Category> categories = new HashMap<>();
        for (final var category : definitions.categories()) {
            if (!category.name().isEmpty()) {
                categories.put(category.name(), new Category(category.blockDefault() == null ? 1 : category.blockDefault(), priorities(category.blocks()), priorities(category.blockTags())));
            }
        }
        this.presets = Map.copyOf(presets);
        this.categories = Map.copyOf(categories);
    }

    public String category(final String preset, final String item) {
        final var policy = this.presets.getOrDefault(preset, UNKNOWN_PRESET);
        return item.isEmpty() ? policy.hand : policy.items.getOrDefault(item, policy.fallback);
    }

    /** The native cache samples item membership on a held-item refresh, then gates it with the cached eye material. */
    public boolean liquidItem(final String preset, final String item) {
        return this.presets.getOrDefault(preset, UNKNOWN_PRESET).liquidItems.contains(item);
    }

    /** Resolve the retained category name against the current tables without refreshing the held-item cache. */
    public Selection select(final String preset, final String category) {
        return new Selection(this.presets.getOrDefault(preset, UNKNOWN_PRESET), this.categories.getOrDefault(category, UNKNOWN_CATEGORY));
    }

    private static Map<String, Integer> priorities(final Collection<CameraAimAssistData.Priority> priorities) {
        final Map<String, Integer> values = new HashMap<>();
        for (final var priority : priorities) {
            values.putIfAbsent(priority.identifier(), priority.value());
        }
        return Map.copyOf(values);
    }

    public static final class Selection {
        private final Preset preset;
        private final Category category;

        private Selection(final Preset preset, final Category category) {
            this.preset = preset;
            this.category = category;
        }

        public CameraAimAssistBlocks.Block block(final String identifier, final Collection<String> tags, final CameraRaycast.Box bounds, final boolean liquid, final int liquidDepth) {
            Integer priority = this.category.blocks.get(identifier);
            boolean excluded = this.preset.blocks.contains(identifier);
            for (final String tag : tags) {
                excluded |= this.preset.tags.contains(tag);
                final Integer tagged = this.category.tags.get(tag);
                if (tagged != null && tagged > (priority == null ? -1 : priority)) {
                    priority = tagged;
                }
            }
            return new CameraAimAssistBlocks.Block(bounds, liquid, priority == null ? this.category.fallback : priority, excluded, liquidDepth);
        }
    }

    private record Preset(Set<String> blocks, Set<String> tags, Set<String> liquidItems, Map<String, String> items, String hand, String fallback) {
    }

    private record Category(int fallback, Map<String, Integer> blocks, Map<String, Integer> tags) {
    }

}
