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
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;

import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSection;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

public abstract class Container {

    /** Negotiates incremental ordinary-stack input using the existing quick-craft phases. */
    public static final String INCREMENTAL_DRAG_CHANNEL = "viabedrock:incremental_drag_v1";

    private static final Set<String> FURNACE_FUEL_ITEMS = Set.of(
            "minecraft:coal_block", "minecraft:blaze_rod", "minecraft:lava_bucket",
            "minecraft:dried_kelp_block", "minecraft:stick", "minecraft:bamboo",
            "minecraft:scaffolding", "minecraft:bamboo_mosaic");
    private static final Set<String> FURNACE_FUEL_TAGS = Set.of(
            "minecraft:coals", "minecraft:planks", "minecraft:wooden_slabs",
            "minecraft:wooden_tier", "minecraft:boats");

    protected final UserConnection user;
    protected final byte containerId;
    protected final ContainerType type;
    protected final TextComponent title;
    protected final BlockPosition position;
    protected final BedrockItem[] items;
    protected final Set<String> validBlockTags;
    private BlockBinding blockBinding;
    private long serverRevision;
    private final Map<Integer, Integer> data = new HashMap<>();
    private long serverDataRevision;
    private QuickCraftState quickCraftState;
    private NativeDrag nativeDrag;

    public Container(
            final UserConnection user,
            final byte containerId,
            final ContainerType type,
            final TextComponent title,
            final BlockPosition position,
            final int size,
            final String... validBlockTags) {
        this.user = user;
        this.containerId = containerId;
        this.type = type;
        this.title = title;
        this.position = position;
        this.items = BedrockItem.emptyArray(size);
        this.validBlockTags = Set.of(validBlockTags);
        this.blockBinding = position == null ? BlockBinding.SERVER : BlockBinding.UNRESOLVED;
    }

    protected Container(
            final UserConnection user,
            final byte containerId,
            final ContainerType type,
            final TextComponent title,
            final BlockPosition position,
            final BedrockItem[] items,
            final Set<String> validBlockTags) {
        this.user = user;
        this.containerId = containerId;
        this.type = type;
        this.title = title;
        this.position = position;
        this.items = items;
        this.validBlockTags = validBlockTags;
        this.blockBinding = position == null ? BlockBinding.SERVER : BlockBinding.UNRESOLVED;
    }

    public boolean handleClick(
            final int revision,
            final short javaSlot,
            final byte button,
            final ContainerInput action) {
        if (action != ContainerInput.QUICK_CRAFT) {
            this.cancelQuickCraft();
        }
        if (action == ContainerInput.QUICK_CRAFT && (this.nativeDrag != null
                || (button == 0 || button == 4) && this.supportsIncrementalDrag())) {
            try {
                return this.handleNativeDrag(revision, javaSlot, button);
            } catch (final RuntimeException error) {
                this.cancelQuickCraft();
                throw error;
            }
        }
        if (action == ContainerInput.QUICK_CRAFT && this.handleQuickCraftPhase(javaSlot, button)) {
            return true;
        }
        try {
            return this.handleClickRequest(revision, javaSlot, button, action);
        } finally {
            if (action == ContainerInput.QUICK_CRAFT) {
                this.cancelQuickCraft();
            }
        }
    }

    private boolean handleClickRequest(final int revision, final short javaSlot, final byte button, final ContainerInput action) {
        if (javaSlot == -1) {
            return false;
        }

        final InventoryTracker inventoryTracker = this.user.get(InventoryTracker.class);
        final InventoryRequestTracker inventoryRequestTracker = this.user.get(InventoryRequestTracker.class);
        final ClickContext clickContext =
                new ClickContext(
                        this,
                        this.bedrockSlot(javaSlot < 0 ? 0 : javaSlot),
                        inventoryTracker,
                        inventoryRequestTracker);

        clickContext.snapshot(this);

        final List<ItemStackRequestAction> itemActions;
        inventoryRequestTracker.setPredictingClick(true);
        try {
            itemActions = switch (action) {
                case PICKUP -> this.handlePickupClick(clickContext, javaSlot, button);
                case SWAP ->
                    this.singletonAction(
                                    this.handleSwapClick(clickContext, javaSlot, button));
                case QUICK_MOVE -> this.handleQuickMoveClick(clickContext, javaSlot);
                case THROW ->
                    this.singletonAction(
                                    this.handleThrowClick(clickContext, javaSlot, button));
                case QUICK_CRAFT -> this.handleQuickCraftClick(clickContext, button);
                case PICKUP_ALL -> this.handlePickupAllClick(clickContext, javaSlot);
                default -> List.of();
            };
        } finally {
            inventoryRequestTracker.setPredictingClick(false);
        }

        return this.sendClickRequest(clickContext, revision, itemActions);
    }

    /** Copy the native item behind a Java slot without exposing mutable authoritative storage. */
    public BedrockItem getItemInJavaSlot(final short javaSlot) {
        final var source = javaSlot < 0 ? null : this.resolveJavaSlot(this.user.get(InventoryTracker.class), javaSlot);
        return source == null ? null : source.container().getItem(source.bedrockSlot()).copy();
    }

    /** Complete a native held quantity without approximating it with repeated Java clicks. */
    public boolean handleNativeQuantityPickup(final int revision, final short javaSlot, final int amount) {
        final var inventory = this.user.get(InventoryTracker.class);
        final var requests = this.user.get(InventoryRequestTracker.class);
        if (javaSlot < 0 || amount < 1 || amount > 255 || inventory.getCurrentContainer() != this
                || !this.user.get(GameSessionStorage.class).isInventoryServerAuthoritative()
                || !requests.canStartRecipePlacement() || requests.isPredictingClick()
                || !inventory.getHudContainer().getItem(0).isEmpty()) {
            return false;
        }
        final var source = this.resolveJavaSlot(inventory, javaSlot);
        if (source == null) {
            return false;
        }
        final var item = source.container().getItem(source.bedrockSlot());
        if (item.isEmpty() || item.netId() == null || item.netId() <= 0 || item.amount() < amount
                || !source.container().canTakeItem(source.bedrockSlot(), amount)
                || !inventory.getHudContainer().canPlaceItem(0, item, amount)) {
            return false;
        }
        this.cancelQuickCraft();
        final var context = new ClickContext(source.container(), source.bedrockSlot(), inventory, requests);
        context.snapshot(source.container());
        requests.setPredictingClick(true);
        final ItemStackRequestAction take;
        try {
            take = this.handlePickupTake(context, source.container(), source.bedrockSlot(), amount, item);
        } finally {
            requests.setPredictingClick(false);
        }
        return this.sendClickRequest(context, revision, this.singletonAction(take));
    }

    /** Return the whole cursor to its retained source before native quantity selection starts. */
    public boolean handleNativeCursorReturn(final int revision, final short javaSlot) {
        final var inventory = this.user.get(InventoryTracker.class);
        final var requests = this.user.get(InventoryRequestTracker.class);
        if (javaSlot < 0 || inventory.getCurrentContainer() != this
                || !this.user.get(GameSessionStorage.class).isInventoryServerAuthoritative()
                || !requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return false;
        }
        final var source = this.resolveJavaSlot(inventory, javaSlot);
        if (source == null) {
            return false;
        }
        final var cursor = inventory.getHudContainer().getItem(0);
        final var item = source.container().getItem(source.bedrockSlot());
        if (cursor.isEmpty() || cursor.netId() == null || cursor.netId() <= 0
                || !item.isEmpty() && !this.user.get(ItemRewriter.class).canMerge(cursor, item)
                || cursor.amount() + item.amount() > source.container().maxStackSize(source.bedrockSlot(), cursor)
                || !inventory.getHudContainer().canTakeItem(0, cursor.amount())
                || !source.container().canPlaceItem(source.bedrockSlot(), cursor, cursor.amount())) {
            return false;
        }
        this.cancelQuickCraft();
        final var context = new ClickContext(source.container(), source.bedrockSlot(), inventory, requests);
        context.snapshot(source.container());
        requests.setPredictingClick(true);
        final ItemStackRequestAction place;
        try {
            place = this.handlePickupPlace(context, source.container(), source.bedrockSlot(), (byte) 0, cursor, item);
        } finally {
            requests.setPredictingClick(false);
        }
        return this.sendClickRequest(context, revision, this.singletonAction(place));
    }

    private boolean sendClickRequest(final ClickContext clickContext, final int revision,
                                     final List<ItemStackRequestAction> itemActions) {
        if (itemActions.isEmpty()) {
            return false;
        }

        final ItemStackRequestInfo request =
                new ItemStackRequestInfo(
                        clickContext.inventoryRequestTracker.nextRequestId(),
                        itemActions,
                        List.of(),
                        TextProcessingEventOrigin.unknown);

        clickContext.inventoryRequestTracker.addRequest(
                new InventoryRequestStorage(
                        request,
                        revision,
                        clickContext.prevCursorContainer,
                        clickContext.prevContainers)); // Store the request to track it later
        PacketFactory.sendBedrockInventoryRequest(this.user, new ItemStackRequestInfo[] {request});

        return true;
    }

    private List<ItemStackRequestAction> handlePickupClick(
            final ClickContext clickContext, final short javaSlot, final byte button) {
        final BedrockItem cursorItem = clickContext.inventoryTracker.getHudContainer().getItem(0);
        if (javaSlot == -999) {
            return this.singletonAction(this.dropCursorItem(clickContext.inventoryTracker, button));
        }
        final SlotRef destination = this.resolveJavaSlot(clickContext.inventoryTracker, javaSlot);
        if (destination == null) {
            return List.of();
        }
        final Container container = destination.container();
        final int bedrockSlot = destination.bedrockSlot();
        clickContext.container = container;
        clickContext.bedrockSlot = bedrockSlot;
        clickContext.snapshot(container);

        final BedrockItem item = container.getItem(bedrockSlot);
        final BundleContainer cursorBundle = BundleContainer.fromItem(this.user, cursorItem);
        // A held bundle collects the result through its own storage request; the cursor merge only applies to plain stacks.
        if (cursorBundle == null && !cursorItem.isEmpty()
                && container.getFullContainerName(bedrockSlot).name() == ContainerEnumName.FurnaceResultContainer) {
            final var items = this.user.get(ItemRewriter.class);
            final var cursor = clickContext.inventoryTracker.getHudContainer();
            if (item.isEmpty() || cursorItem.netId() == null || !items.canMerge(item, cursorItem)
                    || item.amount() + cursorItem.amount() > cursor.maxStackSize(0, cursorItem)) {
                return List.of();
            }
            return this.singletonAction(this.handlePickupTake(clickContext, container, bedrockSlot, item.amount(), item));
        }
        if (cursorBundle != null && ((button == 0 && !item.isEmpty()) || (button == 1 && item.isEmpty()))) {
            clickContext.snapshot(cursorBundle);
            if (button == 0) {
                return cursorBundle.insert(container, bedrockSlot, cursorItem);
            }
            final BedrockItem extracted = cursorBundle.selectedItem(false);
            return container.canPlaceItem(bedrockSlot, extracted, extracted.amount())
                    ? cursorBundle.extract(container, bedrockSlot, false) : List.of();
        }
        final BundleContainer slotBundle = BundleContainer.fromItem(this.user, item);
        if (slotBundle != null) {
            if (button == 0 && !cursorItem.isEmpty()) {
                clickContext.snapshot(slotBundle);
                return slotBundle.insert(clickContext.inventoryTracker.getHudContainer(), 0, item);
            }
            if (button == 1 && cursorItem.isEmpty()) {
                clickContext.snapshot(slotBundle);
                return slotBundle.extract(clickContext.inventoryTracker.getHudContainer(), 0, true);
            }
            slotBundle.toggleSelectedItem(-1);
        }
        if (item.isEmpty() && cursorItem.isEmpty()) {
            return List.of();
        }

        if (cursorItem.isEmpty()) {
            return this.singletonAction(this.handlePickupTake(clickContext, container, bedrockSlot, button, item));
        }

        final ItemRewriter itemRewriter = this.user.get(ItemRewriter.class);

        if (item.isEmpty()
                || (itemRewriter.canMerge(cursorItem, item)
                        && item.amount() < container.maxStackSize(bedrockSlot, item))) {
            return this.singletonAction(this.handlePickupPlace(
                    clickContext, container, bedrockSlot, button, cursorItem, item));
        }

        return this.singletonAction(this.handlePickupSwap(clickContext, container, bedrockSlot, cursorItem, item));
    }

    private ItemStackRequestAction handlePickupTake(
            final ClickContext clickContext,
            final Container container,
            final int bedrockSlot,
            final byte button,
            final BedrockItem item) {
        final int amountToTake = (button == 0 ? NativeTransferQuantity.ALL : NativeTransferQuantity.HALF).count(item.amount());
        return this.handlePickupTake(clickContext, container, bedrockSlot, amountToTake, item);
    }

    private ItemStackRequestAction handlePickupTake(
            final ClickContext clickContext, final Container container, final int bedrockSlot,
            final int amountToTake, final BedrockItem item) {
        // A request must name the source stack. Leave stacks without a known identity untouched.
        if (item.netId() == null || !container.canTakeItem(bedrockSlot, amountToTake)) {
            return null;
        }

        final var cursor = clickContext.inventoryTracker.getHudContainer();
        final var cursorItem = cursor.getItem(0);
        final BedrockItem finalCursorItem = cursorItem.isEmpty()
                ? this.copyStackWithAmount(item, amountToTake)
                : this.copyStackWithAmount(cursorItem, cursorItem.amount() + amountToTake);
        cursor.setItem(0, finalCursorItem);

        final BedrockItem finalContainerItem = this.itemAfterRemovingAmount(item, amountToTake);
        container.setItem(bedrockSlot, finalContainerItem);

        return new ItemStackRequestAction.TakeAction(
                amountToTake,
                container.requestSlotInfo(bedrockSlot, item.netId()),
                cursor.requestSlotInfo(0, cursorItem.isEmpty() ? 0 : cursorItem.netId()));
    }

    private ItemStackRequestAction handlePickupPlace(
            final ClickContext clickContext,
            final Container container,
            final int bedrockSlot,
            final byte button,
            final BedrockItem cursorItem,
            final BedrockItem item) {
        final int amt = (button == 0 ? NativeTransferQuantity.ALL : NativeTransferQuantity.ONE).count(cursorItem.amount());
        final int amountToPlace =
                item.isEmpty()
                        ? Math.min(amt, container.maxStackSize(bedrockSlot, cursorItem))
                        : Math.min(
                                container.maxStackSize(bedrockSlot, item) - item.amount(),
                                amt);
        if (amountToPlace <= 0 || cursorItem.netId() == null || !container.canPlaceItem(bedrockSlot, cursorItem, amountToPlace)
                || !clickContext.inventoryTracker.getHudContainer().canTakeItem(0, amountToPlace)) {
            return null;
        }

        final int containerNetId = item.netId() != null ? item.netId() : 0;
        BedrockItem finalContainerItem = item.copy();
        if (item.isEmpty()) {
            finalContainerItem = cursorItem.copy();
            finalContainerItem.setAmount(amountToPlace);
        } else {
            finalContainerItem.setAmount(item.amount() + amountToPlace);
        }
        container.setItem(bedrockSlot, finalContainerItem);

        final int cursorNetId = cursorItem.netId();
        final BedrockItem finalCursorItem = this.itemAfterRemovingAmount(cursorItem, amountToPlace);
        clickContext.inventoryTracker.getHudContainer().setItem(0, finalCursorItem);

        return new ItemStackRequestAction.PlaceAction(
                amountToPlace,
                clickContext.inventoryTracker.getHudContainer().requestSlotInfo(0, cursorNetId),
                container.requestSlotInfo(bedrockSlot, containerNetId));
    }

    private ItemStackRequestAction handlePickupSwap(
            final ClickContext clickContext,
            final Container container,
            final int bedrockSlot,
            final BedrockItem cursorItem,
            final BedrockItem item) {
        final Container cursor = clickContext.inventoryTracker.getHudContainer();
        if (cursorItem.netId() == null || item.netId() == null
                || !container.canPlaceItem(bedrockSlot, cursorItem, cursorItem.amount())
                || !cursor.canPlaceItem(0, item, item.amount())
                || !container.canTakeItem(bedrockSlot, item.amount())
                || !cursor.canTakeItem(0, cursorItem.amount())) {
            return null;
        }
        final BedrockItem cursorCopy = cursorItem.copy();
        final BedrockItem itemCopy = item.copy();

        container.setItem(bedrockSlot, cursorCopy);
        clickContext.inventoryTracker.getHudContainer().setItem(0, itemCopy);

        return new ItemStackRequestAction.SwapAction(
                clickContext.inventoryTracker.getHudContainer().requestSlotInfo(0, cursorItem.netId()),
                container.requestSlotInfo(bedrockSlot, item.netId()));
    }

    private ItemStackRequestAction handleSwapClick(
            final ClickContext clickContext, final short javaSlot, final byte button) {
        if (button != 40 && (button < 0 || button > 8)) {
            return null;
        }
        final SlotRef source = this.resolveJavaSlot(clickContext.inventoryTracker, javaSlot);
        if (source == null) {
            return null;
        }
        final Container container = source.container();
        final int sourceSlot = source.bedrockSlot();
        final Container targetContainer = button == 40
                ? clickContext.inventoryTracker.getOffhandContainer()
                : clickContext.inventoryTracker.getInventoryContainer();
        final int targetSlot = button == 40 ? 0 : button;
        if (container == targetContainer && sourceSlot == targetSlot) {
            return null;
        }
        clickContext.snapshot(container);
        clickContext.snapshot(targetContainer);

        final BedrockItem item = container.getItem(sourceSlot).copy();
        final BedrockItem targetItem = targetContainer.getItem(targetSlot).copy();

        if (item.isEmpty() && targetItem.isEmpty()) {
            return null;
        }

        if (!container.canPlaceItem(sourceSlot, targetItem, targetItem.amount())
                || !targetContainer.canPlaceItem(targetSlot, item, item.amount())
                || !item.isEmpty() && !container.canTakeItem(sourceSlot, item.amount())
                || !targetItem.isEmpty() && !targetContainer.canTakeItem(targetSlot, targetItem.amount())) {
            return null;
        }
        container.setItem(sourceSlot, targetItem);
        targetContainer.setItem(targetSlot, item);

        return swapAction(container, sourceSlot, item, targetContainer, targetSlot, targetItem);
    }

    static ItemStackRequestAction swapAction(final Container container, final int sourceSlot,
                                             final BedrockItem item, final Container targetContainer,
                                             final int targetSlot, final BedrockItem targetItem) {
        if (targetItem.isEmpty()) {
            return new ItemStackRequestAction.PlaceAction(
                    item.amount(),
                    container.requestSlotInfo(sourceSlot, item.netId()),
                    targetContainer.requestSlotInfo(targetSlot, 0));
        } else if (item.isEmpty()) {
            return new ItemStackRequestAction.PlaceAction(
                    targetItem.amount(),
                    targetContainer.requestSlotInfo(targetSlot, targetItem.netId()),
                    container.requestSlotInfo(sourceSlot, 0));
        }

        return new ItemStackRequestAction.SwapAction(
                targetContainer.requestSlotInfo(targetSlot, targetItem.netId()),
                container.requestSlotInfo(sourceSlot, item.netId()));
    }

    private List<ItemStackRequestAction> handleQuickMoveClick(
            final ClickContext clickContext, final short javaSlot) {
        final SlotRef source = this.resolveJavaSlot(clickContext.inventoryTracker, javaSlot);
        if (source == null) {
            return List.of();
        }

        BedrockItem sourceItem = source.container().getItem(source.bedrockSlot());
        if (!source.container().canTakeItem(source.bedrockSlot(), sourceItem.amount())) {
            return List.of();
        }

        final ItemRewriter itemRewriter = this.user.get(ItemRewriter.class);

        final List<ItemStackRequestAction> actions = new ArrayList<>();
        final List<QuickMoveDestination> destinations = quickMoveDestinations(this.quickMoveRanges(javaSlot, source));
        furnaceMove:
        for (final QuickMoveDestination destination : destinations) {
            for (boolean mergePass : new boolean[] {true, false}) {
                final int actionsBeforePass = actions.size();
                for (final int bedrockDestSlot : destination.slots()) {
                    if (sourceItem.isEmpty()) {
                        break;
                    }
                    if (source.container() == destination.container()
                            && source.bedrockSlot() == bedrockDestSlot) {
                        continue;
                    }
                    final BedrockItem destinationItem = destination.container().getItem(bedrockDestSlot);
                    final int slotMaxStackSize = destination.container().maxStackSize(bedrockDestSlot, sourceItem);
                    if (mergePass) {
                        if (destinationItem == null
                                || destinationItem.isEmpty()
                                || !itemRewriter.canMerge(sourceItem, destinationItem)
                                || destinationItem.amount() >= slotMaxStackSize) {
                            continue;
                        }
                    } else if (destinationItem != null && !destinationItem.isEmpty()) {
                        continue;
                    }

                    final int amountToMove =
                            mergePass
                                    ? Math.min(
                                            sourceItem.amount(),
                                            slotMaxStackSize - destinationItem.amount())
                                    : Math.min(sourceItem.amount(), slotMaxStackSize);
                    if (amountToMove <= 0 || !destination.container().canPlaceItem(bedrockDestSlot, sourceItem, amountToMove)) {
                        continue;
                    }

                    final int destNetId =
                            destinationItem != null && !destinationItem.isEmpty()
                                    ? destinationItem.netId()
                                    : 0;

                    clickContext.snapshot(source.container());
                    clickContext.snapshot(destination.container());
                    actions.add(
                            new ItemStackRequestAction.PlaceAction(
                                    amountToMove,
                                    source.container().requestSlotInfo(source.bedrockSlot(), sourceItem.netId()),
                                    destination.container().requestSlotInfo(bedrockDestSlot, destNetId)));

                    final BedrockItem newSourceItem =
                            this.itemAfterRemovingAmount(sourceItem, amountToMove);
                    source.container().setItem(source.bedrockSlot(), newSourceItem);
                    if (destinationItem == null || destinationItem.isEmpty()) {
                        final BedrockItem newDestinationItem = sourceItem.copy();
                        newDestinationItem.setAmount(amountToMove);
                        destination.container().setItem(bedrockDestSlot, newDestinationItem);
                    } else {
                        final BedrockItem newDestinationItem = destinationItem.copy();
                        newDestinationItem.setAmount(destinationItem.amount() + amountToMove);
                        destination.container().setItem(bedrockDestSlot, newDestinationItem);
                    }
                    sourceItem = newSourceItem;
                }
                if (this.isFurnace() && destination.container() == this
                        && actions.size() > actionsBeforePass) {
                    break furnaceMove;
                }
            }
        }

        return actions;
    }

    private ItemStackRequestAction handleThrowClick(
            final ClickContext clickContext, final short javaSlot, final byte button) {
        if (javaSlot == -999) {
            return this.dropCursorItem(clickContext.inventoryTracker, button);
        }

        final SlotRef source = this.resolveJavaSlot(clickContext.inventoryTracker, javaSlot);
        if (source == null) {
            return null;
        }
        final Container container = source.container();
        clickContext.snapshot(container);
        final BedrockItem item = container.getItem(source.bedrockSlot());

        if (item.isEmpty()) {
            return null;
        }

        return this.dropItem(container, source.bedrockSlot(), button == 0 ? 1 : item.amount());
    }

    /** Close after retained input is reconciled. Temporary input containers return items first. */
    public void beginClose() {
        this.user.get(InventoryTracker.class).markPendingClose(this);
        PacketFactory.sendBedrockContainerClose(this.user, this.containerId, ContainerType.NONE);
    }

    public void cancelQuickCraft() {
        if (this.quickCraftState == null && this.nativeDrag == null) {
            return;
        }
        this.user.get(InventoryTracker.class).setCursorItemDrag(false);
        this.quickCraftState = null;
        this.nativeDrag = null;
    }

    /** Retain accepted pointer input until its server replies settle before closing this opening. */
    public boolean hasIncrementalDrag() {
        return this.nativeDrag != null;
    }

    /** A retired source publication must not cancel a later cursor-origin gesture. */
    public boolean hasSelectedSourceDrag() {
        return this.nativeDrag != null && !this.nativeDrag.cursorSource;
    }

    public boolean supportsIncrementalDrag() {
        return this.incrementalDragEnabled()
                && !this.user.get(ItemRewriter.class).isBundle(this.user.get(InventoryTracker.class).getHudContainer().getItem(0));
    }

    private boolean incrementalDragEnabled() {
        final var channels = this.user.get(ChannelStorage.class);
        final var game = this.user.get(GameSessionStorage.class);
        return channels != null && channels.hasChannel(INCREMENTAL_DRAG_CHANNEL)
                && game != null && game.isInventoryServerAuthoritative();
    }

    /** Complete an ordinary selected-source tap without manufacturing a cursor pickup. */
    public boolean handleNativeSourceTap(final int revision, final short sourceSlot,
                                         final short destinationSlot, final int quantity) {
        final var inventory = this.user.get(InventoryTracker.class);
        if (destinationSlot < 0 || sourceSlot == destinationSlot
                || this.resolveJavaSlot(inventory, destinationSlot) == null
                || !this.beginNativeSourceDrag(sourceSlot, quantity)) {
            return false;
        }
        try {
            // Native ordinary taps signal an operation even when a full destination moves nothing.
            // Drawing uses the same transfer owner without these Start/Stop signals.
            inventory.setCursorItemDrag(true);
            return this.handleNativeDrag(revision, destinationSlot, (byte) 1);
        } finally {
            this.cancelQuickCraft();
        }
    }

    /** Start an admitted selected-source gesture without moving its budget onto the cursor. */
    public boolean beginNativeSourceDrag(final short javaSlot, final int quantity) {
        final var inventory = this.user.get(InventoryTracker.class);
        final var requests = this.user.get(InventoryRequestTracker.class);
        if (!this.incrementalDragEnabled() || this.nativeDrag != null || this.quickCraftState != null
                || requests.hasPending() || requests.isPredictingClick() || requests.isRecovering()
                || requests.isWaitingForInventoryOpen() || requests.isWaitingForDragClose()
                || inventory.getContainerServerbound(this.javaContainerId()) != this
                || !inventory.getHudContainer().getItem(0).isEmpty()) {
            return false;
        }
        final var source = javaSlot < 0 ? null : this.resolveJavaSlot(inventory, javaSlot);
        final var context = new ClickContext(this, 0, inventory, requests);
        if (source == null || !this.isOrdinaryItemSlot(context, source)) {
            return false;
        }
        final var item = source.container().getItem(source.bedrockSlot());
        if (item.isEmpty() || item.netId() == null || item.netId() <= 0
                || quantity <= 0 || quantity > item.amount()
                || !source.container().canTakeItem(source.bedrockSlot(), quantity)
                || this.user.get(ItemRewriter.class).isBundle(item)) {
            return false;
        }
        this.nativeDrag = new NativeDrag(0, item.copy(), inventory.currentContainerGeneration(), source, quantity, false);
        return true;
    }

    private boolean handleNativeDrag(final int revision, final short javaSlot, final byte button) {
        final int mode = button >> 2;
        final int phase = button & 3;
        final var inventory = this.user.get(InventoryTracker.class);
        final var requests = this.user.get(InventoryRequestTracker.class);
        if (phase == 0) {
            this.cancelQuickCraft();
            final var cursor = inventory.getHudContainer().getItem(0);
            if (cursor.isEmpty() || cursor.netId() == null || cursor.netId() <= 0
                    || inventory.getContainerServerbound(this.javaContainerId()) != this) {
                return false;
            }
            this.nativeDrag = new NativeDrag(mode, cursor.copy(), inventory.currentContainerGeneration(),
                    new SlotRef(inventory.getHudContainer(), 0), cursor.amount(), true);
            inventory.setCursorItemDrag(true);
            return true;
        }
        final var drag = this.nativeDrag;
        if (drag == null || drag.mode != mode || !this.incrementalDragEnabled()
                || inventory.getContainerServerbound(this.javaContainerId()) != this
                || inventory.currentContainerGeneration() != drag.generation) {
            this.cancelQuickCraft();
            return false;
        }
        if (phase == 2) {
            this.cancelQuickCraft();
            return true;
        }
        if (phase != 1 || requests.hasPending() || requests.isRecovering() || requests.isWaitingForInventoryOpen()) {
            return false;
        }
        final var destination = javaSlot < 0 ? null : this.resolveJavaSlot(inventory, javaSlot);
        if (destination == null || destination.equals(drag.source) || drag.destinations.containsKey(destination)) {
            return true;
        }
        final var context = new ClickContext(this, 0, inventory, requests);
        final var cursorSlot = new SlotRef(inventory.getHudContainer(), 0);
        if (!this.matchesDragItem(drag.source, drag.expectedSource)
                || !drag.cursorSource && !cursorSlot.container().getItem(0).isEmpty()) {
            this.cancelQuickCraft();
            return false;
        }
        for (final var entry : drag.destinations.entrySet()) {
            if (!this.matchesDragItem(entry.getKey(), entry.getValue().expected)) {
                this.cancelQuickCraft();
                return false;
            }
        }
        if (drag.destinations.size() >= drag.item.amount() || !this.canDistributeTo(context, destination, drag.item)) {
            return true;
        }
        final var allocations = new LinkedHashMap<>(drag.destinations);
        allocations.put(destination, new DragAllocation(destination.container().getItem(destination.bedrockSlot()).amount(), 0,
                destination.container().getItem(destination.bedrockSlot()).copy()));
        final int share = quickCraftAmount(drag.item.amount(), allocations.size(), drag.mode);
        final var changes = new LinkedHashMap<SlotRef, Integer>();
        final var returns = new ArrayList<DragTransfer>();
        final var placements = new ArrayList<DragTransfer>();
        for (final var entry : allocations.entrySet()) {
            final var slot = entry.getKey();
            final var allocation = entry.getValue();
            final int count = Math.min(share, slot.container().maxStackSize(slot.bedrockSlot(), drag.item) - allocation.base);
            if (count < 0) {
                this.cancelQuickCraft();
                return false;
            }
            final int delta = count - allocation.placed;
            if (delta < 0) {
                if (!slot.container().canTakeItem(slot.bedrockSlot(), -delta)
                        || drag.cursorSource && !cursorSlot.container().canPlaceItem(0, drag.item, -delta)) {
                    return false;
                }
                returns.add(new DragTransfer(slot, drag.source, -delta));
            } else if (delta > 0) {
                if (!slot.container().canPlaceItem(slot.bedrockSlot(), drag.item, delta)) {
                    return false;
                }
                placements.add(new DragTransfer(drag.source, slot, delta));
            }
            changes.put(slot, count);
        }
        final List<DragTransfer> transfers;
        if (drag.cursorSource) {
            returns.addAll(placements);
            transfers = returns;
        } else {
            // Native source distribution redistributes prior contributions directly. Only the
            // unallocated part of the selected budget can come from the retained source.
            transfers = sourceDragTransfers(drag, returns, placements);
            for (final var transfer : transfers) {
                if (!transfer.source.container().canTakeItem(transfer.source.bedrockSlot(), transfer.count)
                        || !transfer.destination.container().canPlaceItem(transfer.destination.bedrockSlot(), drag.item, transfer.count)) {
                    return false;
                }
            }
        }
        if (transfers.isEmpty()) {
            return true;
        }
        // Validate identities before prediction, including destinations which may be used later.
        for (final var transfer : transfers) {
            for (final var slot : List.of(transfer.source, transfer.destination)) {
                final var item = slot.container().getItem(slot.bedrockSlot());
                if (!item.isEmpty() && (item.netId() == null || item.netId() <= 0)) {
                    return false;
                }
            }
        }
        final var batch = new ArrayList<InventoryRequestStorage>();
        requests.setPredictingClick(true);
        try {
            for (final var transfer : transfers) {
                final var before = new ClickContext(this, 0, inventory, requests);
                before.snapshot(this);
                if (transfer.source.container() != cursorSlot.container()) {
                    before.snapshot(transfer.source.container());
                }
                if (transfer.destination.container() != cursorSlot.container()) {
                    before.snapshot(transfer.destination.container());
                }
                final var source = transfer.source.container().getItem(transfer.source.bedrockSlot());
                final var target = transfer.destination.container().getItem(transfer.destination.bedrockSlot());
                final int id = requests.nextRequestId();
                final var from = transfer.source.container().requestSlotInfo(transfer.source.bedrockSlot(), source.netId());
                final var to = transfer.destination.container().requestSlotInfo(transfer.destination.bedrockSlot(), target.isEmpty() ? 0 : target.netId());
                final ItemStackRequestAction action = transfer.destination.equals(cursorSlot)
                        ? new ItemStackRequestAction.TakeAction(transfer.count, from, to)
                        : new ItemStackRequestAction.PlaceAction(transfer.count, from, to);
                final var remaining = this.itemAfterRemovingAmount(source, transfer.count);
                if (!remaining.isEmpty()) {
                    remaining.setNetId(id);
                }
                final var placed = target.isEmpty() ? source.copy() : target.copy();
                placed.setAmount(target.amount() + transfer.count);
                placed.setNetId(id);
                transfer.source.container().setItem(transfer.source.bedrockSlot(), remaining);
                transfer.destination.container().setItem(transfer.destination.bedrockSlot(), placed);
                final var storage = new InventoryRequestStorage(new ItemStackRequestInfo(id, List.of(action), List.of(), TextProcessingEventOrigin.unknown),
                        revision, before.prevCursorContainer, before.prevContainers);
                storage.capturePrediction(inventory);
                batch.add(storage);
            }
        } finally {
            requests.setPredictingClick(false);
        }
        requests.sendTransferBatch(batch);
        if (this.nativeDrag == drag) {
            drag.retain(allocations, changes, drag.source.container().getItem(drag.source.bedrockSlot()));
        }
        PacketFactory.sendJavaContainerSetContent(this.user, this);
        PacketFactory.sendJavaContainerSetContent(this.user, inventory.getInventoryContainer());
        return true;
    }

    private static List<DragTransfer> sourceDragTransfers(final NativeDrag drag, final List<DragTransfer> excess,
                                                          final List<DragTransfer> placements) {
        final var transfers = new ArrayList<DragTransfer>();
        final int[] remaining = excess.stream().mapToInt(DragTransfer::count).toArray();
        int index = 0;
        int available = drag.item.amount() - drag.destinations.values().stream().mapToInt(DragAllocation::placed).sum();
        for (final var placement : placements) {
            int needed = placement.count;
            while (needed > 0 && index < excess.size()) {
                final int count = Math.min(needed, remaining[index]);
                if (count > 0) {
                    transfers.add(new DragTransfer(excess.get(index).source, placement.destination, count));
                    remaining[index] -= count;
                    needed -= count;
                }
                if (remaining[index] == 0) {
                    index++;
                }
            }
            if (needed > available) {
                throw new IllegalStateException("Native drag exceeds its retained source budget");
            }
            if (needed > 0) {
                transfers.add(new DragTransfer(drag.source, placement.destination, needed));
                available -= needed;
            }
        }
        for (; index < excess.size(); index++) {
            if (remaining[index] > 0) {
                transfers.add(new DragTransfer(excess.get(index).source, drag.source, remaining[index]));
            }
        }
        return transfers;
    }

    private boolean matchesDragItem(final SlotRef slot, final BedrockItem expected) {
        final var item = slot.container().getItem(slot.bedrockSlot());
        if (expected.isEmpty()) {
            return item.isEmpty();
        }
        // Server acknowledgements renew network IDs without replacing the held item.
        // Merge admission cannot identify snapshots: unstackable items reject even themselves.
        final BedrockItem snapshot = expected.copy();
        snapshot.setNetId(item.netId());
        snapshot.setWasPickedUp(item.wasPickedUp());
        return item.equals(snapshot);
    }

    private boolean handleQuickCraftPhase(final short javaSlot, final byte button) {
        final int mode = button >> 2;
        final int phase = button & 3;
        if (mode != 0 && mode != 1) {
            this.cancelQuickCraft();
            return false;
        }
        if (phase == 0) {
            this.cancelQuickCraft();
            final BedrockItem cursor = this.user.get(InventoryTracker.class).getHudContainer().getItem(0);
            this.quickCraftState = cursor.isEmpty() ? null : new QuickCraftState(mode);
            if (this.quickCraftState != null) {
                this.user.get(InventoryTracker.class).setCursorItemDrag(true);
            }
            return this.quickCraftState != null;
        }
        if (phase == 1 && this.quickCraftState != null && this.quickCraftState.mode == mode) {
            if (javaSlot >= 0) {
                this.quickCraftState.javaSlots.add(javaSlot);
            }
            return true;
        }
        return false;
    }

    private List<ItemStackRequestAction> handleQuickCraftClick(
            final ClickContext clickContext, final byte button) {
        final QuickCraftState state = this.quickCraftState;
        if (state == null || (button & 3) != 2 || (button >> 2) != state.mode) {
            return List.of();
        }

        final Container cursorContainer = clickContext.inventoryTracker.getHudContainer();
        BedrockItem cursor = cursorContainer.getItem(0);
        if (cursor.isEmpty() || cursor.netId() == null) {
            return List.of();
        }
        final List<SlotRef> destinations = new ArrayList<>();
        short singleJavaSlot = -1;
        for (final short javaSlot : state.javaSlots) {
            final SlotRef destination = this.resolveJavaSlot(clickContext.inventoryTracker, javaSlot);
            if (destination != null && this.canDistributeTo(clickContext, destination, cursor)) {
                destinations.add(destination);
                singleJavaSlot = javaSlot;
            }
        }
        if (destinations.isEmpty()) {
            return List.of();
        }
        if (destinations.size() == 1) {
            return this.handlePickupClick(clickContext, singleJavaSlot, (byte) state.mode);
        }

        final int amountPerSlot = quickCraftAmount(cursor.amount(), destinations.size(), state.mode);
        if (amountPerSlot == 0) {
            return List.of();
        }
        final List<ItemStackRequestAction> actions = new ArrayList<>(destinations.size());
        for (final SlotRef destination : destinations) {
            final Container container = destination.container();
            final int slot = destination.bedrockSlot();
            final BedrockItem existing = container.getItem(slot);
            final int capacity = container.maxStackSize(slot, cursor) - existing.amount();
            final int amount = Math.min(Math.min(amountPerSlot, capacity), cursor.amount());
            if (amount <= 0 || !container.canPlaceItem(slot, cursor, amount)) {
                continue;
            }

            clickContext.snapshot(container);
            actions.add(new ItemStackRequestAction.PlaceAction(
                    amount,
                    cursorContainer.requestSlotInfo(0, cursor.netId()),
                    container.requestSlotInfo(slot, existing.isEmpty() ? 0 : existing.netId())));
            final BedrockItem placed = existing.isEmpty() ? cursor.copy() : existing.copy();
            placed.setAmount(existing.amount() + amount);
            container.setItem(slot, placed);
            cursor = this.itemAfterRemovingAmount(cursor, amount);
            cursorContainer.setItem(0, cursor);
            if (cursor.isEmpty()) {
                break;
            }
        }
        return actions;
    }

    private List<ItemStackRequestAction> handlePickupAllClick(
            final ClickContext clickContext, final short javaSlot) {
        final Container cursorContainer = clickContext.inventoryTracker.getHudContainer();
        BedrockItem cursor = cursorContainer.getItem(0);
        if (cursor.isEmpty() || cursor.netId() == null || javaSlot < 0) {
            return List.of();
        }

        final List<ItemStackRequestAction> actions = new ArrayList<>();
        final int visibleSlots = this instanceof InventoryContainer ? 46 : this.javaSize() + 36;
        for (int offset = 0; offset < visibleSlots; offset++) {
            final short candidateSlot = (short) ((javaSlot + offset) % visibleSlots);
            final SlotRef source = this.resolveJavaSlot(clickContext.inventoryTracker, candidateSlot);
            if (source == null || !this.canCollectFrom(clickContext, source, cursor)) {
                continue;
            }
            final Container container = source.container();
            final int slot = source.bedrockSlot();
            final BedrockItem item = container.getItem(slot);
            if (item.netId() == null) {
                continue;
            }
            final int amount = Math.min(item.amount(),
                    this.user.get(ItemRewriter.class).maxStackSize(cursor) - cursor.amount());
            if (amount <= 0) {
                break;
            }

            if (!container.canTakeItem(slot, amount)) {
                continue;
            }
            clickContext.snapshot(container);
            actions.add(new ItemStackRequestAction.TakeAction(
                    amount,
                    container.requestSlotInfo(slot, item.netId()),
                    cursorContainer.requestSlotInfo(0, cursor.netId())));
            container.setItem(slot, this.itemAfterRemovingAmount(item, amount));
            final BedrockItem collected = cursor.copy();
            collected.setAmount(cursor.amount() + amount);
            cursorContainer.setItem(0, collected);
            cursor = collected;
        }
        return actions;
    }

    private boolean canDistributeTo(
            final ClickContext clickContext, final SlotRef destination, final BedrockItem cursor) {
        final Container container = destination.container();
        if (container != clickContext.inventoryTracker.getArmorContainer()
                && !this.isOrdinaryItemSlot(clickContext, destination)) {
            return false;
        }
        final BedrockItem item = container.getItem(destination.bedrockSlot());
        if (!item.isEmpty() && item.netId() == null) {
            return false;
        }
        return container.canPlaceItem(destination.bedrockSlot(), cursor, 1)
                && (item.isEmpty() || this.user.get(ItemRewriter.class).canMerge(cursor, item))
                && item.amount() < container.maxStackSize(destination.bedrockSlot(), cursor);
    }

    private boolean canCollectFrom(
            final ClickContext clickContext, final SlotRef source, final BedrockItem cursor) {
        if (!this.isOrdinaryItemSlot(clickContext, source)) {
            return false;
        }
        final BedrockItem item = source.container().getItem(source.bedrockSlot());
        return !item.isEmpty() && this.user.get(ItemRewriter.class).canMerge(item, cursor);
    }

    private boolean isOrdinaryItemSlot(
            final ClickContext clickContext, final SlotRef slot) {
        final Container container = slot.container();
        if (container == clickContext.inventoryTracker.getArmorContainer()
                || container == clickContext.inventoryTracker.getOffhandContainer()) {
            return false;
        }
        try {
            final String name = container.getFullContainerName(slot.bedrockSlot()).name().name();
            return !name.contains("Output") && !name.contains("Result")
                    && container.getFullContainerName(slot.bedrockSlot()).name()
                            != ContainerEnumName.HorseEquipContainer;
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    static int quickCraftAmount(final int cursorAmount, final int destinations, final int mode) {
        if (cursorAmount <= 0 || destinations <= 0) {
            return 0;
        }
        return mode == 1 ? 1 : cursorAmount / destinations;
    }

    private ItemStackRequestAction dropCursorItem(
            final InventoryTracker inventoryTracker, final byte button) {
        final BedrockItem cursorItem = inventoryTracker.getHudContainer().getItem(0);
        if (cursorItem.isEmpty()) {
            return null;
        }

        return this.dropItem(inventoryTracker.getHudContainer(), 0, button == 0 ? cursorItem.amount() : 1);
    }

    protected ItemStackRequestAction dropItem(
            final Container container, final int bedrockSlot, final int amountToDrop) {
        if (amountToDrop <= 0 || !container.canDiscardItem(bedrockSlot, amountToDrop)) {
            return null;
        }
        final BedrockItem item = container.getItem(bedrockSlot);

        final BedrockItem finalContainerItem = this.itemAfterRemovingAmount(item, amountToDrop);
        container.setItem(bedrockSlot, finalContainerItem);

        return new ItemStackRequestAction.DropAction(
                amountToDrop,
                container.requestSlotInfo(bedrockSlot, item.netId()),
                false);
    }

    private List<ItemStackRequestAction> singletonAction(final ItemStackRequestAction action) {
        return action == null ? List.of() : List.of(action);
    }

    protected List<QuickMoveRange> quickMoveRanges(final short javaSlot, final SlotRef source) {
        final InventoryTracker inventoryTracker = this.user.get(InventoryTracker.class);
        final InventoryContainer inventory = inventoryTracker.getInventoryContainer();
        if (this instanceof InventoryContainer) {
            final List<QuickMoveRange> ranges = new ArrayList<>();
            if (javaSlot >= 9 && javaSlot < 45) {
                ranges.add(new QuickMoveRange(inventoryTracker.getArmorContainer(), 5, 9, false));
                ranges.add(new QuickMoveRange(inventoryTracker.getOffhandContainer(), 45, 46, false));
            }

            if (javaSlot >= 9 && javaSlot < 36) {
                ranges.add(new QuickMoveRange(inventory, 36, 45, false));
            } else if (javaSlot >= 36 && javaSlot < 45) {
                ranges.add(new QuickMoveRange(inventory, 9, 36, false));
            } else {
                ranges.add(new QuickMoveRange(inventory, 9, 45, false));
            }
            return ranges;
        }

        if (source.container() != inventory
                && source.container() != inventoryTracker.getArmorContainer()
                && source.container() != inventoryTracker.getOffhandContainer()) {
            return List.of(
                    new QuickMoveRange(inventory, 0, 9, true),
                    new QuickMoveRange(inventory, 9, inventory.size(), true));
        }

        return switch (this.type) {
            case FURNACE, BLAST_FURNACE, SMOKER -> {
                final BedrockItem item = source.container().getItem(source.bedrockSlot());
                final String identifier = this.user.get(ItemRewriter.class)
                        .itemIdentifier(item);
                final Set<String> tags = BedrockProtocol.MAPPINGS.getBedrockItemTags()
                        .getOrDefault(identifier, Set.of());
                if (isKnownFurnaceFuel(identifier, tags)) {
                    yield List.of(new QuickMoveRange(this, 1, 2, false));
                }
                yield List.of(new QuickMoveRange(this, 0, 1, false),
                        new QuickMoveRange(this, 1, 2, false));
            }
            case BREWING_STAND -> List.of(new QuickMoveRange(this, 3, 4, false));
            case BEACON -> List.of(new QuickMoveRange(this, 0, 1, false));
            case ANVIL -> List.of(new QuickMoveRange(this, 0, 2, false));
            case ENCHANTMENT -> List.of(new QuickMoveRange(this, 0, 2, false));
            case SMITHING_TABLE -> List.of(new QuickMoveRange(this, 0, 3, false));
            case STONECUTTER -> List.of(new QuickMoveRange(this, 0, 1, false));
            case LOOM -> List.of(new QuickMoveRange(this, 0, 3, false));
            case CARTOGRAPHY -> List.of(new QuickMoveRange(this, 0, 2, false));
            case WORKBENCH -> List.of(new QuickMoveRange(this, 1, 10, false));
            case GRINDSTONE -> List.of(new QuickMoveRange(this, 0, 2, false));
            case CRAFTER -> List.of(new QuickMoveRange(this, 0, 9, false));
            default -> List.of(new QuickMoveRange(this, 0, this.javaSize(), false));
        };
    }

    private static List<QuickMoveDestination> quickMoveDestinations(final List<QuickMoveRange> ranges) {
        final List<QuickMoveDestination> destinations = new ArrayList<>();
        QuickMoveDestination current = null;
        for (final QuickMoveRange range : ranges) {
            final int start = range.backwards() ? range.endJavaSlot() - 1 : range.startJavaSlot();
            final int end = range.backwards() ? range.startJavaSlot() - 1 : range.endJavaSlot();
            final int step = range.backwards() ? -1 : 1;
            for (int javaSlot = start; javaSlot != end; javaSlot += step) {
                final Container container = range.container();
                final int slot = container.bedrockSlot(javaSlot);
                if (container.itemIndex(slot) < 0 || container.itemIndex(slot) >= container.size()) {
                    continue;
                }
                final FullContainerName name = container.getFullContainerName(slot);
                if (current == null || current.container() != container || !current.name().equals(name)) {
                    current = new QuickMoveDestination(container, name, new ArrayList<>());
                    destinations.add(current);
                }
                current.slots().add(slot);
            }
        }
        return destinations;
    }

    private boolean isFurnace() {
        return this.type == ContainerType.FURNACE
                || this.type == ContainerType.BLAST_FURNACE
                || this.type == ContainerType.SMOKER;
    }

    private static boolean isKnownFurnaceFuel(final String identifier, final Set<String> tags) {
        return FURNACE_FUEL_ITEMS.contains(identifier)
                || tags.stream().anyMatch(FURNACE_FUEL_TAGS::contains);
    }

    SlotRef resolveJavaSlot(final InventoryTracker inventoryTracker, final short javaSlot) {
        if (javaSlot < 0) {
            return null;
        }

        final Container container = this;

        if (!(container instanceof InventoryContainer)
                && javaSlot >= container.javaSize()) {
            final Container inventoryContainer = inventoryTracker.getInventoryContainer();
            final int invSlot =
                    inventoryContainer.bedrockSlot(javaSlot - container.javaSize() + 9);
            if (invSlot < 0 || invSlot >= inventoryContainer.getItems().length) {
                return null;
            }
            return new SlotRef(inventoryContainer, invSlot);
        }

        if (container instanceof InventoryContainer) {
            if (javaSlot >= 0 && javaSlot < 5) {
                final Container hudContainer = inventoryTracker.getHudContainer();
                return new SlotRef(hudContainer, hudContainer.bedrockSlot(javaSlot));
            } else if (javaSlot >= 5 && javaSlot < 9) {
                final Container armorContainer = inventoryTracker.getArmorContainer();
                return new SlotRef(armorContainer, armorContainer.bedrockSlot(javaSlot));
            } else if (javaSlot == 45) {
                final Container offhandContainer = inventoryTracker.getOffhandContainer();
                return new SlotRef(offhandContainer, offhandContainer.bedrockSlot(javaSlot));
            }
        }

        final int bedrockSlot = container.bedrockSlot(javaSlot);
        final int itemIndex = container.itemIndex(bedrockSlot);
        return itemIndex >= 0 && itemIndex < container.size()
                ? new SlotRef(container, bedrockSlot) : null;
    }

    private BedrockItem copyStackWithAmount(final BedrockItem item, final int amount) {
        final BedrockItem copy = item.copy();
        copy.setAmount(amount);
        return copy;
    }

    protected BedrockItem itemAfterRemovingAmount(
            final BedrockItem item, final int amountToRemove) {
        if (amountToRemove >= item.amount()) {
            return BedrockItem.empty();
        }

        final BedrockItem copy = item.copy();
        copy.setAmount(item.amount() - amountToRemove);
        return copy;
    }

    public void selectBundleItem(final short javaSlot, final int selectedItem) {
        final SlotRef slot = this.resolveJavaSlot(this.user.get(InventoryTracker.class), javaSlot);
        if (slot != null) {
            final BundleContainer bundle = BundleContainer.fromItem(this.user, slot.container().getItem(slot.bedrockSlot()));
            if (bundle != null) {
                bundle.toggleSelectedItem(selectedItem);
            }
        }
    }

    public boolean handleButtonClick(final int button) {
        return false;
    }

    public void clearItems() {
        for (int i = 0; i < this.items.length; i++) {
            this.items[i] = BedrockItem.empty();
        }
    }

    public Item getJavaItem(final int slot) {
        return this.user.get(ItemRewriter.class).javaItem(this.getItem(slot));
    }

    public Item[] getJavaItems() {
        return this.user.get(ItemRewriter.class).javaItems(this.itemsInJavaOrder(this.items));
    }

    protected BedrockItem[] itemsInJavaOrder(final BedrockItem[] items) {
        return items;
    }

    protected int maxStackSize(final int slot, final BedrockItem item) {
        return this.user.get(ItemRewriter.class).maxStackSize(item);
    }

    public boolean canPlaceItem(final int slot, final BedrockItem item, final int amount) {
        if (amount < 0 || amount > item.amount() || this.itemIndex(slot) < 0 || this.itemIndex(slot) >= this.size()) {
            return false;
        }
        if (item.isEmpty()) {
            return true;
        }
        return switch (this.getFullContainerName(slot).name()) {
            case ArmorContainer, CombinedHotbarAndInventoryContainer, HotbarContainer, InventoryContainer,
                    OffhandContainer, CursorContainer, CreatedOutputContainer -> true;
            default -> item.itemLockMode() == 0;
        };
    }

    /** Native Drop, Destroy and explicit Consume admission, after transfer-source permission. */
    public boolean canDiscardItem(final int slot, final int amount) {
        return this.canTakeItem(slot, amount) && this.getItem(slot).itemLockMode() == 0;
    }

    public boolean canTakeItem(final int slot, final int amount) {
        final int index = this.itemIndex(slot);
        if (index < 0 || index >= this.size()) {
            return false;
        }
        final BedrockItem item = this.getItem(slot);
        if (item.isEmpty() || item.amount() < amount) {
            return false;
        }
        final int requestSlot = this.requestSlot(slot);
        return switch (this.getFullContainerName(slot).name()) {
            case HotbarContainer -> requestSlot < 9 && item.itemLockMode() != 1;
            case InventoryContainer -> requestSlot >= 9 && item.itemLockMode() != 1;
            case CombinedHotbarAndInventoryContainer -> item.itemLockMode() != 1;
            case OffhandContainer -> requestSlot == 1 && item.itemLockMode() != 1;
            case CursorContainer -> requestSlot == 0;
            default -> true;
        };
    }

    public BedrockItem getItem(final int slot) {
        return this.items[this.itemIndex(slot)];
    }

    protected int itemIndex(final int slot) {
        return slot;
    }

    public BedrockItem[] getItems() {
        return Arrays.copyOf(this.items, this.items.length);
    }

    /**
     * Returns a Bedrock slot that addresses each stored item, in storage order, or -1 for an unaddressed index.
     * Menus store named slots such as 16, 17 and 50 at indexes 0 to 2, so a snapshot comparison cannot use the
     * storage index as a slot.
     */
    public int[] storageSlots() {
        final int[] slots = new int[this.items.length];
        Arrays.fill(slots, -1);
        // Item stack requests address a slot with one byte. Larger containers store every slot at its own index.
        for (int slot = 0; slot < Math.max(this.items.length, 256); slot++) {
            final int index = this.itemIndex(slot);
            if (index >= 0 && index < slots.length && slots[index] < 0 && this.namesSlot(slot)) {
                slots[index] = slot;
            }
        }
        return slots;
    }

    /**
     * Some menus also map unnamed numbers onto their storage: the crafting table reads Java slots 1 to 9 as its
     * grid. Only a slot with a container name is a Bedrock slot that responses and updates can report.
     */
    private boolean namesSlot(final int slot) {
        try {
            this.getFullContainerName(slot);
            return true;
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Keeps a server-assigned stack identity when an authoritative update repeats the same stack
     * without one. Some servers follow a crafting response with a slot update that omits the
     * network ID the response just assigned. Any other change takes the update as sent.
     */
    public void retainStackIdentity(final int slot, final BedrockItem incoming) {
        this.retainIdentityAt(this.itemIndex(slot), incoming);
    }

    public void retainStackIdentities(final BedrockItem[] incoming) {
        if (incoming.length == this.items.length) {
            for (int index = 0; index < incoming.length; index++) {
                this.retainIdentityAt(index, incoming[index]);
            }
        }
    }

    private void retainIdentityAt(final int itemIndex, final BedrockItem incoming) {
        if (incoming.isEmpty() || incoming.netId() != null || itemIndex < 0 || itemIndex >= this.items.length) {
            return;
        }
        final BedrockItem current = this.items[itemIndex];
        if (current.netId() == null || current.netId() <= 0) {
            return;
        }
        final BedrockItem anonymous = current.copy();
        anonymous.setNetId(null);
        if (anonymous.equals(incoming)) {
            incoming.setNetId(current.netId());
        }
    }

    public boolean setItem(final int slot, final BedrockItem item) {
        final int itemIndex = this.itemIndex(slot);
        if (itemIndex < 0 || itemIndex >= this.items.length) {
            ViaBedrock.getPlatform()
                    .getLogger()
                    .log(
                            Level.WARNING,
                            "Tried to set item for "
                                    + this.type
                                    + ", but slot was out of bounds ("
                                    + slot
                                    + ")");
            return false;
        }

        final BedrockItem oldItem = this.items[itemIndex];
        this.items[itemIndex] = item;
        this.onSlotChanged(itemIndex, oldItem, item);
        return true;
    }

    public boolean setItems(final BedrockItem[] items) {
        if (items.length != this.items.length) {
            ViaBedrock.getPlatform()
                    .getLogger()
                    .log(
                            Level.WARNING,
                            "Tried to set items for "
                                    + this.type
                                    + ", but items array length was not correct ("
                                    + items.length
                                    + " != "
                                    + this.items.length
                                    + ")");
            return false;
        }

        final BedrockItem[] previous = this.getItems();
        System.arraycopy(items, 0, this.items, 0, items.length);
        for (int i = 0; i < items.length; i++) {
            if (!previous[i].equals(items[i])) {
                this.onSlotChanged(i, previous[i], items[i]);
            }
        }
        return true;
    }

    public FullContainerName getFullContainerName(final int slot) {
        return new FullContainerName(ContainerEnumName.LevelEntityContainer, null);
    }

    public ItemStackRequestSlotInfo requestSlotInfo(final int slot, final int stackNetworkId) {
        return new ItemStackRequestSlotInfo(this.getFullContainerName(slot),
                (byte) this.requestSlot(slot), stackNetworkId);
    }

    public int requestSlot(final int slot) {
        return slot;
    }

    public int slotFromRequest(final int slot) {
        return slot;
    }

    public boolean ownsBedrockSlot(final FullContainerName name, final int slot) {
        try {
            return name.equals(this.getFullContainerName(slot))
                    && this.javaSlot(slot) >= 0
                    && this.javaSlot(slot) < this.javaSize();
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    public int bedrockSlot(final int javaSlot) {
        return javaSlot;
    }

    public Container copy() {
        final BedrockItem[] itemsCopy =
                Arrays.stream(this.items).map(BedrockItem::copy).toArray(BedrockItem[]::new);
        final Container snapshot =
                new Container(
                        this.user,
                        this.containerId,
                        this.type,
                        this.title,
                        this.position,
                        itemsCopy,
                        this.validBlockTags) {
                    @Override
                    protected int itemIndex(final int slot) {
                        return Container.this.itemIndex(slot);
                    }

                    @Override
                    public int javaSize() {
                        return Container.this.javaSize();
                    }

                    @Override
                    public int javaSlot(final int slot) {
                        return Container.this.javaSlot(slot);
                    }

                    @Override
                    public int bedrockSlot(final int slot) {
                        return Container.this.bedrockSlot(slot);
                    }

                    @Override
                    public int requestSlot(final int slot) {
                        return Container.this.requestSlot(slot);
                    }

                    @Override
                    public int slotFromRequest(final int slot) {
                        return Container.this.slotFromRequest(slot);
                    }

                    @Override
                    protected BedrockItem[] itemsInJavaOrder(final BedrockItem[] items) {
                        return Container.this.itemsInJavaOrder(items);
                    }

                    @Override
                    public FullContainerName getFullContainerName(final int slot) {
                        return Container.this.getFullContainerName(slot);
                    }
                };
        snapshot.serverRevision = this.serverRevision;
        snapshot.data.putAll(this.data);
        snapshot.serverDataRevision = this.serverDataRevision;
        snapshot.blockBinding = this.blockBinding;
        return snapshot;
    }

    public void markServerUpdate() {
        this.serverRevision++;
    }

    public long serverRevision() {
        return this.serverRevision;
    }

    public boolean setData(final int id, final int value) {
        final Integer previous = this.data.put(id, value);
        if (previous != null && previous == value) {
            return false;
        }
        this.serverDataRevision++;
        return true;
    }

    public Integer getData(final int id) {
        return this.data.get(id);
    }

    public Map<Integer, Integer> getData() {
        return Map.copyOf(this.data);
    }

    public long serverDataRevision() {
        return this.serverDataRevision;
    }

    public short translateContainerData(final int containerData) {
        return -1;
    }

    public int javaSlot(final int slot) {
        return slot;
    }

    public byte javaContainerId() {
        return this.containerId();
    }

    public int size() {
        return this.items.length;
    }

    public int javaSize() {
        return this.size();
    }

    public byte containerId() {
        return this.containerId;
    }

    public ContainerType type() {
        return this.type;
    }

    public TextComponent title() {
        return this.title;
    }

    public BlockPosition position() {
        return this.position;
    }

    public void resolveBlockBinding() {
        if (this.blockBinding != BlockBinding.UNRESOLVED) {
            return;
        }
        final ChunkTracker chunks = this.user.get(ChunkTracker.class);
        final BedrockChunkSection section = chunks.getChunkSection(this.position);
        if (section == null || section.hasPendingBlockUpdates()) {
            return;
        }
        final String tag = this.user.get(BlockStateRewriter.class)
                .tag(chunks.getBlockState(this.position));
        this.blockBinding = this.isValidBlockTag(tag) ? BlockBinding.BLOCK : BlockBinding.SERVER;
    }

    public boolean isBlockBound() {
        return this.blockBinding == BlockBinding.BLOCK;
    }

    public BlockBinding blockBinding() {
        return this.blockBinding;
    }

    public boolean isValidBlockTag(final String tag) {
        if (tag == null) {
            return false;
        } else {
            return this.validBlockTags.contains(tag);
        }
    }

    protected void onSlotChanged(
            final int slot, final BedrockItem oldItem, final BedrockItem newItem) { }

    public enum BlockBinding {
        UNRESOLVED,
        BLOCK,
        SERVER
    }

    private static final class ClickContext {
        private Container container;
        private int bedrockSlot;
        private final InventoryTracker inventoryTracker;
        private final InventoryRequestTracker inventoryRequestTracker;
        private final List<Container> prevContainers = new ArrayList<>();
        private final Set<Container> snapshottedContainers = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Container prevCursorContainer;

        private ClickContext(
                final Container container,
                final int bedrockSlot,
                final InventoryTracker inventoryTracker,
                final InventoryRequestTracker inventoryRequestTracker) {
            this.container = container;
            this.bedrockSlot = bedrockSlot;
            this.inventoryTracker = inventoryTracker;
            this.inventoryRequestTracker = inventoryRequestTracker;
            this.prevCursorContainer = inventoryTracker.getHudContainer().copy();
        }

        private void snapshot(final Container container) {
            if (this.snapshottedContainers.add(container)) {
                this.prevContainers.add(container.copy());
            }
        }
    }

    protected record SlotRef(Container container, int bedrockSlot) { }

    protected record QuickMoveRange(
            Container container, int startJavaSlot, int endJavaSlot, boolean backwards) {
        public QuickMoveRange { }
    }

    private record QuickMoveDestination(Container container, FullContainerName name, List<Integer> slots) { }

    private static final class QuickCraftState {
        private final int mode;
        private final Set<Short> javaSlots = new LinkedHashSet<>();

        private QuickCraftState(final int mode) {
            this.mode = mode;
        }
    }

    private record DragAllocation(int base, int placed, BedrockItem expected) { }

    private record DragTransfer(SlotRef source, SlotRef destination, int count) { }

    private static final class NativeDrag {
        private final int mode;
        private final BedrockItem item;
        private final long generation;
        private final Map<SlotRef, DragAllocation> destinations = new LinkedHashMap<>();
        private final SlotRef source;
        private final boolean cursorSource;
        private BedrockItem expectedSource;

        private NativeDrag(final int mode, final BedrockItem item, final long generation,
                           final SlotRef source, final int quantity, final boolean cursorSource) {
            this.mode = mode;
            this.expectedSource = item.copy();
            this.item = item.copy();
            this.item.setAmount(quantity);
            this.generation = generation;
            this.source = source;
            this.cursorSource = cursorSource;
        }

        private void retain(final Map<SlotRef, DragAllocation> allocations, final Map<SlotRef, Integer> changes,
                            final BedrockItem source) {
            this.destinations.clear();
            changes.forEach((slot, count) -> this.destinations.put(slot,
                    new DragAllocation(allocations.get(slot).base, count, slot.container().getItem(slot.bedrockSlot()).copy())));
            this.expectedSource = source.copy();
        }
    }

}
