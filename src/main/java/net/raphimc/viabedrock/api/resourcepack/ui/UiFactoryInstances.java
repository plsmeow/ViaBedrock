/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/** Live children of one native UI factory. Creation identity survives binding refreshes, not replacement. */
public final class UiFactoryInstances {

    private final List<Instance> instances = new ArrayList<>();
    private long nextId;

    public Instance create(final JsonObject properties) {
        final Instance instance = new Instance(Math.incrementExact(this.nextId), properties);
        final var exclusive = properties.get("exclusive");
        final boolean replace = exclusive != null && exclusive.isJsonPrimitive()
                && exclusive.getAsJsonPrimitive().isBoolean() && exclusive.getAsBoolean();
        final long retained = this.instances.stream().filter(child -> !replace || !child.name().equals(instance.name())).count();
        if (retained >= JsonUiProgram.MAX_NODES) {
            throw new IllegalArgumentException("UI factory exceeds its instance limit");
        }
        if (replace) {
            this.instances.removeIf(child -> child.name().equals(instance.name()));
        }
        this.nextId = instance.id;
        this.instances.add(instance);
        return instance;
    }

    public List<Instance> instances() {
        return List.copyOf(this.instances);
    }

    /** A late completion can only retire the creation that emitted it. */
    public boolean retire(final long id) {
        return this.instances.removeIf(instance -> instance.id == id);
    }

    public record Instance(long id, JsonObject properties) {

        public Instance {
            if (id < 1) {
                throw new IllegalArgumentException("Invalid UI factory instance identity");
            }
            properties = properties.deepCopy();
            for (final String key : List.of("name", "control_id")) {
                final var value = properties.get(key);
                if (value != null && (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())) {
                    throw new IllegalArgumentException("Unsupported UI factory " + key);
                }
            }
        }

        @Override
        public JsonObject properties() {
            return this.properties.deepCopy();
        }

        public String name() {
            return this.properties.has("name") ? this.properties.get("name").getAsString() : "";
        }
    }

}
