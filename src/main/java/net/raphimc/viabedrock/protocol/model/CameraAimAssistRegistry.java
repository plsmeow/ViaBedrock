/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.ActorPriorities;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Category;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Command;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Definitions;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData.Preset;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Connection-owned native definitions and pending command requests. Rendering activation is separate. */
public final class CameraAimAssistRegistry {

    private Map<String, Category> categories = Map.of();
    private Map<String, Preset> presets = Map.of();
    private Map<ActorKey, Integer> actorPriorities = Map.of();
    private Definitions definitions = new Definitions(List.of(), List.of(), 0);
    private Command pending;
    private Settings active;

    public Map<String, Category> categories() {
        return this.categories;
    }

    public Map<String, Preset> presets() {
        return this.presets;
    }

    public Map<ActorKey, Integer> actorPriorities() {
        return this.actorPriorities;
    }

    public Definitions definitions() {
        return this.definitions;
    }

    public Settings active() {
        return this.active;
    }

    /** Operation zero replaces both tables; one replaces only named entries. Unknown operations do nothing. */
    public void apply(final Definitions definitions) {
        if (definitions.operation() != 0 && definitions.operation() != 1) {
            return;
        }
        final Map<String, Category> categories = new HashMap<>(definitions.operation() == 0 ? Map.of() : this.categories);
        final Map<String, Preset> presets = new HashMap<>(definitions.operation() == 0 ? Map.of() : this.presets);
        for (final Preset preset : definitions.presets()) {
            presets.put(preset.name(), preset);
        }
        for (final Category category : definitions.categories()) {
            if (!category.name().isEmpty()) {
                categories.put(category.name(), category);
            }
        }
        // Bound the retained union, including nested lists, before replacing either accepted table.
        final var definitionsSnapshot = new Definitions(categories.values().stream().sorted(Comparator.comparing(Category::name)).toList(),
                presets.values().stream().sorted(Comparator.comparing(Preset::name)).toList(), 0);
        this.categories = Map.copyOf(categories);
        this.presets = Map.copyOf(presets);
        this.definitions = definitionsSnapshot;
    }

    /** Packet 339 upserts signed metadata-ID triples and retains omitted priorities. */
    public void apply(final ActorPriorities update) {
        final Map<ActorKey, Integer> priorities = new HashMap<>(this.actorPriorities);
        for (final var entry : update.entries()) {
            priorities.put(new ActorKey(entry.preset(), entry.category(), entry.actor()), entry.priority());
        }
        if (priorities.size() > CameraAimAssistData.MAX_TOTAL_ENTRIES) {
            throw new IllegalArgumentException("Too many retained aim-assist actor priorities");
        }
        this.actorPriorities = Map.copyOf(priorities);
    }

    /** The first two IDs belong to the local player; the third belongs to the candidate actor. */
    public int priority(final int presetId, final int categoryId, final int actorId) {
        return this.actorPriorities.getOrDefault(new ActorKey(presetId, categoryId, actorId), 0);
    }

    /** Unknown named presets leave even an earlier pending request untouched. Empty names bypass lookup. */
    public boolean submit(final Command command) {
        if (command.action() != 1 && !command.preset().isEmpty() && !this.presets.containsKey(command.preset())) {
            return false;
        }
        this.pending = command;
        return true;
    }

    /** Last request wins before the native update phase; invalid settings consume the request and retain active state. */
    public boolean tick() {
        final Command request = this.pending;
        this.pending = null;
        if (request == null) {
            return false;
        }
        if (request.action() == 1) {
            this.active = null;
            return true;
        }
        if (!valid(request.angleX(), request.angleY(), request.distance())) {
            return false;
        }
        this.active = new Settings(request.preset(), request.angleX(), request.angleY(), request.distance(), request.mode() != 0, request.debug());
        return true;
    }

    private static boolean valid(final float x, final float y, final float distance) {
        return Float.isFinite(x) && x >= 10 && x <= 90 && Float.isFinite(y) && y >= 10 && y <= 90
                && Float.isFinite(distance) && distance >= 1 && distance <= 16;
    }

    public record ActorKey(int preset, int category, int actor) {
    }

    public record Settings(String preset, float angleX, float angleY, float distance, boolean distanceMode, boolean debug) {
        public Settings {
            if (preset == null || preset.length() > 1024 || !valid(angleX, angleY, distance)) {
                throw new IllegalArgumentException("Invalid aim-assist settings");
            }
        }
    }

}
