/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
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

import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryAction;
import net.raphimc.viabedrock.api.model.NativeBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleResult;
import net.raphimc.viabedrock.api.model.NativeBundleResult;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryResult;
import net.raphimc.viabedrock.protocol.storage.NativePlayerRecipeState;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenRequest;
import net.raphimc.viabedrock.protocol.storage.PlayerInventoryScreenTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;

import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;

import net.raphimc.viabedrock.protocol.storage.NativeContainerUiState;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.storage.NativeCookingUiState;
import net.raphimc.viabedrock.api.model.NativeCookingMessage;
import net.raphimc.viabedrock.api.model.NativeCookingProgress;
import net.raphimc.viabedrock.api.model.NativeContainerAction;
import net.raphimc.viabedrock.api.model.NativeCookingAction;
import net.raphimc.viabedrock.api.model.NativeCookingHoldAction;
import net.raphimc.viabedrock.api.model.NativeCookingHoldResult;
import net.raphimc.viabedrock.api.model.NativeCookingSourceAction;
import net.raphimc.viabedrock.api.model.NativeCookingSourceResult;
import net.raphimc.viabedrock.api.model.NativeCookingQuery;
import net.raphimc.viabedrock.api.model.NativeCookingQueryResult;
import net.raphimc.viabedrock.api.model.NativeCookingActionResult;
import net.raphimc.viabedrock.api.model.NativeFurnaceOptions;
import net.raphimc.viabedrock.protocol.storage.InventoryOptionsStorage;
import net.raphimc.viabedrock.api.model.NativeContainerStatus;
import net.raphimc.viabedrock.api.model.NativeContainerMessage;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.base.ClientboundLoginPackets;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.packet.ServerboundConfigurationPackets1_21_9;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundConfigurationPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.api.model.CameraAimAssistActivation;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.CommandBlockEdit;
import net.raphimc.viabedrock.api.model.CommandMinecartEdit;
import net.raphimc.viabedrock.api.model.LocatorBarSnapshot;
import net.raphimc.viabedrock.api.model.NativeBlockIdentifiers;
import net.raphimc.viabedrock.api.model.NativeSkinChange;
import net.raphimc.viabedrock.api.resourcepack.ui.NativeUiContext;
import net.raphimc.viabedrock.api.model.NativeSkinFragment;
import net.raphimc.viabedrock.api.model.NativeCustomEntityMessage;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.EmoteAction;
import net.raphimc.viabedrock.protocol.provider.EmoteProvider;
import net.raphimc.viabedrock.api.model.ActorSpatialCommand;
import net.raphimc.viabedrock.api.model.NativeActorBoundsMessage;
import net.raphimc.viabedrock.api.model.NativeActorPickingMessage;
import net.raphimc.viabedrock.api.model.NativeActorAttack;
import net.raphimc.viabedrock.api.modinterface.ViaBedrockUtilityInterface;
import net.raphimc.viabedrock.api.model.PlayerInput;
import net.raphimc.viabedrock.api.model.PlayerBlockUse;
import net.raphimc.viabedrock.api.model.BlockUsePrediction;
import net.raphimc.viabedrock.api.model.ItemUsePrediction;
import net.raphimc.viabedrock.protocol.storage.BlockUseStorage;
import net.raphimc.viabedrock.api.model.PlayerPrediction;
import net.raphimc.viabedrock.api.model.PlayerMiningInput;
import net.raphimc.viabedrock.api.model.VehiclePrediction;
import net.raphimc.viabedrock.api.model.PlayerInputPermissions;
import net.raphimc.viabedrock.api.model.MovementEffect;
import net.raphimc.viabedrock.api.model.UnderwaterMovementAttribute;
import net.raphimc.viabedrock.api.model.FlightMovementContext;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.resourcepack.NativeResourcePayloadPack;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.DataValues;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.DisconnectFailReason;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.MinecraftPacketIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PacketViolationSeverity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PacketViolationType;
import net.raphimc.viabedrock.protocol.storage.NativeSkinStorage;
import net.raphimc.viabedrock.protocol.storage.SkinChangeStorage;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerModeStorage;
import net.raphimc.viabedrock.api.model.PlayerModeMessage;
import net.raphimc.viabedrock.protocol.storage.PlayerWaypointTracker;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.ClientSettingsStorage;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.storage.ChunkRadiusNegotiation;
import net.raphimc.viabedrock.protocol.storage.PacketSyncStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerInputStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.storage.VehiclePredictionStorage;
import net.raphimc.viabedrock.protocol.storage.HudVisibilityStorage;
import net.raphimc.viabedrock.protocol.storage.FogStorage;
import net.raphimc.viabedrock.protocol.storage.CameraEffectsStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

public final class MultiStatePackets {

    private static final PacketHandler DISCONNECT_HANDLER = wrapper -> {
        final DisconnectFailReason disconnectReason = DisconnectFailReason.getByValue(wrapper.read(BedrockTypes.VAR_INT), DisconnectFailReason.Unknown); // reason
        final boolean hasMessage = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT) == 0; // has message
        if (hasMessage) {
            final TextDefinitions translations = new TextDefinitions(List.of(
                    BedrockProtocol.MAPPINGS.getBedrockResourcePacks().get(DataValues.VANILLA_RESOURCE_PACK_KEY)));
            final String rawMessage = wrapper.read(BedrockTypes.STRING); // message
            wrapper.read(BedrockTypes.STRING); // filtered message
            final String translatedMessage = translations.translate(rawMessage);
            PacketFactory.writeJavaDisconnect(wrapper, translatedMessage + " §r(Reason: " + disconnectReason + ")");
        } else {
            PacketFactory.writeJavaDisconnect(wrapper, null);
        }
    };

    private static final PacketHandler PACKET_VIOLATION_WARNING_HANDLER = wrapper -> {
        final PacketViolationType type = PacketViolationType.getByValue(wrapper.read(BedrockTypes.VAR_INT), PacketViolationType.Unknown); // type
        final PacketViolationSeverity severity = PacketViolationSeverity.getByValue(wrapper.read(BedrockTypes.VAR_INT), PacketViolationSeverity.Unknown); // severity
        final int packetIdCause = wrapper.read(BedrockTypes.VAR_INT); // cause packet id
        final String context = wrapper.read(BedrockTypes.STRING); // context

        final MinecraftPacketIds packet = MinecraftPacketIds.getByValue(packetIdCause);

        final String reason = "§4Packet violation warning: §c"
            + type.name()
            + " (" + severity.name() + ")\n"
            + "Violating Packet: " + (packet != null ? packet.name() : packetIdCause) + "\n"
            + (context.isEmpty() ? "No context provided" : (" Context: '" + context + "'"))
            + "\n\nPlease report this issue on the ViaBedrock GitHub page!";
        PacketFactory.writeJavaDisconnect(wrapper, reason);
    };

    private static final PacketHandler NETWORK_STACK_LATENCY_HANDLER = wrapper -> {
        final long timestamp = wrapper.read(BedrockTypes.LONG_LE); // timestamp
        if (!wrapper.read(Types.BOOLEAN)) { // from server
            wrapper.cancel();
            return;
        }
        final int id = wrapper.user().get(PacketSyncStorage.class).addNetworkStackLatencyResponse(timestamp);
        wrapper.write(Types.INT, id); // parameter
    };

    private static final PacketHandler PONG_HANDLER = wrapper -> {
        final PacketSyncStorage packetSyncStorage = wrapper.user().get(PacketSyncStorage.class);
        final int id = wrapper.read(Types.INT); // parameter
        final Long timestamp = packetSyncStorage.getNetworkStackLatencyResponse(id);
        if (timestamp != null) {
            wrapper.write(BedrockTypes.LONG_LE, timestamp * 1_000_000L); // timestamp
            wrapper.write(Types.BOOLEAN, true); // from server
        } else {
            wrapper.cancel();
            if (!packetSyncStorage.handleSyncTask(id)) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received unexpected pong with id " + id);
            }
        }
    };

    public static final PacketHandler CLIENT_SETTINGS_HANDLER = wrapper -> {
        final String locale = wrapper.read(Types.STRING); // locale
        final byte viewDistance = wrapper.read(Types.BYTE); // view distance
        final int chatVisibility = wrapper.read(Types.VAR_INT); // chat visibility
        final boolean chatColors = wrapper.read(Types.BOOLEAN); // chat colors
        final short skinParts = wrapper.read(Types.UNSIGNED_BYTE); // skin parts
        final int mainHand = wrapper.read(Types.VAR_INT); // main hand
        final boolean textFiltering = wrapper.read(Types.BOOLEAN); // text filtering
        final boolean allowsListing = wrapper.read(Types.BOOLEAN); // allows listing
        final int particleStatus = wrapper.read(Types.VAR_INT); // particle status
        wrapper.user().put(new ClientSettingsStorage(locale, viewDistance, chatVisibility, chatColors, skinParts, mainHand, textFiltering, allowsListing, particleStatus));

        wrapper.write(BedrockTypes.VAR_INT, wrapper.user().get(ChunkRadiusNegotiation.class).updateRequest(viewDistance)); // radius
        wrapper.write(Types.BYTE, ProtocolConstants.BEDROCK_REQUEST_CHUNK_RADIUS_MAX_RADIUS); // max radius
    };

    public static final PacketHandler CUSTOM_PAYLOAD_HANDLER = wrapper -> {
        wrapper.cancel();
        final String channel = Key.namespaced(wrapper.read(Types.STRING)); // channel
        if (channel.equals(NativeUiContext.CHANNEL)) {
            final ResourcePackStorage resources = wrapper.user().get(ResourcePackStorage.class);
            if (resources != null) {
                final int before = resources.getUiContextGeneration();
                boolean confirmed;
                try {
                    confirmed = resources.confirmUiContext(wrapper.read(NativeUiContext.Confirmation.TYPE));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    confirmed = false;
                }
                if (confirmed || before != resources.getUiContextGeneration()) {
                    // Restore vanilla boss bars on withdrawal, or publish native HUD inputs after confirmation.
                    HudPackets.sendNativeRoot(wrapper.user());
                }
            }
            return;
        }
        if (channel.equals(NativeSkinChange.CHANNEL)) {
            final SkinChangeStorage changes = wrapper.user().get(SkinChangeStorage.class);
            if (changes != null && SkinChangeStorage.enabled(wrapper.user())) {
                try {
                    changes.accept(wrapper.read(NativeSkinChange.TYPE));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid envelopes never enter the native skin decoder.
                }
            }
            return;
        }
        if (channel.equals(EmoteAction.CHANNEL)) {
            if (EmoteProvider.actionsEnabled(wrapper.user())) {
                try {
                    EmoteProvider.handleAction(wrapper.user(), wrapper.read(EmoteAction.TYPE));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid controls cannot choose another actor or alter the current playback state.
                }
            }
            return;
        }
        if (channel.equals(PlayerInventoryScreenRequest.CHANNEL) || channel.equals(PlayerInventoryScreenRequest.DEFERRED_CHANNEL)) {
            final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
            if (screens != null && screens.enabled()) {
                try {
                    screens.request(wrapper.read(PlayerInventoryScreenRequest.TYPE), channel.equals(PlayerInventoryScreenRequest.DEFERRED_CHANNEL));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid messages cannot own a native opening or close another screen.
                }
            }
            return;
        }
        if (channel.equals(NativeCookingQuery.CHANNEL)) {
            if (NativeCookingUiState.queriesEnabled(wrapper.user())) {
                try {
                    final var query = wrapper.read(NativeCookingQuery.TYPE);
                    final var state = wrapper.user().get(NativeCookingUiState.class);
                    final boolean accepted = state.handleQuery(query);
                    NativeCookingUiState.sendUpdate(wrapper.user());
                    final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    result.write(Types.STRING, NativeCookingQueryResult.CHANNEL);
                    result.write(NativeCookingQueryResult.TYPE, new NativeCookingQueryResult(query, accepted));
                    result.send(BedrockProtocol.class);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Search never authorizes a transfer or selects another opening.
                }
            }
            return;
        }
        if (channel.equals(NativeCookingSourceAction.CHANNEL)) {
            if (NativeCookingUiState.sourcesEnabled(wrapper.user())) {
                try {
                    final var action = wrapper.read(NativeCookingSourceAction.TYPE);
                    final var state = wrapper.user().get(NativeCookingUiState.class);
                    final boolean accepted = state.handleSourceAction(action);
                    NativeCookingUiState.sendUpdate(wrapper.user());
                    final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    result.write(Types.STRING, NativeCookingSourceResult.CHANNEL);
                    result.write(NativeCookingSourceResult.TYPE, new NativeCookingSourceResult(action, accepted, state.current(action.source())));
                    result.send(BedrockProtocol.class);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // A malformed source command cannot start or replace a transfer gesture.
                }
            }
            return;
        }
        if (channel.equals(NativeCookingBundleAction.CHANNEL)) {
            if (NativeCookingUiState.bundlesEnabled(wrapper.user())) {
                try {
                    final var action = wrapper.read(NativeCookingBundleAction.TYPE);
                    final var state = wrapper.user().get(NativeCookingUiState.class);
                    final var outcome = state.handleBundleAction(action);
                    NativeCookingUiState.sendUpdate(wrapper.user());
                    final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    result.write(Types.STRING, NativeCookingBundleResult.CHANNEL);
                    result.write(NativeCookingBundleResult.TYPE,
                            NativeCookingBundleResult.reply(action, outcome == null ? null : outcome.successful(), state.current(action.source())));
                    result.send(BedrockProtocol.class);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Bundle inputs cannot replace the cooking publication's source authority.
                }
            }
            return;
        }
        if (channel.equals(NativeBundleAction.CHANNEL) || channel.equals(NativeBundleAction.SELECTION_CHANNEL)) {
            final var state = wrapper.user().get(NativePlayerRecipeState.class);
            if (state != null && state.actionsEnabled()) {
                try {
                    final var action = wrapper.read(channel.equals(NativeBundleAction.SELECTION_CHANNEL) ? NativeBundleAction.SELECTION_TYPE : NativeBundleAction.TYPE);
                    final var outcome = state.handleBundleAction(action);
                    state.tick();
                    final var message = state.publication();
                    final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    final var reply = NativeBundleResult.reply(action, message == null ? 0 : message.revision(), outcome == null ? null : outcome.successful());
                    if (wrapper.user().get(ChannelStorage.class).hasChannel(NativeBundleResult.CHANNEL)) {
                        result.write(Types.STRING, NativeBundleResult.CHANNEL);
                        result.write(NativeBundleResult.TYPE, reply);
                    } else {
                        result.write(Types.STRING, NativePlayerInventoryResult.CHANNEL);
                        result.write(NativePlayerInventoryResult.TYPE, reply.result());
                    }
                    result.send(BedrockProtocol.class);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid bundle inputs cannot choose another opening's sources.
                }
            }
            return;
        }
        if (channel.equals(NativePlayerInventoryAction.CHANNEL) || channel.equals(NativePlayerInventoryAction.AUTO_DESTROY_CHANNEL)) {
            final var state = wrapper.user().get(NativePlayerRecipeState.class);
            if (state != null && state.actionsEnabled()) {
                try {
                    final var action = wrapper.read(NativePlayerInventoryAction.TYPE);
                    final boolean accepted = action.channel().equals(channel) && state.handleAction(action);
                    state.tick();
                    final var message = state.publication();
                    final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    result.write(Types.STRING, NativePlayerInventoryResult.CHANNEL);
                    result.write(NativePlayerInventoryResult.TYPE, new NativePlayerInventoryResult(action.opening(), action.generation(),
                            action.request(), message == null ? 0 : message.revision(), accepted));
                    result.send(BedrockProtocol.class);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid or stale controls cannot choose a replacement opening's recipe.
                }
            }
            return;
        }
        if (channel.equals(NativeCookingHoldAction.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && NativeCookingUiState.holdsEnabled(wrapper.user())) {
                try {
                    final var user = wrapper.user();
                    final var action = wrapper.read(NativeCookingHoldAction.TYPE);
                    user.get(NativeCookingUiState.class).handleHoldAction(action, reply -> {
                        if (user.getProtocolInfo().getClientState() != State.PLAY) {
                            return;
                        }
                        final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
                        result.write(Types.STRING, NativeCookingHoldResult.CHANNEL);
                        result.write(NativeCookingHoldResult.TYPE, reply);
                        result.send(BedrockProtocol.class);
                    });
                    NativeCookingUiState.sendUpdate(wrapper.user());
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid hold phases cannot mutate inventory.
                }
            }
            return;
        }
        if (channel.equals(NativeCookingAction.CHANNEL)) {
            if (NativeCookingUiState.actionsEnabled(wrapper.user())) {
                try {
                    final var action = wrapper.read(NativeCookingAction.TYPE);
                    final var state = wrapper.user().get(NativeCookingUiState.class);
                    final boolean accepted = state.handleAction(action);
                    NativeCookingUiState.sendUpdate(wrapper.user());
                    final var result = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    result.write(Types.STRING, NativeCookingActionResult.CHANNEL);
                    result.write(NativeCookingActionResult.TYPE, new NativeCookingActionResult(action, accepted, state.current(action)));
                    result.send(BedrockProtocol.class);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Malformed or unsupported controls cannot authorize an ordinary Java recipe click.
                }
            }
            return;
        }
        if (channel.equals(CameraAimAssistActivation.Control.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY) {
                final var input = io.netty.buffer.Unpooled.wrappedBuffer(wrapper.read(Types.REMAINING_BYTES));
                try {
                    wrapper.user().get(CameraEffectsStorage.class).activateAimAssist(CameraAimAssistActivation.Control.TYPE.read(input));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Malformed or stale controls never become a native activation request.
                } finally {
                    input.release();
                }
            }
            return;
        }
        if (channel.equals(NativeActorAttack.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY) {
                try {
                    ClientPlayerPackets.handleNativeActorAttack(wrapper.user(), wrapper.read(NativeActorAttack.TYPE));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid coordinates or identities never become a Bedrock attack.
                }
            }
            return;
        }
        if (channel.equals(CommandBlockEdit.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY) {
                try {
                    final var edit = wrapper.read(CommandBlockEdit.TYPE);
                    WorldPackets.handleNativeCommandBlockEdit(wrapper.user(), edit);
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Malformed fields never become a Bedrock command edit.
                }
            }
            return;
        }
        if (channel.equals(CommandMinecartEdit.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY) {
                try {
                    CommandMinecartPackets.handleNativeEdit(wrapper.user(), wrapper.read(CommandMinecartEdit.TYPE));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Malformed fields never become a Bedrock command edit.
                }
            }
            return;
        }
        if (channel.equals(NativeFurnaceOptions.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(channel)) {
                final var input = io.netty.buffer.Unpooled.wrappedBuffer(wrapper.read(Types.REMAINING_BYTES));
                try {
                    InventoryPackets.handleNativeFurnaceOptions(wrapper.user(), NativeFurnaceOptions.TYPE.read(input));
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid preferences never mutate native state or reach the Bedrock server.
                } finally {
                    input.release();
                }
            }
            return;
        }
        if (channel.equals(NativeContainerMessage.CURRENT_CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(channel)
                    && wrapper.user().get(ChannelStorage.class).hasChannel(NativeContainerStatus.CHANNEL)) {
                try {
                    final var action = wrapper.read(NativeContainerAction.TYPE);
                    final var state = wrapper.user().get(NativeContainerUiState.class);
                    final var requests = wrapper.user().get(InventoryRequestTracker.class);
                    final var session = wrapper.user().get(GameSessionStorage.class);
                    final boolean ready = session != null && requests != null
                            && (session.isInventoryServerAuthoritative()
                                || requests.canStartRecipePlacement() && !requests.isPredictingClick());
                    if (!ready && action.mode() == NativeContainerAction.Mode.ACTIVATE) {
                        state.handleAction(new NativeContainerAction(action.menuId(), action.sequence(), action.revision(),
                                NativeContainerAction.Mode.DEACTIVATE, -1));
                    }
                    final boolean accepted = (ready || action.mode() == NativeContainerAction.Mode.DEACTIVATE)
                            && state.handleAction(action);
                    if (action.mode() == NativeContainerAction.Mode.ACTIVATE) {
                        final var status = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                        status.write(Types.STRING, NativeContainerStatus.CHANNEL);
                        status.write(NativeContainerStatus.TYPE,
                                new NativeContainerStatus(action.menuId(), action.sequence(), accepted));
                        status.send(BedrockProtocol.class);
                    }
                } catch (final IllegalArgumentException | IndexOutOfBoundsException malformed) {
                    // Invalid input never reaches prediction or ordinary Java inventory handling.
                }
            }
            return;
        }
        if (channel.equals("minecraft:unregister")) {
            final List<String> channels = Arrays.asList(new String(wrapper.read(Types.SERVERBOUND_CUSTOM_PAYLOAD_DATA), StandardCharsets.UTF_8).split("\0"));
            wrapper.user().get(ChannelStorage.class).removeChannels(channels);
            if (channels.contains(PlayerMiningInput.CHANNEL) || channels.contains(PlayerInputPermissions.CHANNEL)) {
                final EntityTracker entities = wrapper.user().get(EntityTracker.class);
                if (entities != null && entities.getClientPlayer() != null) {
                    entities.getClientPlayer().disableNativeMiningInput();
                }
            }
            if (channels.contains(Container.INCREMENTAL_DRAG_CHANNEL)) {
                wrapper.user().get(InventoryTracker.class).cancelQuickCraft();
            }
            if (channels.contains(PlayerBlockUse.CHANNEL) || channels.contains(BlockUsePrediction.CHANNEL)
                    || channels.contains(BlockUsePrediction.AIR_CHANNEL)
                    || channels.contains(PlayerInputPermissions.CHANNEL)) {
                InteractionPackets.stopBlockUse(wrapper.user());
            }
            if (channels.contains(ItemUsePrediction.CHANNEL) || channels.contains(PlayerInputPermissions.CHANNEL)) {
                wrapper.user().get(PlayerInputStorage.class).clearItemUsePrediction();
            }
            if (channels.contains(NativeSkinFragment.CHANNEL) || channels.contains(NativeSkinChange.Result.CHANNEL)) {
                SkinChangeStorage.refreshCapability(wrapper.user());
            }
            if (channels.contains(EmoteProvider.CHANNEL) || channels.contains(EmoteAction.Policy.CHANNEL)) {
                EmoteProvider.refreshActionCapability(wrapper.user());
            }
            final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
            if (screens != null) {
                screens.refreshCapability();
            }
            if (wrapper.user().has(NativeCookingUiState.class)) {
                wrapper.user().get(NativeCookingUiState.class).refreshActionCapability();
            }
            if (channels.contains(NativeFurnaceOptions.CHANNEL)) {
                InventoryOptionsStorage.sendNativeCapability(wrapper.user(), false);
            }
            if (channels.contains(PlayerInputPermissions.CHANNEL) && wrapper.user().has(PlayerInputStorage.class)) {
                wrapper.user().get(PlayerInputStorage.class).withdrawRawInput();
            }
            if (channels.contains(PlayerInputPermissions.CHANNEL) && wrapper.user().has(PlayerPredictionStorage.class)) {
                wrapper.user().get(PlayerPredictionStorage.class).discardPending();
            }
            if ((channels.contains(NativeContainerMessage.CURRENT_CHANNEL)
                    || channels.contains(NativeContainerMessage.FAMILIES_CHANNEL)
                    || channels.contains(NativeContainerStatus.CHANNEL))
                    && wrapper.user().has(NativeContainerUiState.class)) {
                wrapper.user().get(NativeContainerUiState.class).clearActions();
            }
            if ((channels.contains(NativeCookingMessage.CHANNEL)
                    || channels.contains(NativeCookingProgress.CHANNEL))
                    && wrapper.user().has(NativeCookingUiState.class)) {
                wrapper.user().get(NativeCookingUiState.class).clear();
            }
            if (wrapper.user().has(VehiclePredictionStorage.class)) {
                wrapper.user().get(VehiclePredictionStorage.class).refresh();
            }
            if (NativeActorMessage.hasStateChannel(channels::contains)
                    && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendNativeActorSnapshots();
                wrapper.user().get(EntityTracker.class).sendNativePickingSnapshots();
            }
            return;
        }
        if (channel.equals(VehiclePrediction.CHANNEL)) {
            final VehiclePredictionStorage vehicles = wrapper.user().get(VehiclePredictionStorage.class);
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY && vehicles != null && vehicles.enabled()) {
                final VehiclePrediction prediction = wrapper.read(VehiclePrediction.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected vehicle prediction fields");
                }
                vehicles.record(prediction);
            }
            return;
        }
        if (channel.equals(PlayerMiningInput.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
                final PlayerMiningInput input = wrapper.read(PlayerMiningInput.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected mining input fields");
                }
                wrapper.user().get(EntityTracker.class).getClientPlayer().applyMiningInput(input);
            }
            return;
        }
        if (channel.equals(PlayerPrediction.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
                final PlayerPrediction prediction = wrapper.read(PlayerPrediction.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected player prediction fields");
                }
                wrapper.user().get(PlayerPredictionStorage.class).record(prediction);
            }
            return;
        }
        if (channel.equals(ItemUsePrediction.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
                final ItemUsePrediction prediction = wrapper.read(ItemUsePrediction.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected item-use prediction fields");
                }
                wrapper.user().get(PlayerInputStorage.class).recordItemUsePrediction(prediction);
            }
            return;
        }
        if (channel.equals(BlockUsePrediction.CHANNEL) || channel.equals(BlockUsePrediction.AIR_CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
                final BlockUsePrediction prediction = wrapper.read(channel.equals(BlockUsePrediction.AIR_CHANNEL)
                        ? BlockUsePrediction.AIR_TYPE : BlockUsePrediction.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected block-use prediction fields");
                }
                wrapper.user().get(BlockUseStorage.class).predict(prediction);
            }
            return;
        }
        if (channel.equals(PlayerBlockUse.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
                final PlayerBlockUse use = wrapper.read(PlayerBlockUse.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected block-use fields");
                }
                if (use.held()) {
                    wrapper.user().get(BlockUseStorage.class).hold();
                } else {
                    InteractionPackets.stopBlockUse(wrapper.user());
                }
            }
            return;
        }
        if (channel.equals(PlayerInput.CHANNEL)) {
            if (wrapper.user().getProtocolInfo().getClientState() == State.PLAY
                    && wrapper.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
                final PlayerInput input = wrapper.read(PlayerInput.TYPE);
                if (wrapper.read(Types.REMAINING_BYTES).length != 0) {
                    throw new IllegalArgumentException("Unexpected raw input fields");
                }
                wrapper.user().get(PlayerInputStorage.class).recordRawInput(input);
            }
            return;
        }
        if (channel.equals("minecraft:register")) {
            final List<String> channels = Arrays.asList(new String(wrapper.read(Types.SERVERBOUND_CUSTOM_PAYLOAD_DATA), StandardCharsets.UTF_8).split("\0"));
            wrapper.user().get(ChannelStorage.class).addChannels(channels);
            if (channels.contains(NativeResourcePayloadPack.CHANNEL)) {
                ResourcePackPackets.publishNativePayload(wrapper.user());
            }
            if (channels.contains(EmoteProvider.CHANNEL) || channels.contains(EmoteAction.Policy.CHANNEL)) {
                EmoteProvider.refreshActionCapability(wrapper.user());
            }
            final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
            if (screens != null) {
                screens.refreshCapability();
            }
            if (wrapper.user().has(NativeCookingUiState.class)) {
                wrapper.user().get(NativeCookingUiState.class).refreshActionCapability();
            }
            if (channels.contains(NativeFurnaceOptions.CHANNEL) && wrapper.user().has(InventoryOptionsStorage.class)) {
                wrapper.user().get(InventoryOptionsStorage.class).sendNativeSnapshot(wrapper.user());
            }
            WorldPackets.sendNativeCommandCapability(wrapper.user());
            InventoryPackets.sendIncrementalDragCapability(wrapper.user());
            if (channels.contains(LocatorBarSnapshot.CHANNEL) && wrapper.user().has(PlayerWaypointTracker.class)) {
                wrapper.user().get(PlayerWaypointTracker.class).sendSnapshot();
            }
            wrapper.user().get(NativeSkinStorage.class).flush();
            if (channels.contains(NativeSkinFragment.CHANNEL) || channels.contains(NativeSkinChange.Result.CHANNEL)) {
                SkinChangeStorage.refreshCapability(wrapper.user());
            }
            if ((NativeActorMessage.hasStateChannel(channels::contains)
                    || channels.contains(NativeActorBoundsMessage.CHANNEL)
                    || channels.contains(ActorSpatialCommand.CHANNEL)) && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendNativeActorSnapshots();
            }
            if ((channels.contains(NativeActorPickingMessage.CHANNEL) || NativeActorMessage.hasStateChannel(channels::contains))
                    && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendNativePickingSnapshots();
            }
            if (NativeCustomEntityMessage.channel(channels::contains) != null
                    && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendNativeCustomEntitySnapshot();
            }
            if (channels.contains(NativeBlockIdentifiers.CHANNEL)
                    && wrapper.user().has(ChunkTracker.class)) {
                wrapper.user().get(ChunkTracker.class).sendNativeBlockSnapshot();
            }
            if (channels.contains(MovementEffect.CHANNEL) && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendMovementEffectSnapshots();
            }
            if (channels.contains(UnderwaterMovementAttribute.CHANNEL) && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendUnderwaterMovementSnapshots();
            }
            if (channels.contains(FlightMovementContext.CHANNEL) && wrapper.user().has(EntityTracker.class)) {
                wrapper.user().get(EntityTracker.class).sendFlightMovementSnapshot();
            }
            if (channels.contains(PlayerModeMessage.CHANNEL) && wrapper.user().has(PlayerModeStorage.class)) {
                wrapper.user().get(PlayerModeStorage.class).send(wrapper.user(), false, 0);
            }
            HudPackets.sendNativeRoot(wrapper.user());
            wrapper.user().get(PlayerInputStorage.class).sendSnapshot();
            wrapper.user().get(HudVisibilityStorage.class).sendSnapshot();
            if (channels.contains(net.raphimc.viabedrock.api.model.FogState.CHANNEL)) {
                wrapper.user().get(FogStorage.class).sendSnapshot();
            }
            wrapper.user().get(CameraEffectsStorage.class).sendSnapshot();

            if (channels.contains(ViaBedrockUtilityInterface.CONFIRM_CHANNEL)) {
                ViaBedrockUtilityInterface.confirmPresence(wrapper.user());
            }
            if (channels.contains(net.raphimc.viabedrock.api.model.NativeProjectileOwnerMessage.CHANNEL)
                    && wrapper.user().has(net.raphimc.viabedrock.protocol.storage.EntityTracker.class)) {
                wrapper.user().get(net.raphimc.viabedrock.protocol.storage.EntityTracker.class).references().sendProjectileSnapshots(wrapper.user());
            }
        }
    };

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientboundTransition(ClientboundBedrockPackets.DISCONNECT,
            ClientboundPackets26_3.DISCONNECT, DISCONNECT_HANDLER,
            ClientboundLoginPackets.LOGIN_DISCONNECT, DISCONNECT_HANDLER,
            ClientboundConfigurationPackets26_3.DISCONNECT, DISCONNECT_HANDLER
        );
        protocol.registerClientboundTransition(ClientboundBedrockPackets.PACKET_VIOLATION_WARNING,
            ClientboundPackets26_3.DISCONNECT, PACKET_VIOLATION_WARNING_HANDLER,
            ClientboundLoginPackets.LOGIN_DISCONNECT, PACKET_VIOLATION_WARNING_HANDLER,
            ClientboundConfigurationPackets26_3.DISCONNECT, PACKET_VIOLATION_WARNING_HANDLER
        );
        protocol.registerClientboundTransition(ClientboundBedrockPackets.NETWORK_STACK_LATENCY,
            ClientboundPackets26_3.PING, NETWORK_STACK_LATENCY_HANDLER,
            State.LOGIN, (PacketHandler) wrapper -> {
                NETWORK_STACK_LATENCY_HANDLER.handle(wrapper);
                if (!wrapper.isCancelled()) {
                    wrapper.resetReader();
                    PONG_HANDLER.handle(wrapper);
                    if (!wrapper.isCancelled()) {
                        wrapper.setPacketType(ServerboundBedrockPackets.NETWORK_STACK_LATENCY);
                        wrapper.sendToServer(BedrockProtocol.class);
                        wrapper.cancel();
                    }
                }
            },
            ClientboundConfigurationPackets26_3.PING, NETWORK_STACK_LATENCY_HANDLER
        );

        protocol.registerServerbound(ServerboundPackets26_3.PONG, ServerboundBedrockPackets.NETWORK_STACK_LATENCY, PONG_HANDLER);
        protocol.registerServerboundTransition(ServerboundConfigurationPackets1_21_9.PONG, ServerboundBedrockPackets.NETWORK_STACK_LATENCY, PONG_HANDLER);
    }

    private MultiStatePackets() {
    }

}
