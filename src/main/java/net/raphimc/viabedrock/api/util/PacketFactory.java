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
package net.raphimc.viabedrock.api.util;

import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.Vector3d;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.Direction;
import com.viaversion.viaversion.exception.CancelException;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.libs.gson.JsonNull;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;

import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.NativeDeathText;
import net.raphimc.viabedrock.api.model.NativeContainerItems;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ServerboundLoadingScreenPacketType;
import net.raphimc.viabedrock.protocol.data.enums.java.EntityEvent;
import net.raphimc.viabedrock.protocol.data.enums.java.GameEventType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.CustomChatCompletionsAction;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.NativeContainerUiState;
import net.raphimc.viabedrock.protocol.storage.NativeCookingUiState;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestType;

import java.util.Arrays;
import java.util.List;

public final class PacketFactory {

    public static void sendJavaDeathMessage(final UserConnection user) {
        final var player = user.get(EntityTracker.class).getClientPlayer();
        if (!player.isDead()) {
            return;
        }
        final var message = user.get(GameSessionStorage.class).getDeathMessage();
        final boolean showReason = message != null && Boolean.TRUE.equals(user.get(GameRulesStorage.class).getGameRule("showDeathMessages"));
        final var channels = user.get(ChannelStorage.class);
        final String source = message != null ? user.get(GameSessionStorage.class).getDeathMessageSource() : "";
        final String projected = showReason ? message.asUnformattedString() : "";
        if (channels != null && channels.hasChannel(NativeDeathText.CHANNEL) && NativeActorMessage.hasStateChannel(channels::hasChannel)
                && NativeDeathText.canEncode(source, projected)) {
            final PacketWrapper nativeText = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
            nativeText.write(Types.STRING, NativeDeathText.CHANNEL);
            nativeText.write(NativeDeathText.TYPE, new NativeDeathText(player.nativeActorSnapshot().lifetime(), showReason ? source : "", projected));
            nativeText.send(BedrockProtocol.class);
        }
        final PacketWrapper death = PacketWrapper.create(ClientboundPackets26_3.PLAYER_COMBAT_KILL, user);
        death.write(Types.VAR_INT, player.javaId()); // entity id
        death.write(Types.TAG, showReason ? TextUtil.textComponentToNbt(message) : TextUtil.stringToNbt("")); // message
        death.send(BedrockProtocol.class);
    }

    /**
     * Opens the death screen when the spawned local player dies, whether or not DeathInfo arrives.
     *
     * @param wasAlive whether the player was alive before the packet that may have killed it
     */
    public static void sendJavaLocalDeath(final UserConnection user, final boolean wasAlive) {
        final var player = user.get(EntityTracker.class).getClientPlayer();
        if (wasAlive && player.isInitiallySpawned()) {
            sendJavaDeathMessage(user);
        }
    }

    public static void sendJavaBlockDestroyProgress(
            final UserConnection user,
            final int id,
            final BlockPosition position,
            final int stage) {
        final PacketWrapper blockDestruction =
                PacketWrapper.create(ClientboundPackets26_3.BLOCK_DESTRUCTION, user);
        blockDestruction.write(Types.VAR_INT, id); // id
        blockDestruction.write(Types.BLOCK_POSITION1_14, position); // position
        blockDestruction.write(Types.BYTE, (byte) stage); // destroy stage
        blockDestruction.send(BedrockProtocol.class);
    }

    public static void sendJavaSystemChat(final UserConnection user, final Tag message) {
        final PacketWrapper systemChat =
                PacketWrapper.create(ClientboundPackets26_3.SYSTEM_CHAT, user);
        systemChat.write(Types.TAG, message); // message
        systemChat.write(Types.BOOLEAN, false); // overlay
        systemChat.send(BedrockProtocol.class);
    }

    public static void sendJavaBlockEntityData(
            final UserConnection user,
            final BlockPosition position,
            final BlockEntity blockEntity) {
        final PacketWrapper blockEntityData =
                PacketWrapper.create(ClientboundPackets26_3.BLOCK_ENTITY_DATA, user);
        blockEntityData.write(Types.BLOCK_POSITION1_14, position); // position
        blockEntityData.write(Types.VAR_INT, blockEntity.typeId()); // type
        blockEntityData.write(Types.COMPOUND_TAG, blockEntity.tag()); // block entity tag
        blockEntityData.send(BedrockProtocol.class);
    }

    public static void sendJavaCustomChatCompletions(
            final UserConnection user,
            final CustomChatCompletionsAction action,
            final String[] entries) {
        final PacketWrapper customChatCompletions =
                PacketWrapper.create(ClientboundPackets26_3.CUSTOM_CHAT_COMPLETIONS, user);
        customChatCompletions.write(Types.VAR_INT, action.ordinal()); // action
        customChatCompletions.write(Types.STRING_ARRAY, entries); // entries
        customChatCompletions.send(BedrockProtocol.class);
    }

    public static void sendJavaContainerProperties(
            final UserConnection user,
            final Container container,
            final short property,
            final short value) {
        final PacketWrapper packet =
                PacketWrapper.create(ClientboundPackets26_3.CONTAINER_SET_DATA, user);
        packet.write(Types.VAR_INT, Byte.toUnsignedInt(container.javaContainerId()));
        packet.write(Types.SHORT, property);
        packet.write(Types.SHORT, value);
        packet.send(BedrockProtocol.class);
    }

    public static void sendJavaContainerSetContent(
            final UserConnection user, final Container container) {
        final PacketWrapper containerSetContent =
                PacketWrapper.create(ClientboundPackets26_3.CONTAINER_SET_CONTENT, user);
        writeJavaContainerSetContent(containerSetContent, container);
        if (!containerSetContent.isCancelled()) {
            containerSetContent.send(BedrockProtocol.class);
            sendJavaCursorForHudUpdate(user, container);
            NativeCookingUiState.sendUpdate(user);
        }
    }

    public static void sendJavaCursorForHudUpdate(final UserConnection user, final Container container) {
        final InventoryTracker tracker = user.get(InventoryTracker.class);
        if (container != tracker.getHudContainer() || tracker.getCurrentContainer() == null
                || tracker.getCurrentContainer().javaContainerId() == 0) {
            return;
        }
        // Menu zero's carried item does not update the cursor of an open external Java menu.
        final PacketWrapper cursor = PacketWrapper.create(ClientboundPackets26_3.SET_CURSOR_ITEM, user);
        cursor.write(VersionedTypes.V26_3.item, tracker.getHudContainer().getJavaItem(0));
        cursor.send(BedrockProtocol.class);
    }

    /**
     * Sends the changed slots of a presented logical container. Its Java menu holds only the first slots, so every
     * path that refreshes that menu also refreshes the logical item state.
     */
    public static void sendNativeContainerItems(final UserConnection user, final Container container) {
        if (!(container instanceof ChestContainer chest) || !chest.logical()
                || user.get(InventoryTracker.class).getCurrentContainer() != chest) {
            return;
        }
        final List<NativeContainerItems> messages;
        try {
            messages = user.get(NativeContainerUiState.class).publishItems(
                    Byte.toUnsignedInt(chest.javaContainerId()), chest.getItems(), chest::getJavaItem);
        } catch (final IllegalArgumentException unsupported) {
            // The presentation cannot follow this state; the Java menu keeps its ordinary first slots.
            user.get(NativeContainerUiState.class).clearActions();
            return;
        }
        for (final NativeContainerItems message : messages) {
            final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
            payload.write(Types.STRING, NativeContainerItems.CHANNEL);
            payload.write(NativeContainerItems.TYPE, message);
            payload.send(BedrockProtocol.class);
        }
    }

    public static void sendBedrockInventoryRequest(
            final UserConnection user, final ItemStackRequestInfo[] requests) {
        // Callers register requests before or during prediction; capture the final state before sending.
        final InventoryRequestTracker tracker = user.get(InventoryRequestTracker.class);
        for (final ItemStackRequestInfo request : requests) {
            final var storage = tracker.getRequest(request.requestId());
            if (!storage.hasPrediction()) {
                storage.capturePrediction(user.get(InventoryTracker.class));
            }
        }
        final PacketWrapper packet = PacketWrapper.create(ServerboundBedrockPackets.ITEM_STACK_REQUEST, user);
        packet.write(new ArrayType<>(new ItemStackRequestType(user.get(ItemRewriter.class).stackRequestResultType()), BedrockTypes.UNSIGNED_VAR_INT), requests);
        packet.sendToServer(BedrockProtocol.class);
    }

    public static void sendJavaGameEvent(
            final UserConnection user, final GameEventType event, final float value) {
        final PacketWrapper gameEvent =
                PacketWrapper.create(ClientboundPackets26_3.GAME_EVENT, user);
        gameEvent.write(Types.UNSIGNED_BYTE, (short) event.ordinal()); // event id
        gameEvent.write(Types.FLOAT, value); // value
        gameEvent.send(BedrockProtocol.class);
    }

    public static void sendJavaEntityEvent(
            final UserConnection user, final Entity entity, final EntityEvent event) {
        final PacketWrapper entityEvent =
                PacketWrapper.create(ClientboundPackets26_3.ENTITY_EVENT, user);
        entityEvent.write(Types.INT, entity.javaId()); // entity id
        entityEvent.write(Types.BYTE, event.getValue()); // event
        entityEvent.send(BedrockProtocol.class);
    }

    public static void sendJavaContainerClose(final UserConnection user, final int containerId) {
        final PacketWrapper containerClose =
                PacketWrapper.create(ClientboundPackets26_3.CONTAINER_CLOSE, user);
        containerClose.write(Types.VAR_INT, containerId); // container id
        containerClose.send(BedrockProtocol.class);
    }

    public static void sendJavaRotateHead(final UserConnection user, final Entity entity) {
        final PacketWrapper rotateHead =
                PacketWrapper.create(ClientboundPackets26_3.ROTATE_HEAD, user);
        rotateHead.write(Types.VAR_INT, entity.javaId()); // entity id
        rotateHead.write(Types.BYTE, MathUtil.float2Byte(entity.javaRotation().z())); // head yaw
        rotateHead.send(BedrockProtocol.class);
    }

    public static void sendJavaEntityMotion(final UserConnection user, final Entity entity, final Position3f motion) {
        final PacketWrapper entityMotion = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_MOTION, user);
        entityMotion.write(Types.VAR_INT, entity.javaId()); // entity id
        entityMotion.write(Types.LOW_PRECISION_VECTOR, new Vector3d(motion.x(), motion.y(), motion.z())); // velocity
        entityMotion.send(BedrockProtocol.class);
    }

    public static void sendJavaBlockChangedAck(final UserConnection user, final int sequence) {
        final PacketWrapper blockChangedAck =
                PacketWrapper.create(ClientboundPackets26_3.BLOCK_CHANGED_ACK, user);
        blockChangedAck.write(Types.VAR_INT, sequence); // sequence number
        blockChangedAck.send(BedrockProtocol.class);
    }

    public static void sendJavaBlockUpdate(
            final UserConnection user, final BlockPosition position, final int blockState) {
        final PacketWrapper blockUpdate =
                PacketWrapper.create(ClientboundPackets26_3.BLOCK_UPDATE, user);
        blockUpdate.write(Types.BLOCK_POSITION1_14, position); // position
        blockUpdate.write(Types.VAR_INT, blockState); // block state
        blockUpdate.send(BedrockProtocol.class);
    }

    public static void sendJavaLevelParticles(
            final UserConnection user,
            final Position3f position,
            final BedrockMappingData.JavaParticle particle) {
        final PacketWrapper levelParticles =
                PacketWrapper.create(ClientboundPackets26_3.LEVEL_PARTICLES, user);
        writeJavaLevelParticles(levelParticles, position, particle);
        levelParticles.send(BedrockProtocol.class);
    }

    public static void sendBedrockCursorItemDrag(final UserConnection user, final boolean dragging) {
        final PacketWrapper packet = PacketWrapper.create(ServerboundBedrockPackets.CURSOR_ITEM_DRAG, user);
        packet.write(Types.UNSIGNED_BYTE, (short) (dragging ? 0 : 1)); // Start / Stop
        packet.sendToServer(BedrockProtocol.class);
    }

    public static void sendBedrockStonecutterSelection(final UserConnection user, final byte containerId, final int recipeIndex) {
        final PacketWrapper packet = PacketWrapper.create(ServerboundBedrockPackets.STONECUTTER_SET_RECIPE, user);
        packet.write(Types.UNSIGNED_BYTE, (short) Byte.toUnsignedInt(containerId));
        packet.write(BedrockTypes.VAR_INT, recipeIndex);
        packet.sendToServer(BedrockProtocol.class);
    }

    public static void sendBedrockContainerClose(
            final UserConnection user, final byte containerId, final ContainerType containerType) {
        final PacketWrapper containerClose =
                PacketWrapper.create(ServerboundBedrockPackets.CONTAINER_CLOSE, user);
        containerClose.write(Types.BYTE, containerId); // container id
        containerClose.write(Types.BYTE, (byte) containerType.getValue()); // type
        containerClose.write(Types.BOOLEAN, false); // server initiated
        containerClose.sendToServer(BedrockProtocol.class);
    }

    public static void sendBedrockLoadingScreen(
            final UserConnection user,
            final ServerboundLoadingScreenPacketType type,
            final Long loadingScreenId) {
        final PacketWrapper loadingScreen =
                PacketWrapper.create(ServerboundBedrockPackets.LOADING_SCREEN, user);
        loadingScreen.write(BedrockTypes.VAR_INT, type.getValue()); // type
        loadingScreen.write(Types.BOOLEAN, loadingScreenId != null); // has loading screen id
        if (loadingScreenId != null) {
            loadingScreen.write(BedrockTypes.UNSIGNED_INT_LE, loadingScreenId); // loading screen id
        }
        loadingScreen.sendToServer(BedrockProtocol.class);
    }

    public static void writeJavaDisconnect(final PacketWrapper wrapper, final String reason) {
        switch (wrapper.getPacketType().state()) {
            case LOGIN ->
                wrapper.write(
                            Types.COMPONENT,
                            reason != null ? TextUtil.stringToGson(reason) : JsonNull.INSTANCE);
            case CONFIGURATION, PLAY ->
                wrapper.write(Types.TAG, reason != null ? TextUtil.stringToNbt(reason) : null);
            default ->
                    throw new IllegalStateException(
                            "Unexpected state: " + wrapper.getPacketType().state());
        }
    }

    public static void writeJavaContainerSetContent(
            final PacketWrapper wrapper, final Container container) {
        final Container javaContainer = container instanceof BundleContainer bundle
                ? bundle.javaHoldingContainer() : container;
        if (javaContainer == null) {
            wrapper.cancel();
            return;
        }
        final InventoryTracker tracker = wrapper.user().get(InventoryTracker.class);
        if (container instanceof BundleContainer bundle
                && javaContainer == tracker.getHudContainer() && bundle.javaSlot(0) == 0) {
            wrapper.setPacketType(ClientboundPackets26_3.SET_CURSOR_ITEM);
            wrapper.write(VersionedTypes.V26_3.item, tracker.getHudContainer().getJavaItem(0));
            return;
        }
        sendNativeContainerItems(wrapper.user(), javaContainer);
        wrapper.write(Types.VAR_INT, (int) javaContainer.javaContainerId()); // container id
        wrapper.write(Types.VAR_INT, 0); // revision
        Item[] items = javaContainer.getJavaItems();
        if (tracker.getCurrentContainer() == javaContainer
                && javaContainer.type() != ContainerType.INVENTORY
                && javaContainer.type() != ContainerType.LECTERN) {
            final Item[] playerItems = tracker.getInventoryContainer().getJavaItems();
            final int containerSlots = items.length;
            items = Arrays.copyOf(items, containerSlots + 36);
            System.arraycopy(playerItems, 9, items, containerSlots, 36);
        }
        wrapper.write(VersionedTypes.V26_3.itemArray, items); // items
        wrapper.write(
                VersionedTypes.V26_3.item, tracker.getHudContainer().getJavaItem(0)); // cursor item
    }

    public static void writeJavaLevelParticles(
            final PacketWrapper wrapper,
            final Position3f position,
            final BedrockMappingData.JavaParticle particle) {
        wrapper.write(VersionedTypes.V26_3.particle, particle.particle().copy()); // particle data
        wrapper.write(Types.BOOLEAN, false); // override limiter
        wrapper.write(Types.BOOLEAN, false); // always show
        wrapper.write(Types.DOUBLE, (double) position.x()); // x
        wrapper.write(Types.DOUBLE, (double) position.y()); // y
        wrapper.write(Types.DOUBLE, (double) position.z()); // z
        wrapper.write(Types.FLOAT, particle.offsetX()); // offset x
        wrapper.write(Types.FLOAT, particle.offsetY()); // offset y
        wrapper.write(Types.FLOAT, particle.offsetZ()); // offset z
        wrapper.write(Types.FLOAT, particle.speed()); // x speed
        wrapper.write(Types.FLOAT, particle.speed()); // y speed
        wrapper.write(Types.FLOAT, particle.speed()); // z speed
        wrapper.write(Types.VAR_INT, particle.count()); // count
        wrapper.write(Types.VAR_INT, 0); // Default randomization type
    }

    /** Replays an already received Bedrock packet without applying base protocols a second time. */
    public static void replayClientbound(final PacketWrapper wrapper) {
        final var protocols = wrapper.user().getProtocolInfo().getPipeline()
                .pipes(BedrockProtocol.class, false, Direction.CLIENTBOUND).stream()
                .filter(protocol -> !protocol.isBaseProtocol()).toList();
        try {
            wrapper.apply(Direction.CLIENTBOUND, wrapper.getPacketType().state(), protocols);
            if (!wrapper.isCancelled()) {
                wrapper.sendRaw();
            }
        } catch (final CancelException ignored) {
            // The Bedrock handler consumed the packet and can send translated packets itself.
        }
    }

    private PacketFactory() {
    }

}
