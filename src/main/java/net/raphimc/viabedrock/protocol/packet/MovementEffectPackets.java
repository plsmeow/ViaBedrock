/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.MovementEffect;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public final class MovementEffectPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.MOVEMENT_EFFECT, null, wrapper -> {
            final long runtimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG);
            final int type = wrapper.read(BedrockTypes.VAR_INT);
            final int duration = wrapper.read(BedrockTypes.VAR_INT);
            final long tick = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG);
            if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                throw new IllegalArgumentException("Unexpected movement effect fields");
            }
            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(runtimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }
            final PlayerPredictionStorage predictions = wrapper.user().get(PlayerPredictionStorage.class);
            final long frame = predictions.clientFrame(tick);
            final boolean localPlayer = entity == wrapper.user().get(EntityTracker.class).getClientPlayer();
            final MovementEffect effect = new MovementEffect(entity.javaId(), type, duration, tick, frame,
                    localPlayer ? predictions.inputTick() : 0, localPlayer ? predictions.inputFrame() : -1, predictions.oldestInputTick());
            entity.setMovementEffect(effect);
            if (wrapper.user().get(ChannelStorage.class).hasChannel(MovementEffect.CHANNEL)) {
                wrapper.setPacketType(ClientboundPackets26_3.CUSTOM_PAYLOAD);
                wrapper.write(Types.STRING, MovementEffect.CHANNEL);
                wrapper.write(MovementEffect.TYPE, effect);
            } else {
                wrapper.cancel();
            }
        });
    }

    private MovementEffectPackets() {
    }

}
