/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.api.model.CameraAimAssistMessage;
import net.raphimc.viabedrock.api.model.CameraAimAssistView;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** Publishes complete catalogs only when changed, with independent actor metadata diffs. */
public final class CameraAimAssistBridge {

    private long sequence;
    private long viewSequence = -1;
    private CameraAimAssistView published;
    private boolean available;
    private Map<UUID, CameraAimAssistMessage.Binding> bindings = Map.of();

    public boolean accepts(final long sequence, final CameraAimAssistView.Context camera) {
        return this.available && this.viewSequence == sequence && Objects.equals(this.published.camera(), camera);
    }

    public void publish(final CameraAimAssistView view, final List<Entity> entities, final Entity localPlayer, final boolean force,
                        final Consumer<CameraAimAssistMessage> send, final Consumer<String> warning) {
        if (force || !view.equals(this.published)) {
            byte[] encoded = null;
            try {
                encoded = CameraAimAssistMessage.encode(view);
            } catch (final IllegalArgumentException | IndexOutOfBoundsException exception) {
                warning.accept("Aim-assist client state exceeds transport limits: " + exception.getMessage());
            }
            this.published = view;
            this.available = encoded != null;
            if (!this.available) {
                this.viewSequence = -1;
                send.accept(new CameraAimAssistMessage.Withdraw(++this.sequence));
                this.bindings = Map.of();
                return;
            }
            this.viewSequence = ++this.sequence;
            CameraAimAssistMessage.split(this.viewSequence, force, encoded, send);
        }
        if (!this.available) {
            return;
        }
        final Map<UUID, CameraAimAssistMessage.Binding> current = new HashMap<>();
        for (final var entity : entities) {
            final var binding = new CameraAimAssistMessage.Binding(0, entity.javaUuid(), entity.nativeLifetime(), entity.uniqueId(),
                    metadata(entity, ActorDataIds.AIM_ASSIST_PRIORITY_PRESET_ID), metadata(entity, ActorDataIds.AIM_ASSIST_PRIORITY_CATEGORY_ID),
                    metadata(entity, ActorDataIds.AIM_ASSIST_PRIORITY_ACTOR_ID), entity == localPlayer);
            current.put(binding.actor(), binding);
        }
        if (!force) {
            this.bindings.forEach((actor, binding) -> {
                if (!current.containsKey(actor)) {
                    send.accept(new CameraAimAssistMessage.Remove(++this.sequence, actor, binding.lifetime()));
                }
            });
        }
        current.forEach((actor, binding) -> {
            if (force || !binding.equals(this.bindings.get(actor))) {
                send.accept(binding.withSequence(++this.sequence));
            }
        });
        this.bindings = Map.copyOf(current);
    }

    private static int metadata(final Entity entity, final ActorDataIds id) {
        final var data = entity.entityData().get(id);
        return data != null && data.dataType() == EntityDataTypesBedrock.INT && data.value() instanceof Integer value ? value : 0;
    }

}
