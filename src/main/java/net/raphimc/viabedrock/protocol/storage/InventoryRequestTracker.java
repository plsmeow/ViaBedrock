/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2025 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;

import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.entity.MerchantContainer;
import net.raphimc.viabedrock.api.model.container.InputContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ComplexInventoryTransaction_Type;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryTransactionData;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.rewriter.InventoryTransactionRewriter;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InteractPacketPayload_Action;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import net.raphimc.viabedrock.protocol.packet.TradePackets;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public class InventoryRequestTracker extends StoredObject {

    private static final long RESPONSE_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(5);
    private static final long RECOVERY_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(10);
    private static final int MAX_QUEUED_INTERACTIONS = 32;

    private final Int2ObjectOpenHashMap<InventoryRequestStorage> requests =
            new Int2ObjectOpenHashMap<>();
    private final InventoryRequestRecovery recovery = new InventoryRequestRecovery();
    private final ArrayDeque<QueuedInteraction> queuedInteractions = new ArrayDeque<>();
    private final PendingInventoryOpenClicks pendingInventoryOpenClicks =
            new PendingInventoryOpenClicks();
    private int requestIdCounter = -1;
    private long pendingSinceNanos;
    private boolean closeTemporaryInventory;
    private boolean predictingClick;
    private CraftedItemSynchronization craftedItemSynchronization;
    private TransferBatch transferBatch;
    private Set<Container> batchChanges;
    private DeferredDragClose deferredDragClose;
    private MineBlockRequest mineBlockRequest;
    private PendingLegacyOffhand pendingLegacyOffhand;
    private PendingLegacyCursorPlacement pendingLegacyCursorPlacement;
    private BedrockItem legacyOffhandCursor;
    private boolean recoveringLegacyOffhand;

    public InventoryRequestTracker(final UserConnection user) {
        super(user);
    }

    public int nextRequestId() {
        return this.requestIdCounter -= 2;
    }

    public void addRequest(final InventoryRequestStorage info) {
        if (this.hasPending()) {
            throw new IllegalStateException("An inventory request is already pending");
        }
        this.requests.put(info.requestInfo().requestId(), info);
        this.pendingSinceNanos = System.nanoTime();
        this.recovery.reset();
    }

    /** Send one input's separately scoped transfers, each with its intermediate prediction captured. */
    public void sendTransferBatch(final List<InventoryRequestStorage> batch) {
        this.sendBatch(batch, false);
    }

    /** Send the separately predicted stack-sized requests from one manual craft input. */
    public void sendCraftingBatch(final List<InventoryRequestStorage> batch) {
        this.sendBatch(batch, true);
    }

    private void sendBatch(final List<InventoryRequestStorage> batch, final boolean crafting) {
        this.addBatch(batch, crafting);
        try {
            PacketFactory.sendBedrockInventoryRequest(this.user(), batch.stream()
                    .map(InventoryRequestStorage::requestInfo)
                    .toArray(ItemStackRequestInfo[]::new));
        } catch (final RuntimeException error) {
            final boolean wasPredicting = this.predictingClick;
            this.predictingClick = true;
            try {
                for (final var request : batch.reversed()) {
                    this.restoreRejectedRequest(request);
                }
            } finally {
                this.predictingClick = wasPredicting;
                this.requests.clear();
                this.transferBatch = null;
                this.resetRecovery();
                this.clearQueuedInteractions();
            }
            throw error;
        }
    }

    void addTransferBatch(final List<InventoryRequestStorage> batch) {
        this.addBatch(batch, false);
    }

    void addCraftingBatch(final List<InventoryRequestStorage> batch) {
        this.addBatch(batch, true);
    }

    private void addBatch(final List<InventoryRequestStorage> batch, final boolean crafting) {
        if (this.hasPending() || batch.isEmpty()) {
            throw new IllegalStateException("An inventory request batch cannot start");
        }
        final Set<Integer> ids = new HashSet<>();
        for (final var request : batch) {
            if (!request.hasPrediction() || !request.hasCurrentMenu(this.user().get(InventoryTracker.class))
                    || !ids.add(request.requestInfo().requestId())
                    || request.requestInfo().actions().isEmpty()
                    || !(crafting ? craftingRequest(request.requestInfo())
                    : request.requestInfo().actions().stream().allMatch(InventoryRequestTracker::ordinaryTransfer))) {
                throw new IllegalArgumentException("A request batch requires distinct predictions and a supported action sequence");
            }
        }
        this.transferBatch = new TransferBatch(List.copyOf(batch), new Int2ObjectOpenHashMap<>());
        for (final var request : batch) {
            this.requests.put(request.requestInfo().requestId(), request);
        }
        this.pendingSinceNanos = System.nanoTime();
        this.recovery.reset();
    }

    private static boolean craftingRequest(final ItemStackRequestInfo request) {
        final var actions = request.actions();
        if (actions.size() < 4 || !(actions.getFirst() instanceof ItemStackRequestAction.CraftRecipeAction)
                || !(actions.get(1) instanceof ItemStackRequestAction.CraftResultsDeprecatedAction results)
                || results.resultItems().isEmpty()) {
            return false;
        }
        boolean consumed = false;
        boolean transferred = false;
        for (int index = 2; index < actions.size(); index++) {
            final var action = actions.get(index);
            if (action instanceof ItemStackRequestAction.ConsumeAction consume) {
                if (consume.item().container().name() != ContainerEnumName.CraftingInputContainer) {
                    return false;
                }
                consumed = true;
                continue;
            }
            if (action instanceof ItemStackRequestAction.CreateAction create) {
                if (create.resultSlot() >= results.resultItems().size()) {
                    return false;
                }
                continue;
            }
            final ItemStackRequestSlotInfo source;
            if (action instanceof ItemStackRequestAction.TakeAction take) {
                source = take.source();
                if (take.destination().container().name() == ContainerEnumName.CreatedOutputContainer) {
                    return false;
                }
            } else if (action instanceof ItemStackRequestAction.PlaceAction place) {
                source = place.source();
                if (place.destination().container().name() == ContainerEnumName.CreatedOutputContainer) {
                    return false;
                }
            } else if (action instanceof ItemStackRequestAction.DropAction drop) {
                source = drop.item();
            } else {
                return false;
            }
            if (source.container().name() != ContainerEnumName.CreatedOutputContainer) {
                return false;
            }
            transferred = true;
        }
        return consumed && transferred;
    }

    private static boolean ordinaryTransfer(final ItemStackRequestAction action) {
        if (action instanceof ItemStackRequestAction.TakeAction take) {
            return take.source().container().name() != ContainerEnumName.CreatedOutputContainer
                    && take.destination().container().name() != ContainerEnumName.CreatedOutputContainer;
        }
        if (action instanceof ItemStackRequestAction.PlaceAction place) {
            return place.source().container().name() != ContainerEnumName.CreatedOutputContainer
                    && place.destination().container().name() != ContainerEnumName.CreatedOutputContainer;
        }
        return action instanceof ItemStackRequestAction.SwapAction swap
                && swap.source().container().name() != ContainerEnumName.CreatedOutputContainer
                && swap.destination().container().name() != ContainerEnumName.CreatedOutputContainer;
    }

    public boolean hasPending() {
        return !this.requests.isEmpty() || this.craftedItemSynchronization != null || this.batchChanges != null;
    }

    public boolean canStartRecipePlacement() {
        final var inventory = this.user().get(InventoryTracker.class);
        final var container = inventory == null ? null : inventory.getCurrentContainer();
        return !this.hasPending() && !this.recovery.isActive() && !this.isWaitingForInventoryOpen()
                && !this.isWaitingForLegacyOffhand() && !this.isRecoveringLegacyOffhand()
                && !this.hasLegacyOffhandCursor()
                && (container == null || !container.hasIncrementalDrag());
    }

    public boolean isPredictingClick() {
        return this.predictingClick;
    }

    public boolean isWaitingForLegacyOffhand() {
        return this.pendingLegacyOffhand != null || this.pendingLegacyCursorPlacement != null;
    }

    public boolean hasLegacyOffhandCursor() {
        return this.legacyOffhandCursor != null;
    }

    public boolean isRecoveringLegacyOffhand() {
        return this.recoveringLegacyOffhand;
    }

    public void awaitLegacyOffhand(final BedrockItem item) {
        if (this.pendingLegacyOffhand != null) {
            throw new IllegalStateException("An offhand transfer is already pending");
        }
        this.pendingLegacyOffhand = new PendingLegacyOffhand(item.copy(), false, System.nanoTime());
    }

    public void awaitLegacyOffhandTake(final BedrockItem item) {
        if (this.pendingLegacyOffhand != null) {
            throw new IllegalStateException("An offhand transfer is already pending");
        }
        this.pendingLegacyOffhand = new PendingLegacyOffhand(item.copy(), true, System.nanoTime());
    }

    public boolean handleLegacyOffhandUpdate(final Container container) {
        if (this.pendingLegacyOffhand == null
                || container != this.user().get(InventoryTracker.class).getOffhandContainer()
                || !this.pendingLegacyOffhand.matches(container.getItem(0))) {
            return false;
        }
        final PendingLegacyOffhand pending = this.pendingLegacyOffhand;
        this.pendingLegacyOffhand = null;
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        if (pending.taking()) {
            if (tracker.getHudContainer().getItem(0).isEmpty()) {
                tracker.getHudContainer().setItem(0, pending.item());
                this.legacyOffhandCursor = pending.item();
            }
        } else {
            tracker.getHudContainer().setItem(0, BedrockItem.empty());
            this.legacyOffhandCursor = null;
        }
        this.drainQueuedInteractions();
        return true;
    }

    public void awaitLegacyCursorPlacement(final BedrockItem item, final int inventorySlot) {
        if (this.pendingLegacyCursorPlacement != null || this.pendingLegacyOffhand != null) {
            throw new IllegalStateException("A legacy inventory transfer is already pending");
        }
        this.pendingLegacyCursorPlacement = new PendingLegacyCursorPlacement(
                item.copy(), inventorySlot, System.nanoTime());
    }

    public boolean handleLegacyCursorPlacementUpdate(final Container container) {
        if (this.pendingLegacyCursorPlacement == null
                || container != this.user().get(InventoryTracker.class).getInventoryContainer()
                || !this.pendingLegacyCursorPlacement.matches(
                        container.getItem(this.pendingLegacyCursorPlacement.inventorySlot()))) {
            return false;
        }
        this.pendingLegacyCursorPlacement = null;
        this.legacyOffhandCursor = null;
        this.user().get(InventoryTracker.class).getHudContainer().setItem(0, BedrockItem.empty());
        this.drainQueuedInteractions();
        return true;
    }

    public void setPredictingClick(final boolean predictingClick) {
        this.predictingClick = predictingClick;
    }

    public boolean hasPendingMineBlockRequest() {
        return this.mineBlockRequest != null;
    }

    public void addMineBlockRequest(final int requestId, final int hotbarSlot,
                                    final int stackNetworkId) {
        if (this.mineBlockRequest != null) {
            throw new IllegalStateException("A mining request is already pending");
        }
        this.mineBlockRequest = new MineBlockRequest(
                requestId, hotbarSlot, stackNetworkId, System.nanoTime());
    }

    public boolean queueClick(final Container container, final int revision, final short slot,
                              final byte button, final ContainerInput action) {
        final var click = new QueuedClick(this.user(), container, revision, slot, button, action);
        if (action == ContainerInput.QUICK_CRAFT && (button == 1 || button == 5)
                && !this.recovery.isActive() && !this.isWaitingForDragClose()
                && container.supportsIncrementalDrag() && container.getItemInJavaSlot(slot) != null) {
            final long generation = this.user().get(InventoryTracker.class).currentContainerGeneration();
            if (this.queuedInteractions.peekLast() instanceof QueuedDragVisits visits
                    && visits.container() == container && visits.button() == button && visits.generation() == generation) {
                visits.add(click);
                return true;
            }
            final var visits = new QueuedDragVisits(container, button, generation);
            visits.add(click);
            return this.queueInteraction(visits);
        }
        return this.queueInteraction(click);
    }

    public boolean isWaitingForInventoryOpen() {
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        return this.pendingInventoryOpenClicks.isWaiting() || screens != null && screens.hasPendingOpen();
    }

    public boolean beginInventoryOpen() {
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        return (screens == null || !screens.hasPendingOpen())
                && this.pendingInventoryOpenClicks.begin(System.nanoTime());
    }

    public boolean isRecovering() {
        return this.recovery.isActive();
    }

    public boolean queueInventoryOpenClick(final int revision, final short slot,
                                           final byte button, final ContainerInput action) {
        return this.pendingInventoryOpenClicks.add(
                new InventoryOpenClick(revision, slot, button, action), System.nanoTime());
    }

    public void openPlayerInventoryTemporarily() {
        this.closeTemporaryInventory = true;
    }

    public void keepPlayerInventoryOpen() {
        this.closeTemporaryInventory = false;
    }

    void closeTemporaryInventoryIfIdle() {
        if (!this.closeTemporaryInventory || this.hasPending() || this.isWaitingForDragClose()
                || this.isWaitingForInventoryOpen() || !this.queuedInteractions.isEmpty()) {
            return;
        }
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        if (tracker.getCurrentContainer() instanceof InventoryContainer) {
            this.closeTemporaryInventory = false;
            tracker.closeTemporaryPlayerInventory();
        }
    }

    public void handleInventoryOpen(final Container container) {
        for (final InventoryOpenClick click : this.pendingInventoryOpenClicks.drain()) {
            if (this.hasPending() || this.isWaitingForLegacyOffhand()) {
                if (!this.queueClick(container, click.revision(), click.slot(),
                        click.button(), click.action())) {
                    this.clearQueuedInteractions();
                    PacketFactory.sendJavaContainerSetContent(this.user(), container);
                    return;
                }
            } else if (!InventoryPackets.handleLegacyOffhandClick(
                    this.user(), container, click.slot(), click.button(), click.action())
                    && !container.handleClick(
                            click.revision(), click.slot(), click.button(), click.action())) {
                PacketFactory.sendJavaContainerSetContent(this.user(), container);
            }
        }
        this.drainQueuedInteractions();
        this.closeTemporaryInventoryIfIdle();
    }

    public boolean queueBundleSelection(final Container screen, final short slot, final int selectedItem) {
        return this.queueInteraction(new QueuedInteraction() {
            @Override
            public Container container() {
                return screen;
            }

            @Override
            public boolean apply() {
                screen.selectBundleItem(slot, selectedItem);
                return true;
            }
        });
    }

    /** Preserve only input received before this close, on the same native drag opening. */
    public boolean deferDragClose(final Container container, final Runnable close) {
        final var inventory = this.user().get(InventoryTracker.class);
        if (this.deferredDragClose != null) {
            return this.deferredDragClose.container() == container
                    && this.deferredDragClose.generation() == inventory.currentContainerGeneration();
        }
        final boolean queuedStart = container != null && container.supportsIncrementalDrag()
                && this.queuedInteractions.stream().anyMatch(interaction -> interaction instanceof QueuedClick click
                    && click.container() == container && click.action() == ContainerInput.QUICK_CRAFT
                    && (click.button() == 0 || click.button() == 4));
        if (container == null || !container.hasIncrementalDrag() && !queuedStart
                || inventory.getCurrentContainer() != container
                || !this.hasPending() && this.queuedInteractions.isEmpty()) {
            return false;
        }
        this.deferredDragClose = new DeferredDragClose(container, inventory.currentContainerGeneration(), close);
        return true;
    }

    public boolean isWaitingForDragClose() {
        return this.deferredDragClose != null;
    }

    private void finishDragClose() {
        final var close = this.deferredDragClose;
        if (close == null) {
            return;
        }
        final var inventory = this.user().get(InventoryTracker.class);
        if (inventory.getCurrentContainer() != close.container()
                || inventory.currentContainerGeneration() != close.generation()) {
            this.deferredDragClose = null;
            return;
        }
        if (!this.hasPending() && this.queuedInteractions.isEmpty() && !this.recovery.isActive()) {
            this.deferredDragClose = null;
            close.close().run();
        }
    }

    public boolean queueContainerClose(final InputContainer container) {
        return this.queueInteraction(new QueuedContainerClose(container));
    }

    public boolean queueMerchantResult(final MerchantContainer container, final int networkId, final int revision) {
        return this.queueInteraction(new QueuedMerchantResult(container, networkId, revision));
    }

    public boolean queueButtonClick(final Container container, final int button) {
        return this.queueInteraction(new QueuedButtonClick(container, button));
    }

    public boolean queueCreativeSlot(final InventoryContainer inventory, final int javaSlot, final Item item) {
        return this.queueInteraction(new QueuedCreativeSlot(this.user(), inventory, javaSlot, item.copy()));
    }

    boolean queueInteraction(final QueuedInteraction interaction) {
        if (this.deferredDragClose != null && interaction.isScreenInteraction()) {
            return false;
        }
        if (this.recovery.isActive() || this.queuedInteractions.size() >= MAX_QUEUED_INTERACTIONS) {
            this.queuedInteractions.clear();
            return false;
        }
        this.queuedInteractions.addLast(interaction);
        return true;
    }

    private void cancelQuickCraft() {
        final InventoryTracker inventory = this.user() == null ? null : this.user().get(InventoryTracker.class);
        if (inventory != null) {
            inventory.cancelQuickCraft();
        }
    }

    public void clearQueuedScreenInteractions() {
        this.cancelQuickCraft();
        this.queuedInteractions.removeIf(QueuedInteraction::isScreenInteraction);
        if (this.queuedInteractions.isEmpty()) {
            this.pendingInventoryOpenClicks.clear();
        } else {
            this.pendingInventoryOpenClicks.discardClicks();
        }
    }

    public void clearQueuedInteractions() {
        this.cancelQuickCraft();
        this.queuedInteractions.clear();
        this.pendingInventoryOpenClicks.clear();
    }

    public InventoryRequestStorage getRequest(final int requestId) {
        return this.requests.get(requestId);
    }

    public void removeRequest(final int requestId) {
        if (this.transferBatch != null || this.batchChanges != null) {
            throw new IllegalStateException("A transfer batch must complete as a whole");
        }
        this.requests.remove(requestId);
        if (!this.hasPending()) {
            this.resetRecovery();
        }
    }

    public void tick() {
        this.finishDragClose();
        if ((this.pendingLegacyOffhand != null
                && System.nanoTime() - this.pendingLegacyOffhand.sentAtNanos()
                >= RESPONSE_TIMEOUT_NANOS)
                || (this.pendingLegacyCursorPlacement != null
                && System.nanoTime() - this.pendingLegacyCursorPlacement.sentAtNanos()
                >= RESPONSE_TIMEOUT_NANOS)) {
            this.pendingLegacyOffhand = null;
            this.pendingLegacyCursorPlacement = null;
            this.clearQueuedInteractions();
            final InventoryTracker tracker = this.user().get(InventoryTracker.class);
            this.recoveringLegacyOffhand = true;
            this.recovery.begin(System.nanoTime(), false, true);
            tracker.closeScreenForInventoryRecovery();
            final var screens = this.user().get(PlayerInventoryScreenTracker.class);
            if (screens == null || !screens.hasPendingOpen()) {
                final PacketWrapper interact = PacketWrapper.create(ServerboundBedrockPackets.INTERACT, this.user());
                interact.write(Types.UNSIGNED_BYTE,
                        (short) InteractPacketPayload_Action.OpenInventory.getValue());
                interact.write(BedrockTypes.UNSIGNED_VAR_LONG,
                        this.user().get(EntityTracker.class).getClientPlayer().runtimeId());
                interact.write(BedrockTypes.OPTIONAL_POSITION_3F, null);
                interact.sendToServer(BedrockProtocol.class);
            }
            this.requestInventoryRefresh();
        }
        if (this.pendingInventoryOpenClicks.expire(
                System.nanoTime(), RESPONSE_TIMEOUT_NANOS)) {
            this.clearQueuedInteractions();
            PacketFactory.sendJavaContainerSetContent(this.user(),
                    this.user().get(InventoryTracker.class).getInventoryContainer());
        }
        if (this.mineBlockRequest != null
                && System.nanoTime() - this.mineBlockRequest.sentAtNanos()
                >= RESPONSE_TIMEOUT_NANOS) {
            this.mineBlockRequest = null;
        }
        if (!this.hasPending()) {
            if (this.recoveringLegacyOffhand
                    && this.recovery.hasTimedOut(System.nanoTime(), RECOVERY_TIMEOUT_NANOS)) {
                BedrockProtocol.kickForIllegalState(this.user(),
                        "Offhand state could not be synchronized with the Bedrock server. Reconnect to refresh your items.");
            }
            return;
        }
        final long now = System.nanoTime();
        if (this.recovery.isActive()) {
            if (this.recovery.hasTimedOut(now, RECOVERY_TIMEOUT_NANOS)) {
                BedrockProtocol.kickForIllegalState(this.user(),
                        "Inventory state could not be synchronized with the Bedrock server. Reconnect to refresh your items.");
            }
            return;
        }
        if (now - this.pendingSinceNanos < RESPONSE_TIMEOUT_NANOS) {
            return;
        }

        ViaBedrock.getPlatform().getLogger().log(Level.WARNING,
                "Inventory request timed out; reopening player inventory for authoritative state");
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        final boolean armorTouched = this.requests.isEmpty() || this.requests.values().stream()
                .flatMap(request -> request.prevContainers().stream())
                .anyMatch(container -> container.containerId() == tracker.getArmorContainer().containerId());
        final boolean offhandTouched = this.requests.isEmpty() || this.requests.values().stream()
                .flatMap(request -> request.prevContainers().stream())
                .anyMatch(container -> container.containerId() == tracker.getOffhandContainer().containerId());
        this.recovery.begin(now, armorTouched, offhandTouched);
        this.clearQueuedInteractions();
        tracker.closeScreenForInventoryRecovery();
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        if (screens == null || !screens.hasPendingOpen()) {
            final PacketWrapper interact = PacketWrapper.create(ServerboundBedrockPackets.INTERACT, this.user());
            interact.write(Types.UNSIGNED_BYTE,
                    (short) InteractPacketPayload_Action.OpenInventory.getValue());
            interact.write(BedrockTypes.UNSIGNED_VAR_LONG,
                    this.user().get(EntityTracker.class).getClientPlayer().runtimeId());
            interact.write(BedrockTypes.OPTIONAL_POSITION_3F, null);
            interact.sendToServer(BedrockProtocol.class);
        }
        this.requestInventoryRefresh();
    }

    public void handleAuthoritativeContent(final Container container) {
        this.noteAuthoritativeUpdate(container, true, -1);
    }

    public void handleAuthoritativeSlot(final Container container, final int slot) {
        this.noteAuthoritativeUpdate(container, false, slot);
    }

    private void noteAuthoritativeUpdate(
            final Container container, final boolean fullContent, final int slot) {
        if (this.legacyOffhandCursor != null && container == this.user().get(InventoryTracker.class).getHudContainer()
                && container.getItem(0).isEmpty()) {
            // The server returned or dropped the carried offhand stack, for example after the inventory closed.
            this.legacyOffhandCursor = null;
        }
        if (!this.recovery.isActive() && this.craftedItemSynchronization != null) {
            this.craftedItemSynchronization.observe(container, fullContent, slot);
            if (this.craftedItemSynchronization.isComplete()) {
                this.craftedItemSynchronization = null;
                this.resetRecovery();
                this.drainQueuedInteractions();
                this.closeTemporaryInventoryIfIdle();
            }
        }
        if (!this.recovery.isActive() || (!this.hasPending() && !this.recoveringLegacyOffhand)) {
            return;
        }
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        if (this.recovery.observe(container, tracker.getHudContainer(), fullContent, slot)) {
            this.requests.clear();
            this.transferBatch = null;
            this.craftedItemSynchronization = null;
            this.recoveringLegacyOffhand = false;
            this.legacyOffhandCursor = null;
            this.resetRecovery();
            tracker.getInventoryContainer().updateCraftingOutput();
            PacketFactory.sendJavaContainerSetContent(this.user(), tracker.getInventoryContainer());
        }
    }

    private void resetRecovery() {
        this.pendingSinceNanos = 0;
        this.recovery.reset();
    }

    public void handleResponse(final ItemStackResponseInfo response) {
        if (this.mineBlockRequest != null
                && this.mineBlockRequest.requestId() == response.requestId()) {
            final MineBlockRequest request = this.mineBlockRequest;
            this.mineBlockRequest = null;
            this.handleMineBlockResponse(request, response);
            return;
        }
        if (this.recovery.isActive() && this.requests.containsKey(response.requestId())) {
            // The original screen has been closed. Its response cannot restore a complete
            // player inventory or cursor, and its slot IDs may now refer to another screen.
            return;
        }
        if (this.transferBatch != null && this.requests.containsKey(response.requestId())) {
            this.transferBatch.responses().putIfAbsent(response.requestId(), this.captureTransferResponse(response));
            if (this.transferBatch.responses().size() == this.transferBatch.requests().size()) {
                this.completeTransferBatch();
            }
            return;
        }
        final InventoryRequestStorage request = this.requests.remove(response.requestId());
        if (request == null) {
            ViaBedrock.getPlatform()
                    .getLogger()
                    .warning(
                            "Received unknown inventory request response: " + response.requestId());
            return;
        }
        this.resetRecovery();

        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        final Set<Container> changed = new HashSet<>();
        if (response.result() != ItemStackNetResult.Success) {
            this.clearQueuedInteractions();
            ViaBedrock.getPlatform()
                    .getLogger()
                    .warning(
                            "Inventory request "
                                    + response.requestId()
                                    + " failed: "
                                    + response.result());
            if (this.batchChanges == null) {
                changed.addAll(this.restoreRejectedRequest(request));
            }
        } else {
            changed.addAll(this.applySuccessfulResponse(response, request));
            if (this.synchronizeCraftedItems(request, response)) {
                this.requestInventoryRefresh();
            }
        }

        if (tracker.getCurrentContainer() instanceof InputContainer temporary) {
            if (temporary.handleResponse(response.requestId(), response.result() == ItemStackNetResult.Success)) {
                TradePackets.sendOffers(this.user(), (MerchantContainer) temporary);
            }
            if (temporary.isClosing()) {
                changed.remove(temporary);
            } else {
                changed.add(temporary);
            }
        }
        if (this.batchChanges != null) {
            this.batchChanges.addAll(changed);
            return;
        }
        tracker.getInventoryContainer().updateCraftingOutput();
        if (response.result() == ItemStackNetResult.Success) {
            this.drainQueuedInteractions();
        }

        this.finishDragClose();
        for (Container container : changed) {
            PacketFactory.sendJavaContainerSetContent(this.user(), container);
        }
        PacketFactory.sendJavaContainerSetContent(this.user(), tracker.getInventoryContainer());
        this.closeTemporaryInventoryIfIdle();
    }

    private void completeTransferBatch() {
        final TransferBatch batch = this.transferBatch;
        final InventoryTracker inventory = this.user().get(InventoryTracker.class);
        final Set<Container> changed = new HashSet<>();
        this.transferBatch = null;
        this.batchChanges = changed;
        final boolean wasPredicting = this.predictingClick;
        this.predictingClick = true;
        try {
            // Restore the oldest snapshot of each touched container, then replay accepted deltas.
            // A rejected later request must not restore an intermediate, unconfirmed network ID.
            for (final var request : batch.requests().reversed()) {
                changed.addAll(this.restoreRejectedRequest(request));
            }
            for (final var request : batch.requests()) {
                final var response = batch.responses().get(request.requestInfo().requestId()).current(inventory);
                if (response.result() == ItemStackNetResult.Success) {
                    changed.addAll(request.applyPrediction(inventory));
                }
                this.handleResponse(response);
            }
        } finally {
            this.predictingClick = wasPredicting;
            this.batchChanges = null;
        }
        inventory.getInventoryContainer().updateCraftingOutput();
        if (batch.responses().values().stream().allMatch(response -> response.response().result() == ItemStackNetResult.Success)) {
            this.drainQueuedInteractions();
        }
        this.finishDragClose();
        for (final var container : changed) {
            PacketFactory.sendJavaContainerSetContent(this.user(), container);
        }
        PacketFactory.sendJavaContainerSetContent(this.user(), inventory.getInventoryContainer());
        this.closeTemporaryInventoryIfIdle();
    }

    private BufferedTransferResponse captureTransferResponse(final ItemStackResponseInfo response) {
        if (response.result() != ItemStackNetResult.Success) {
            return new BufferedTransferResponse(response, Map.of());
        }
        final InventoryTracker inventory = this.user().get(InventoryTracker.class);
        final Map<Container, Long> revisions = new HashMap<>();
        for (final var info : response.containers()) {
            for (final var slot : info.slots()) {
                final var owner = inventory.getContainerFromName(info.containerName(), Byte.toUnsignedInt(slot.slot()));
                if (owner != null) {
                    revisions.put(owner, owner.serverRevision());
                }
            }
        }
        return new BufferedTransferResponse(response, Map.copyOf(revisions));
    }

    private void requestInventoryRefresh() {
        final PacketWrapper refresh = PacketWrapper.create(
                ServerboundBedrockPackets.INVENTORY_TRANSACTION, this.user());
        refresh.write(this.user().get(InventoryTransactionRewriter.class).getInventoryTransactionType(),
                new BedrockInventoryTransaction(0, List.of(), List.of(),
                        ComplexInventoryTransaction_Type.InventoryMismatch,
                        new InventoryTransactionData.MismatchTransactionData()));
        refresh.sendToServer(BedrockProtocol.class);
    }

    boolean synchronizeCraftedItems(final InventoryRequestStorage request,
                                     final ItemStackResponseInfo response) {
        this.craftedItemSynchronization = CraftedItemSynchronization.from(
                request, response, this.user().get(InventoryTracker.class));
        if (this.craftedItemSynchronization == null) {
            return false;
        }
        this.pendingSinceNanos = System.nanoTime();
        return true;
    }

    Set<Container> restoreRejectedRequest(final InventoryRequestStorage request) {
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        final Set<Container> changed = new HashSet<>();
        if (tracker.getHudContainer().serverRevision() == request.prevCursorContainer().serverRevision()) {
            if (request.hasCurrentMenu(tracker)) {
                tracker.getHudContainer().setItems(request.prevCursorContainer().getItems());
            } else {
                // The cursor survives a screen transition; temporary crafting cells do not.
                tracker.getHudContainer().setItem(0, request.prevCursorContainer().getItem(0).copy());
            }
        }
        changed.add(tracker.getInventoryContainer());
        for (final Container snapshot : request.prevContainers()) {
            final Container container = InventoryRequestStorage.resolveSnapshotContainer(tracker, snapshot);
            if (container != null && request.acceptsResponse(tracker, container)
                    && container.serverRevision() == snapshot.serverRevision()
                    && (container != tracker.getHudContainer() || request.hasCurrentMenu(tracker))) {
                container.setItems(snapshot.getItems());
                changed.add(container);
            }
        }
        return changed;
    }

    Set<Container> applySuccessfulResponse(final ItemStackResponseInfo response,
                                           final InventoryRequestStorage request) {
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        final Set<Container> changed = new HashSet<>(request.restoreUnconfirmedPredictions(tracker, response));
        if (!changed.isEmpty()) {
            this.clearQueuedInteractions();
        }
        for (ItemStackResponseContainerInfo containerInfo : response.containers()) {
            for (ItemStackResponseSlotInfo slotInfo : containerInfo.slots()) {
                final int requestSlot = Byte.toUnsignedInt(slotInfo.slot());
                final Container container =
                        tracker.getContainerFromName(containerInfo.containerName(), requestSlot);
                if (container != null && !request.acceptsResponse(tracker, container)) {
                    continue;
                }
                final int slot = container == null
                        ? -1 : request.responseSlot(container, containerInfo.containerName(), requestSlot);
                if (slot < 0) {
                    ViaBedrock.getPlatform()
                            .getLogger()
                            .warning(
                                    "Inventory response refers to unknown slot: "
                                            + containerInfo.containerName()
                                            + "/"
                                            + requestSlot);
                    continue;
                }
                if (!request.acceptsResponse(tracker, container, slot)) {
                    continue;
                }
                final int requested = request.responseSlot(container, containerInfo.containerName(), Byte.toUnsignedInt(slotInfo.requestedSlot()));
                if (requested < 0 || !request.acceptsResponse(tracker, container, requested)) {
                    continue;
                }
                final BedrockItem current = container.getItem(slot);
                final BedrockItem predicted = request.predictedItem(container, requested);
                if (requested != slot && slotInfo.amount() != 0 && (predicted == null || predicted.isEmpty())) {
                    continue;
                }
                // A full slot update with this network ID carries metadata absent from the response.
                final boolean authoritativeIdentity = current.netId() != null
                        && current.netId() == slotInfo.itemNetId();
                final boolean newerIdentity = authoritativeIdentity && request.hasServerUpdate(container);
                final BedrockItem identity = authoritativeIdentity && (requested == slot || newerIdentity) || predicted == null || predicted.isEmpty()
                        ? current : predicted;
                container.setItem(slot, reconcileResponseItem(identity, slotInfo,
                        !newerIdentity));
                changed.add(container);
            }
        }
        return changed;
    }

    /** Applies a successful response's count, network ID, custom name and durability correction to the slot item. */
    static BedrockItem reconcileResponseItem(final BedrockItem current,
                                             final ItemStackResponseSlotInfo slotInfo) {
        return reconcileResponseItem(current, slotInfo, true);
    }

    /** A newer authoritative slot update keeps its own durability; the correction belongs to the predicted item. */
    static BedrockItem reconcileResponseItem(final BedrockItem current,
                                             final ItemStackResponseSlotInfo slotInfo, final boolean correctDurability) {
        if (slotInfo.amount() == 0) {
            return BedrockItem.empty();
        }
        final BedrockItem item = current.copy();
        item.setAmount(Byte.toUnsignedInt(slotInfo.amount()));
        item.setNetId(slotInfo.itemNetId());

        final CompoundTag tag = item.tag() == null ? new CompoundTag() : item.tag();
        final CompoundTag display = tag.getCompoundTag("display");
        if (slotInfo.customName() != null && !slotInfo.customName().isEmpty()) {
            final CompoundTag updatedDisplay = display == null ? new CompoundTag() : display;
            updatedDisplay.putString("Name", slotInfo.customName());
            tag.put("display", updatedDisplay);
        } else if (display != null) {
            display.remove("Name");
            if (display.isEmpty()) {
                tag.remove("display");
            }
        }
        // Native response helper 0x1483c3867 compares the correction with the item's IntTag Damage, absent as 0,
        // and writes a different value as an IntTag. An equal value, including zero without NBT, changes nothing.
        final var damageTag = tag.getIntTag("Damage");
        final int damage = damageTag == null ? 0 : damageTag.asInt();
        if (correctDurability && slotInfo.durability() != damage) {
            tag.putInt("Damage", slotInfo.durability());
        }
        item.setTag(tag.isEmpty() ? null : tag);
        return item;
    }

    private void handleMineBlockResponse(final MineBlockRequest request,
                                         final ItemStackResponseInfo response) {
        if (response.result() != ItemStackNetResult.Success) {
            return;
        }
        final InventoryContainer inventory = this.user().get(InventoryTracker.class)
                .getInventoryContainer();
        final BedrockItem current = inventory.getItem(request.hotbarSlot());
        for (ItemStackResponseContainerInfo containerInfo : response.containers()) {
            final ContainerEnumName name = containerInfo.containerName().name();
            if (name != ContainerEnumName.CombinedHotbarAndInventoryContainer
                    && name != ContainerEnumName.HotbarContainer
                    && name != ContainerEnumName.InventoryContainer) {
                continue;
            }
            for (ItemStackResponseSlotInfo slotInfo : containerInfo.slots()) {
                if (Byte.toUnsignedInt(slotInfo.slot()) != request.hotbarSlot()) {
                    continue;
                }
                final BedrockItem corrected = correctedMineBlockItem(
                        current, request.stackNetworkId(), slotInfo);
                if (corrected == null) {
                    return;
                }
                inventory.setItem(request.hotbarSlot(), corrected);
                PacketFactory.sendJavaContainerSetContent(this.user(), inventory);
                return;
            }
        }
    }

    static BedrockItem correctedMineBlockItem(final BedrockItem current,
                                              final int expectedNetId,
                                              final ItemStackResponseSlotInfo slotInfo) {
        if (current.isEmpty() || !java.util.Objects.equals(current.netId(), expectedNetId)) {
            return null;
        }
        if (slotInfo.amount() == 0) {
            return BedrockItem.empty();
        }
        final BedrockItem corrected = current.copy();
        corrected.setAmount(Byte.toUnsignedInt(slotInfo.amount()));
        corrected.setNetId(slotInfo.itemNetId());
        final CompoundTag tag = corrected.tag() != null
                ? corrected.tag() : new CompoundTag();
        tag.put("Damage", new IntTag(slotInfo.durability()));
        corrected.setTag(tag);
        return corrected;
    }

    void drainQueuedInteractions() {
        final InventoryTracker tracker = this.user().get(InventoryTracker.class);
        while (!this.hasPending() && !this.isWaitingForLegacyOffhand()
                && tracker.getPendingCloseContainer() == null
                && !this.isWaitingForInventoryOpen()
                && !this.queuedInteractions.isEmpty()) {
            final QueuedInteraction interaction = this.queuedInteractions.removeFirst();
            if (!interaction.isValid(tracker) || !interaction.apply()) {
                this.clearQueuedInteractions();
                this.finishDragClose();
                final Container current = tracker.getCurrentContainer();
                PacketFactory.sendJavaContainerSetContent(this.user(),
                        current != null ? current : tracker.getInventoryContainer());
                return;
            }
            if (interaction instanceof QueuedDragVisits visits && !visits.clicks().isEmpty()) {
                this.queuedInteractions.addFirst(visits);
            }
        }
        this.finishDragClose();
    }

    private record DeferredDragClose(Container container, long generation, Runnable close) { }

    private record MineBlockRequest(int requestId, int hotbarSlot, int stackNetworkId,
                                    long sentAtNanos) { }

    record PendingLegacyOffhand(BedrockItem item, boolean taking, long sentAtNanos) {

        boolean matches(final BedrockItem observed) {
            if (this.taking) {
                return observed.isEmpty();
            }
            return !observed.isEmpty()
                    && !this.item.isDifferent(observed)
                    && this.item.amount() == observed.amount();
        }

    }

    record PendingLegacyCursorPlacement(BedrockItem item, int inventorySlot, long sentAtNanos) {

        boolean matches(final BedrockItem observed) {
            return !observed.isEmpty()
                    && !this.item.isDifferent(observed)
                    && this.item.amount() == observed.amount();
        }

    }

    static final class PendingInventoryOpenClicks {

        private final ArrayDeque<InventoryOpenClick> clicks = new ArrayDeque<>();
        private long openedAtNanos;
        private boolean waiting;

        boolean begin(final long now) {
            if (this.waiting) {
                return false;
            }
            this.waiting = true;
            this.openedAtNanos = now;
            return true;
        }

        boolean isWaiting() {
            return this.waiting;
        }

        boolean add(final InventoryOpenClick click, final long now) {
            if (this.clicks.size() >= MAX_QUEUED_INTERACTIONS) {
                this.clear();
                return false;
            }
            this.begin(now);
            this.clicks.addLast(click);
            return true;
        }

        boolean isEmpty() {
            return this.clicks.isEmpty();
        }

        List<InventoryOpenClick> drain() {
            final List<InventoryOpenClick> pending = List.copyOf(this.clicks);
            this.clear();
            return pending;
        }

        boolean expire(final long now, final long timeoutNanos) {
            if (!this.waiting || now - this.openedAtNanos < timeoutNanos) {
                return false;
            }
            this.clear();
            return true;
        }

        void discardClicks() {
            this.clicks.clear();
        }

        void clear() {
            this.discardClicks();
            this.openedAtNanos = 0;
            this.waiting = false;
        }
    }

    record InventoryOpenClick(int revision, short slot, byte button, ContainerInput action) { }

    private record TransferBatch(List<InventoryRequestStorage> requests,
                                 Int2ObjectOpenHashMap<BufferedTransferResponse> responses) { }

    private record BufferedTransferResponse(ItemStackResponseInfo response, Map<Container, Long> revisions) {

        private ItemStackResponseInfo current(final InventoryTracker inventory) {
            if (this.response.result() != ItemStackNetResult.Success) {
                return this.response;
            }
            final List<ItemStackResponseContainerInfo> containers = this.response.containers().stream().map(info ->
                    new ItemStackResponseContainerInfo(info.containerName(), info.slots().stream().filter(slot -> {
                        final var owner = inventory.getContainerFromName(info.containerName(), Byte.toUnsignedInt(slot.slot()));
                        // Keep unknown slots for the normal response diagnostic. A new owner or
                        // a later contents update supersedes an earlier buffered acknowledgment.
                        return owner == null || Long.valueOf(owner.serverRevision()).equals(this.revisions.get(owner));
                    }).toList())).filter(info -> !info.slots().isEmpty()).toList();
            return new ItemStackResponseInfo(this.response.result(), this.response.requestId(), containers);
        }

    }

    interface QueuedInteraction {

        Container container();

        default boolean isScreenInteraction() {
            return true;
        }

        default boolean isValid(final InventoryTracker tracker) {
            return tracker.getContainerServerbound(this.container().javaContainerId()) == this.container();
        }

        boolean apply();
    }

    private record QueuedCreativeSlot(UserConnection user, InventoryContainer container, int javaSlot,
                                      Item item) implements QueuedInteraction {

        @Override
        public boolean isScreenInteraction() {
            return false;
        }

        @Override
        public boolean isValid(final InventoryTracker tracker) {
            return tracker.getInventoryContainer() == this.container;
        }

        @Override
        public boolean apply() {
            return InventoryPackets.handleCreativeSlot(this.user, this.javaSlot, this.item);
        }
    }

    private record QueuedClick(UserConnection user, Container container, int revision, short slot, byte button,
                               ContainerInput action) implements QueuedInteraction {

        @Override
        public boolean apply() {
            return InventoryPackets.handleLegacyOffhandClick(
                    this.user, this.container, this.slot, this.button, this.action)
                    || this.container.handleClick(this.revision, this.slot, this.button, this.action);
        }
    }

    /** One pointer path remains one queued interaction, bounded by the menu's unique Java slots. */
    private record QueuedDragVisits(Container container, byte button, long generation, ArrayDeque<QueuedClick> clicks,
                                    Set<Short> slots) implements QueuedInteraction {

        private QueuedDragVisits(final Container container, final byte button, final long generation) {
            this(container, button, generation, new ArrayDeque<>(), new HashSet<>());
        }

        private void add(final QueuedClick click) {
            if (this.slots.add(click.slot())) {
                this.clicks.addLast(click);
            }
        }

        @Override
        public boolean isValid(final InventoryTracker tracker) {
            return QueuedInteraction.super.isValid(tracker) && tracker.currentContainerGeneration() == this.generation;
        }

        @Override
        public boolean apply() {
            return this.clicks.removeFirst().apply();
        }
    }

    private record QueuedContainerClose(InputContainer container) implements QueuedInteraction {

        @Override
        public boolean apply() {
            return this.container.handleClose();
        }
    }

    private record QueuedMerchantResult(MerchantContainer container, int networkId, int revision) implements QueuedInteraction {

        @Override
        public boolean apply() {
            return this.container.continueQuickMove(this.networkId, this.revision);
        }
    }

    private record QueuedButtonClick(Container container, int button) implements QueuedInteraction {

        @Override
        public boolean apply() {
            return this.container.handleButtonClick(this.button);
        }
    }

}
