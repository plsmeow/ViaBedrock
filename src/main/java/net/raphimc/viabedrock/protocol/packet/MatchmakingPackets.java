/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.type.Types;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.MatchmakingState;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.storage.NativeToastQueue;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

/**
 * Shows matchmaking queue changes as the native matchmaking toasts. The native state dispatch (0x146bb5280-0x146bb6ba7)
 * formats the same {@code matchmaking.toast.*} keys for each state. The interactive queue popup needs its native scene
 * and is not shown.
 */
public final class MatchmakingPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.MATCHMAKING_STATE, null, wrapper -> {
            wrapper.cancel();
            final MatchmakingState state = MatchmakingState.getByValue(wrapper.read(Types.UNSIGNED_BYTE), MatchmakingState.Idle);
            final String destination = wrapper.read(BedrockTypes.STRING); // destination name
            final Options options = wrapper.read(Types.BOOLEAN) // optional options
                    ? new Options(wrapper.read(BedrockTypes.STRING), wrapper.read(Types.BOOLEAN)) : null;
            if (ResourcePackStorage.nativeUiContext(wrapper.user(), NativeHudInputs.CHANNEL) == 0) {
                return;
            }
            final TextDefinitions texts = wrapper.user().get(ResourcePackStorage.class).getTexts();
            final String message = message(state, destination, options, texts);
            if (message != null) {
                HudPackets.presentToast(wrapper.user(), wrapper.user().get(NativeToastQueue.class)
                        .add(new NativeToastQueue.Toast(message, "")));
            }
        });
    }

    /**
     * Returns the native toast text for a state, or null when the state shows no toast. The cancel and requeue states use
     * the triggering player's name when the source is not the local player.
     */
    static String message(final MatchmakingState state, final String destination, final Options options,
                          final TextDefinitions texts) {
        return switch (state) {
            case Matchmaking -> texts.translate("matchmaking.toast.inQueue", destination);
            case MatchFound -> texts.translate("matchmaking.toast.loading", destination);
            case Canceled -> {
                if (options != null && options.local()) {
                    yield texts.translate("matchmaking.toast.queueCanceled");
                }
                if (options != null && !options.player().isEmpty()) {
                    yield texts.translate("matchmaking.toast.canceledByPlayer", options.player());
                }
                yield texts.translate("matchmaking.toast.canceled");
            }
            case PlayerLeftParty -> texts.translate("matchmaking.toast.partyLeftQueue");
            case PlayerLeftServer -> {
                if (options != null && options.local()) {
                    yield texts.translate("matchmaking.toast.localPlayerLeftServer");
                }
                if (options != null && !options.player().isEmpty()) {
                    yield texts.translate("matchmaking.toast.playerLeftServer", options.player());
                }
                yield texts.translate("matchmaking.toast.canceled");
            }
            case ServerShutdown -> texts.translate("matchmaking.toast.serverShutdown");
            case TimedOut -> texts.translate("matchmaking.toast.timedOut");
            case RequeueAsParty -> texts.translate("matchmaking.toast.requeueAsParty");
            case Idle -> null;
        };
    }

    private MatchmakingPackets() {
    }

    public record Options(String player, boolean local) {
    }

}
