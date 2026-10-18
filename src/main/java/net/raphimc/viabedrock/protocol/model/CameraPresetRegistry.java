/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Resolves received names without changing their instruction indexes or inventing missing parents. */
public final class CameraPresetRegistry {

    public static final CameraPresetRegistry EMPTY = new CameraPresetRegistry(List.of());
    private final List<CameraPreset> presets;
    private final Resolved[] resolved;
    private final List<String> unresolved;

    public CameraPresetRegistry(final List<CameraPreset> presets) {
        if (presets.size() > CameraPreset.MAX_PRESETS) {
            throw new IllegalArgumentException("Too many camera presets");
        }
        this.presets = List.copyOf(presets);
        this.resolved = new Resolved[presets.size()];
        final Map<String, Integer> indexes = new HashMap<>();
        final List<List<Integer>> children = new ArrayList<>(presets.size());
        for (int i = 0; i < presets.size(); i++) {
            if (indexes.putIfAbsent(presets.get(i).name(), i) != null) {
                throw new IllegalArgumentException("Duplicate camera preset: " + presets.get(i).name());
            }
            children.add(new ArrayList<>());
        }
        final ArrayDeque<Integer> ready = new ArrayDeque<>();
        for (int i = 0; i < presets.size(); i++) {
            final CameraPreset preset = presets.get(i);
            if (preset.parent().isEmpty()) {
                final Base base = Base.fromName(preset.name());
                if (base != null) {
                    this.resolved[i] = new Resolved(base, preset);
                    ready.addLast(i);
                }
            } else {
                final Integer parent = indexes.get(preset.parent());
                if (parent != null) {
                    children.get(parent).add(i);
                }
            }
        }
        while (!ready.isEmpty()) {
            final int parent = ready.removeFirst();
            for (final int child : children.get(parent)) {
                this.resolved[child] = new Resolved(this.resolved[parent].base,
                        presets.get(child).inherit(this.resolved[parent].preset));
                ready.addLast(child);
            }
        }
        final List<String> unresolved = new ArrayList<>();
        for (int i = 0; i < presets.size(); i++) {
            if (this.resolved[i] == null) {
                unresolved.add(presets.get(i).name());
            }
        }
        this.unresolved = List.copyOf(unresolved);
    }

    public List<CameraPreset> presets() {
        return this.presets;
    }

    public List<String> unresolved() {
        return this.unresolved;
    }

    public Resolved get(final long instructionIndex) {
        return instructionIndex >= 0 && instructionIndex < this.resolved.length
                ? this.resolved[(int) instructionIndex] : null;
    }

    public record Resolved(Base base, CameraPreset preset) { }

    public enum Base {
        FIRST_PERSON("minecraft:first_person"),
        THIRD_PERSON("minecraft:third_person"),
        THIRD_PERSON_FRONT("minecraft:third_person_front"),
        FREE("minecraft:free"),
        FOLLOW_ORBIT("minecraft:follow_orbit"),
        FIXED_BOOM("minecraft:fixed_boom");

        private final String name;

        Base(final String name) {
            this.name = name;
        }

        private static Base fromName(final String name) {
            for (final Base base : values()) {
                if (base.name.equals(name)) {
                    return base;
                }
            }
            return null;
        }
    }

}
