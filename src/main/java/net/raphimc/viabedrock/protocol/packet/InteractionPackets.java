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

import com.viaversion.viaversion.api.minecraft.BlockFace;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.BlockUsePrediction;
import net.raphimc.viabedrock.api.model.ItemUsePrediction;
import net.raphimc.viabedrock.protocol.storage.PlayerInputStorage;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryActionData;
import net.raphimc.viabedrock.protocol.model.inventory.InventorySource;
import net.raphimc.viabedrock.protocol.model.inventory.LegacySetItemSlotData;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryTransactionData;
import net.raphimc.viabedrock.protocol.rewriter.InventoryTransactionRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ActorSwingPacketFactory;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.PlayerActionPacketFactory;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ComplexInventoryTransaction_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.*;
import net.raphimc.viabedrock.protocol.data.enums.java.EntityEvent;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.InteractionHand;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.PlayerActionAction;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemFoodProperties;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.Difficulty;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.BlockUseStorage;
import net.raphimc.viabedrock.protocol.storage.BlockInteractionSoundTracker;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.List;
import java.util.Set;
import java.util.logging.Level;

public final class InteractionPackets {

    private static final String ITEM_USE_STOP_CHANNEL = "viabedrock:item_use_stop";

    private static final Set<String> CONSUMING_AIR_USE_ITEMS = Set.of(
            "minecraft:ender_pearl", "minecraft:wind_charge");

    private static final Set<String> CONTINUOUS_USE_ITEMS = Set.of(
            "minecraft:bow", "minecraft:crossbow", "minecraft:trident",
            "minecraft:potion", "minecraft:milk_bucket", "minecraft:ominous_bottle",
            "minecraft:spyglass", "minecraft:goat_horn", "minecraft:brush"
    );

    private InteractionPackets() {
    }

    public static boolean handlePlayerAction(final PacketWrapper wrapper, final PlayerActionAction action) {
        final InventoryTransactionRewriter transactionRewriter = wrapper.user().get(InventoryTransactionRewriter.class);
        final InventoryContainer inventory = wrapper.user().get(InventoryTracker.class).getInventoryContainer();

        if (action == PlayerActionAction.RELEASE_USE_ITEM) {
            final ClientPlayerEntity clientPlayer = wrapper.user().get(EntityTracker.class).getClientPlayer();
            clientPlayer.foodUseFeed().stop();
            if (clientPlayer.isShieldBlocking()) {
                clientPlayer.setShieldBlockingHand(null);
                return true;
            }
            final BedrockInventoryTransaction transaction = new BedrockInventoryTransaction(
                    0,
                    null,
                    null,
                    ComplexInventoryTransaction_Type.ItemReleaseTransaction,
                    new InventoryTransactionData.ReleaseItemTransactionData(
                            ItemReleaseActionType.Release,
                            inventory.getSelectedHotbarSlot(),
                            inventory.getSelectedHotbarItem(),
                            clientPlayer.position(),
                            HandSlot.Mainhand
                    )
            );
            final PacketWrapper transactionPacket = PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, wrapper.user());
            transactionPacket.write(transactionRewriter.getInventoryTransactionType(), transaction);
            transactionPacket.sendToServer(BedrockProtocol.class);
            return true;
        }

        if (action != PlayerActionAction.DROP_ITEM && action != PlayerActionAction.DROP_ALL_ITEMS) {
            return false;
        }

        final BedrockItem currentItem = inventory.getSelectedHotbarItem();
        if (currentItem.isEmpty()) {
            return true;
        }

        final BedrockInventoryTransaction transaction = dropTransaction(currentItem,
                inventory.getSelectedHotbarSlot(), action == PlayerActionAction.DROP_ALL_ITEMS);
        final PacketWrapper transactionPacket = PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, wrapper.user());
        transactionPacket.write(transactionRewriter.getInventoryTransactionType(), transaction);
        transactionPacket.sendToServer(BedrockProtocol.class);
        return true;
    }

    static BedrockInventoryTransaction dropTransaction(
            final BedrockItem currentItem, final int hotbarSlot, final boolean dropAll) {
        final BedrockItem droppedItem = currentItem.copy();
        if (!dropAll) {
            droppedItem.setAmount(1);
        }
        final BedrockItem remainingItem;
        if (!dropAll && currentItem.amount() > 1) {
            remainingItem = currentItem.copy();
            remainingItem.setAmount(currentItem.amount() - 1);
        } else {
            remainingItem = BedrockItem.empty();
        }
        return new BedrockInventoryTransaction(
                0, null, List.of(
                        new InventoryActionData(
                                new InventorySource(InventorySourceType.Container_Inventory,
                                        ContainerID.CONTAINER_ID_INVENTORY.getValue(), InventorySourceFlags.No_Flag),
                                hotbarSlot, currentItem, remainingItem),
                        new InventoryActionData(
                                new InventorySource(InventorySourceType.World_Interaction,
                                        ContainerID.CONTAINER_ID_NONE.getValue(), InventorySourceFlags.No_Flag),
                                0, BedrockItem.empty(), droppedItem)),
                ComplexInventoryTransaction_Type.NormalTransaction,
                new InventoryTransactionData.NormalTransactionData());
    }

    public static void sendUseItemOnBlock(final UserConnection user, final BlockPosition position, final int faceInt,
                                          final Position3f clickPosition, final boolean insideBlock, final int sequence) {
        final Direction direction = Direction.getFromVerticalId(faceInt);
        if (direction == null) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown block face id: " + faceInt);
            return;
        }
        final BlockFace face = direction.blockFace();
        final ClientPlayerEntity clientPlayer = user.get(EntityTracker.class).getClientPlayer();
        final InventoryTracker inventoryTracker = user.get(InventoryTracker.class);
        final ChunkTracker chunkTracker = user.get(ChunkTracker.class);
        final InventoryTransactionRewriter inventoryTransactionRewriter = user.get(InventoryTransactionRewriter.class);
        final int slot = inventoryTracker.getInventoryContainer().getSelectedHotbarSlot();
        final BedrockItem usedItem = inventoryTracker.getInventoryContainer().getSelectedHotbarItem();

        final BlockUseStorage blockUse = user.get(BlockUseStorage.class);
        final BlockUseStorage.Use use = blockUse.begin(sequence, insideBlock ? position : position.getRelative(face), clickPosition);
        if (use.start()) {
            PlayerActionPacketFactory.sendBedrockPlayerAction(
                    user, clientPlayer.runtimeId(), PlayerActionType.StartItemUseOn,
                    position, insideBlock ? position : position.getRelative(face), faceInt);
        }

        if (blockUse.held() && use.successful()) {
            ActorSwingPacketFactory.sendSwing(user, clientPlayer.runtimeId(), use.swingSource(), HandSlot.Mainhand);
        }
        final BlockPlacementPrediction prediction = blockPlacementPrediction(inventoryTracker,
                clientPlayer.javaGameMode(), use.result(), slot, usedItem);
        final PacketWrapper transactionPacket = PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, user);

        final BedrockInventoryTransaction inventoryTransaction = new BedrockInventoryTransaction(
                prediction.requestId(),
                prediction.slots(),
                prediction.actions(),
                ComplexInventoryTransaction_Type.ItemUseTransaction,
                new InventoryTransactionData.UseItemTransactionData(
                        ItemUseActionType.Place,
                        use.trigger(),
                        position,
                        faceInt,
                        slot,
                        HandSlot.Mainhand,
                        usedItem,
                        clientPlayer.position(),
                        use.cursor(),
                        chunkTracker.getBlockState(position),
                        use.successful() ? ItemUsePredictedResult.Success : ItemUsePredictedResult.Failure,
                        ItemUseClientCooldownState.Off
                )
        );
        transactionPacket.write(inventoryTransactionRewriter.getInventoryTransactionType(), inventoryTransaction);

        transactionPacket.sendToServer(BedrockProtocol.class);

        if (blockUse.held() && use.airAllowed() && use.trigger() == ItemUseTriggerType.Player_Input && use.result() == BlockUsePrediction.Result.PLACED
                && usedItem.hasBlockState() && !prediction.remainder().isEmpty()) {
            // Native input invokes the block item's ordinary use after its first successful use-on.
            final PacketWrapper itemUse = PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, user);
            itemUse.write(inventoryTransactionRewriter.getInventoryTransactionType(),
                    blockItemUseTransaction(slot, prediction.remainder(), clientPlayer.position()));
            itemUse.sendToServer(BedrockProtocol.class);
        }
        if (!prediction.actions().isEmpty()) {
            inventoryTracker.getInventoryContainer().setItem(slot, prediction.remainder().copy());
        }
        sendBlockUseStop(user, blockUse.complete());
    }

    static BlockPlacementPrediction blockPlacementPrediction(final InventoryTracker inventory, final GameMode mode,
            final BlockUsePrediction.Result result, final int slot, final BedrockItem item) {
        if (result != BlockUsePrediction.Result.PLACED || mode == GameMode.CREATIVE || !item.hasBlockState() || item.isEmpty()) {
            return new BlockPlacementPrediction(0, List.of(), List.of(), item.copy());
        }
        final BedrockItem remainder = item.copy();
        remainder.setAmount(remainder.amount() - 1);
        final BedrockItem remaining = remainder.amount() > 0 ? remainder : BedrockItem.empty();
        final int requestId = remaining.isEmpty() ? 0 : inventory.nextLegacyRequestId();
        return new BlockPlacementPrediction(requestId,
                requestId == 0 ? List.of() : List.of(new LegacySetItemSlotData(ContainerEnumName.InventoryContainer, new byte[]{(byte) slot})),
                List.of(new InventoryActionData(new InventorySource(InventorySourceType.Container_Inventory,
                        ContainerID.CONTAINER_ID_INVENTORY.getValue(), InventorySourceFlags.No_Flag), slot, item, remaining)), remaining);
    }

    static BedrockInventoryTransaction blockItemUseTransaction(final int slot, final BedrockItem item, final Position3f position) {
        return new BedrockInventoryTransaction(0, null, List.of(), ComplexInventoryTransaction_Type.ItemUseTransaction,
                new InventoryTransactionData.UseItemTransactionData(
                        ItemUseActionType.Use, ItemUseTriggerType.Unknown, new BlockPosition(0, 0, 0), -1,
                        slot, HandSlot.Mainhand, item, position, new Position3f(0, 0, 0), 0,
                        ItemUsePredictedResult.Failure, ItemUseClientCooldownState.Off));
    }

    public static void stopBlockUse(final UserConnection user) {
        final BlockUseStorage blockUse = user.get(BlockUseStorage.class);
        if (blockUse != null) {
            sendBlockUseStop(user, blockUse.release());
        }
    }

    private static void sendBlockUseStop(final UserConnection user, final BlockPosition result) {
        if (result != null) {
            PlayerActionPacketFactory.sendBedrockPlayerAction(
                    user, user.get(EntityTracker.class).getClientPlayer().runtimeId(), PlayerActionType.StopItemUseOn,
                    result, new BlockPosition(0, 0, 0), 0);
        }
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerServerbound(ServerboundPackets26_3.USE_ITEM, ServerboundBedrockPackets.INVENTORY_TRANSACTION, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            final InventoryContainer inventoryContainer = inventoryTracker.getInventoryContainer();
            final InventoryTransactionRewriter inventoryTransactionRewriter = wrapper.user().get(InventoryTransactionRewriter.class);

            final int javaHand = wrapper.read(Types.VAR_INT); // hand
            final int sequence = wrapper.read(Types.VAR_INT); // sequence
            final ItemUsePrediction prediction = wrapper.user().get(PlayerInputStorage.class).takeItemUsePrediction(sequence);
            wrapper.read(Types.FLOAT); // yaw
            wrapper.read(Types.FLOAT); // pitch

            if (javaHand < 0 || javaHand >= InteractionHand.values().length) {
                wrapper.cancel();
                return;
            }
            final InteractionHand hand = InteractionHand.values()[javaHand];
            final BedrockItem usedItem = hand == InteractionHand.OFF_HAND
                    ? inventoryTracker.getOffhandContainer().getItem(0)
                    : inventoryContainer.getSelectedHotbarItem();
            final ClientPlayerEntity clientPlayer = entityTracker.getClientPlayer();
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final String itemIdentifier = itemRewriter.itemIdentifier(usedItem);
            if (hand == InteractionHand.MAIN_HAND && !usedItem.isEmpty()
                    && "minecraft:written_book".equals(itemIdentifier)) {
                wrapper.cancel();
                // Bedrock opens signed books locally; Java waits for its server to open the reading screen.
                final PacketWrapper openBook = PacketWrapper.create(ClientboundPackets26_3.OPEN_BOOK, wrapper.user());
                openBook.write(Types.VAR_INT, javaHand);
                openBook.send(BedrockProtocol.class);
                return;
            }
            final ItemFoodProperties food = itemRewriter.foodProperties(usedItem);
            // Native still sends refused food use; only admission controls StartUsingItem.
            final boolean startUsingItem = food.food()
                    ? canStartFoodUse(clientPlayer, food, wrapper.user().get(GameSessionStorage.class))
                    : isContinuousUseItem(itemIdentifier, itemIdentifier == null ? Set.of()
                            : BedrockProtocol.MAPPINGS.getBedrockItemTags().getOrDefault(itemIdentifier, Set.of()));
            final BedrockInventoryTransaction transaction = beginItemUse(clientPlayer,
                    wrapper.user().get(InventoryTracker.class), hand,
                    inventoryContainer.getSelectedHotbarSlot(), usedItem, itemIdentifier,
                    startUsingItem, prediction);
            if (transaction == null) {
                wrapper.cancel();
                if (hand == InteractionHand.OFF_HAND && !"minecraft:shield".equals(itemIdentifier)) {
                    PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryContainer);
                }
                return;
            }
            if (food.food() && startUsingItem) {
                clientPlayer.foodUseFeed().start(usedItem.identifier() << 16 | usedItem.data() & 0xFFFF);
            }
            writeItemUse(wrapper, inventoryTransactionRewriter.getInventoryTransactionType(), transaction, inventoryContainer);
        });

        protocol.registerServerbound(ServerboundPackets26_3.USE_ITEM_ON, null, wrapper -> {
            wrapper.cancel();

            final InteractionHand hand = InteractionHand.values()[wrapper.read(Types.VAR_INT)]; // hand

            final BlockPosition position = wrapper.read(Types.BLOCK_POSITION1_14); // block position
            final int faceInt = wrapper.read(Types.UNSIGNED_BYTE); // face
            final Position3f clickPosition = new Position3f(
                    wrapper.read(Types.FLOAT), // x
                    wrapper.read(Types.FLOAT), // y
                    wrapper.read(Types.FLOAT)  // z
            );
            final boolean insideBlock = wrapper.read(Types.BOOLEAN); // inside block
            wrapper.read(Types.BOOLEAN); // world border, this doesn't exist on Bedrock.

            final int sequence = wrapper.read(Types.VAR_INT);
            final Direction direction = Direction.getFromVerticalId(faceInt);
            if (direction == null) {
                PacketFactory.sendJavaBlockChangedAck(wrapper.user(), sequence);
                return;
            }
            final ChunkTracker chunkTracker = wrapper.user().get(ChunkTracker.class);
            final BlockPosition placedPosition = insideBlock ? position : position.getRelative(direction.blockFace());
            if (hand == InteractionHand.OFF_HAND) {
                PacketFactory.sendJavaBlockUpdate(wrapper.user(), position, chunkTracker.getJavaBlockState(position));
                if (!placedPosition.equals(position)) {
                    PacketFactory.sendJavaBlockUpdate(wrapper.user(), placedPosition, chunkTracker.getJavaBlockState(placedPosition));
                }
                PacketFactory.sendJavaBlockChangedAck(wrapper.user(), sequence);
                PacketFactory.sendJavaContainerSetContent(wrapper.user(),
                        wrapper.user().get(InventoryTracker.class).getInventoryContainer());
                return;
            }
            wrapper.user().get(BlockInteractionSoundTracker.class).recordInteraction(position,
                    BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(chunkTracker.getJavaBlockState(position)));
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            final BedrockItem usedItem = inventoryTracker.getInventoryContainer().getSelectedHotbarItem();
            if (usedItem.hasBlockState()) {
                wrapper.user().get(BlockInteractionSoundTracker.class).recordPlacement(position, placedPosition);
            }
            chunkTracker.trackBlockPrediction(sequence, position, placedPosition);
            sendUseItemOnBlock(wrapper.user(), position, faceInt, clickPosition, insideBlock, sequence);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.INVENTORY_TRANSACTION, null, wrapper -> {
            final InventoryTransactionRewriter inventoryTransactionRewriter = wrapper.user().get(InventoryTransactionRewriter.class);
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);

            wrapper.cancel();
            final BedrockInventoryTransaction inventoryTransaction = wrapper.read(inventoryTransactionRewriter.getInventoryTransactionType());

            if (inventoryTransaction.legacyRequestId() != 0) {
                // Ignore legacy inventory transactions for now
                return;
            }

            if (inventoryTransaction.actions() != null && !inventoryTransaction.actions().isEmpty()) {
                for (InventoryActionData action : inventoryTransaction.actions()) {
                    if (action.source().type() == InventorySourceType.Container_Inventory) {
                        final Container container = inventoryTracker.getContainerClientbound((byte) action.source().containerId(), null, null);

                        if (container != null) {
                            container.setItem(action.slot(), action.toItem());
                            PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                        } else {
                            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received inventory action for unknown container ID: " + action.source().containerId());
                        }
                    }
                }
            }

            switch (inventoryTransaction.transactionType()) {
                case NormalTransaction -> {
                    break; // Nothing to do here for now
                }
                case ItemReleaseTransaction -> {
                    final var release = (InventoryTransactionData.ReleaseItemTransactionData) inventoryTransaction.transactionData();
                    if (release.actionType() == ItemReleaseActionType.Use
                            && wrapper.user().get(ChannelStorage.class).hasChannel(ITEM_USE_STOP_CHANNEL)) {
                        // Native applies the server callback to the current local use, without local food feedback.
                        final PacketWrapper stop = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                        stop.write(Types.STRING, ITEM_USE_STOP_CHANNEL);
                        stop.send(BedrockProtocol.class);
                    }
                }
                default -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received unsupported inventory transaction type: " + inventoryTransaction.transactionType());
                }
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.COMPLETED_USING_ITEM, ClientboundPackets26_3.ENTITY_EVENT, wrapper -> {
            final short usedItemId = wrapper.read(BedrockTypes.SHORT_LE);
            final int useMethod = wrapper.read(BedrockTypes.INT_LE);
            // The matching native handler accepts only use methods 0 through 16.
            if (useMethod < 0 || useMethod > 16) {
                wrapper.cancel();
                return;
            }
            wrapper.user().get(EntityTracker.class).getClientPlayer().foodUseFeed().stop();
            final InventoryTracker inventory = wrapper.user().get(InventoryTracker.class);
            final BedrockItem heldItem = inventory.getInventoryContainer().getSelectedHotbarItem();
            if (heldItem.isEmpty() || heldItem.identifier() != usedItemId) {
                // A completion for a previous selected item must not consume its replacement.
                wrapper.cancel();
                return;
            }
            wrapper.write(Types.INT, wrapper.user().get(EntityTracker.class).getClientPlayer().javaId());
            wrapper.write(Types.BYTE, EntityEvent.USE_ITEM_COMPLETE.getValue());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_ENTITY_LINK, null, wrapper -> {
            wrapper.cancel();
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            entityTracker.applyEntityLink(wrapper.read(BedrockTypes.ENTITY_LINK));
            sendPassengerUpdates(wrapper, entityTracker);
        });

    }

    static boolean canStartFoodUse(final ClientPlayerEntity player, final ItemFoodProperties food, final GameSessionStorage session) {
        final var hunger = player.attributes().get("minecraft:player.hunger");
        final boolean ignoresHunger = player.javaGameMode() == GameMode.CREATIVE
                || session != null && session.getDifficulty() == Difficulty.Peaceful;
        return hunger == null || food.allowsUse(hunger.computeClampedValue(), hunger.computeMaxValue(), ignoresHunger);
    }

    static void writeItemUse(final PacketWrapper wrapper, final Type<BedrockInventoryTransaction> transactionType,
                             final BedrockInventoryTransaction transaction, final InventoryContainer inventory) {
        wrapper.write(transactionType, transaction);
        if (transaction.actions() == null || transaction.actions().isEmpty()) {
            return;
        }
        // Native commits its hotbar debit after the request; the resulting equipment update follows it.
        wrapper.sendToServer(BedrockProtocol.class);
        wrapper.cancel();
        final var debit = transaction.actions().getFirst();
        final BedrockItem remainder = inventory.getItem(debit.slot()).copy();
        remainder.setAmount(debit.toItem().amount());
        inventory.setItem(debit.slot(), remainder.isEmpty() ? BedrockItem.empty() : remainder);
        // Java can send use while cooldown suppresses its local debit. Publish the core-owned prediction.
        final PacketWrapper quantity = PacketWrapper.create(ClientboundPackets26_3.CONTAINER_SET_SLOT, wrapper.user());
        quantity.write(Types.VAR_INT, (int) inventory.javaContainerId());
        quantity.write(Types.VAR_INT, 0);
        quantity.write(Types.SHORT, (short) inventory.javaSlot(debit.slot()));
        quantity.write(VersionedTypes.V26_3.item, inventory.getJavaItem(debit.slot()));
        quantity.send(BedrockProtocol.class);
    }

    static BedrockInventoryTransaction beginItemUse(final ClientPlayerEntity player,
            final InventoryTracker inventory, final InteractionHand hand, final int hotbarSlot, final BedrockItem item,
            final String identifier, final boolean startUsingItem) {
        return beginItemUse(player, inventory, hand, hotbarSlot, item, identifier, startUsingItem, null);
    }

    static BedrockInventoryTransaction beginItemUse(final ClientPlayerEntity player,
            final InventoryTracker inventory, final InteractionHand hand, final int hotbarSlot, final BedrockItem item,
            final String identifier, final boolean startUsingItem, final ItemUsePrediction prediction) {
        if (item.isEmpty()) {
            return null;
        }
        if ("minecraft:shield".equals(identifier)) {
            player.setShieldBlockingHand(hand);
            return null;
        }
        if (hand == InteractionHand.OFF_HAND) {
            return null;
        }
        player.setShieldBlockingHand(null);
        if (startUsingItem) {
            player.addAuthInputData(PlayerAuthInputData.StartUsingItem);
        }
        final boolean flightRocket = isFlightRocket(identifier, player.isGliding());
        final boolean consumingAirUse = flightRocket || (identifier != null && CONSUMING_AIR_USE_ITEMS.contains(identifier));
        final boolean predictsConsumption = consumingAirUse && (prediction == null || prediction.consumed());
        int legacyRequestId = 0;
        List<LegacySetItemSlotData> legacySlots = null;
        List<InventoryActionData> actions = null;
        final BedrockItem heldItem = item.copy();
        if (consumingAirUse) {
            heldItem.setNetId(null);
        }
        if (predictsConsumption && player.javaGameMode() != GameMode.CREATIVE) {
            final BedrockItem remaining = heldItem.copy();
            remaining.setAmount(remaining.amount() - 1);
            legacyRequestId = inventory.nextLegacyRequestId();
            legacySlots = List.of(new LegacySetItemSlotData(
                    ContainerEnumName.InventoryContainer, new byte[]{(byte) hotbarSlot}));
            actions = List.of(new InventoryActionData(
                    new InventorySource(InventorySourceType.Container_Inventory,
                            ContainerID.CONTAINER_ID_INVENTORY.getValue(), InventorySourceFlags.No_Flag),
                    hotbarSlot, heldItem.copy(), remaining.amount() > 0 ? remaining : BedrockItem.empty()));
        }
        final BedrockInventoryTransaction transaction = new BedrockInventoryTransaction(
                legacyRequestId, legacySlots, actions, ComplexInventoryTransaction_Type.ItemUseTransaction,
                new InventoryTransactionData.UseItemTransactionData(
                        ItemUseActionType.Use,
                        ItemUseTriggerType.Unknown,
                        new BlockPosition(0, 0, 0), 255, hotbarSlot, HandSlot.Mainhand, heldItem,
                        player.position(), Position3f.ZERO, 0,
                        ItemUsePredictedResult.Failure,
                        ItemUseClientCooldownState.Off));
        if (flightRocket) {
            player.pendingFlightItemUses().addLast(transaction);
            return null;
        }
        return transaction;
    }

    static boolean isContinuousUseItem(final String identifier, final Set<String> tags) {
        return identifier != null && (tags.contains("minecraft:is_food") || CONTINUOUS_USE_ITEMS.contains(identifier));
    }

    static boolean isFlightRocket(final String identifier, final boolean gliding) {
        return gliding && "minecraft:firework_rocket".equals(identifier);
    }

    static void sendPassengerUpdates(final PacketWrapper source, final EntityTracker entityTracker) {
        for (Entity vehicle : entityTracker.drainPassengerUpdates()) {
            final PacketWrapper passengersPacket = PacketWrapper.create(ClientboundPackets26_3.SET_PASSENGERS,
                    source.user());
            writeJavaPassengers(passengersPacket, entityTracker, vehicle);
            passengersPacket.send(BedrockProtocol.class);
        }
    }

    private static void writeJavaPassengers(final PacketWrapper wrapper,
                                            final EntityTracker entityTracker, final Entity vehicle) {
        final List<Entity> passengers = entityTracker.getTrackedPassengers(vehicle);
        wrapper.write(Types.VAR_INT, vehicle.javaId()); // vehicle
        wrapper.write(Types.VAR_INT, passengers.size()); // number of passengers
        for (Entity passenger : passengers) {
            wrapper.write(Types.VAR_INT, passenger.javaId()); // passenger id
        }
    }

    record BlockPlacementPrediction(int requestId, List<LegacySetItemSlotData> slots,
                                    List<InventoryActionData> actions, BedrockItem remainder) { }

}
