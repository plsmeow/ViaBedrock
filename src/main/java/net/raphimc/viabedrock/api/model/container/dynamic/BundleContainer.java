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
package net.raphimc.viabedrock.api.model.container.dynamic;

import com.viaversion.nbt.tag.IntTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.util.Pair;

import net.raphimc.viabedrock.api.model.NativeItemStorageData;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import org.apache.commons.lang3.math.Fraction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BundleContainer extends Container {

    private final FullContainerName containerName;
    private int selectedItem = -1;

    public BundleContainer(final UserConnection user, final FullContainerName containerName) {
        super(
                user,
                (byte) ContainerID.CONTAINER_ID_REGISTRY.getValue(),
                ContainerType.NONE,
                null,
                null,
                64);
        this.containerName = containerName;
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return this.containerName;
    }

    @Override
    public Item getJavaItem(final int slot) {
        final Pair<Container, Integer> holdingContainer = this.findHoldingContainer();
        if (holdingContainer == null) {
            throw new IllegalStateException("Failed to find bundle in any container");
        }

        return holdingContainer.key().getJavaItem(holdingContainer.value());
    }

    @Override
    public Item[] getJavaItems() {
        final Pair<Container, Integer> holdingContainer = this.findHoldingContainer();
        if (holdingContainer == null) {
            throw new IllegalStateException("Failed to find bundle in any container");
        }

        return holdingContainer.key().getJavaItems();
    }

    @Override
    public boolean setItems(BedrockItem[] items) {
        if (items.length != this.size()) {
            final BedrockItem[] newItems = this.getItems();
            System.arraycopy(items, 0, newItems, 0, Math.min(items.length, newItems.length));
            items = newItems;
        }
        return super.setItems(items);
    }

    @Override
    public int javaSlot(final int slot) {
        final Pair<Container, Integer> holdingContainer = this.findHoldingContainer();
        return holdingContainer == null ? -1 : holdingContainer.key().javaSlot(holdingContainer.value());
    }

    @Override
    public byte javaContainerId() {
        final Pair<Container, Integer> holdingContainer = this.findHoldingContainer();
        if (holdingContainer == null) {
            throw new IllegalStateException("Failed to find bundle in any container");
        }

        return holdingContainer.key().javaContainerId();
    }

    public Container javaHoldingContainer() {
        final Pair<Container, Integer> holdingContainer = this.findHoldingContainer();
        return holdingContainer == null ? null : holdingContainer.key();
    }

    public Item[] getJavaBundleItems() {
        return super.getJavaItems();
    }

    @Override
    public boolean ownsBedrockSlot(final FullContainerName name, final int slot) {
        return this.containerName.equals(name) && slot >= 0 && slot < this.size();
    }

    public static BundleContainer fromItem(final UserConnection user, final BedrockItem item) {
        if (item.isEmpty()) {
            return null;
        }
        // The mapped bundle tag contains the target's vanilla bundle variants.
        if (!user.get(ItemRewriter.class).isBundle(item)) {
            return null;
        }
        final FullContainerName name = storageContainerName(item);
        return name == null ? null : user.get(InventoryTracker.class).getDynamicContainer(name);
    }

    public void toggleSelectedItem(final int index) {
        this.selectedItem = index == this.selectedItem || index < 0 || index >= this.occupiedSlots().size() ? -1 : index;
    }

    public BedrockItem selectedItem(final boolean useSelection) {
        final List<Integer> slots = this.occupiedSlots();
        if (slots.isEmpty()) {
            return BedrockItem.empty();
        }
        return this.getItem(this.selectedSlot(useSelection, slots));
    }

    public List<ItemStackRequestAction> insert(final Container source, final int sourceSlot) {
        return this.insert(source, sourceSlot, null);
    }

    public List<ItemStackRequestAction> insert(final Container source, final int sourceSlot, final BedrockItem storageItem) {
        final BedrockItem item = source.getItem(sourceSlot);
        if (item.isEmpty() || item.netId() == null) {
            return List.of();
        }
        final ItemRewriter rewriter = this.user.get(ItemRewriter.class);
        final String identifier = rewriter.itemIdentifier(item);
        if (storageItem != null && !this.containerName.equals(storageContainerName(storageItem))) {
            return List.of();
        }
        final var policy = storageItem != null ? rewriter.nativeStoragePolicy(storageItem) : null;
        if (policy != null) {
            if (!policy.accepts(item, rewriter::recipeDescriptor)
                    || !policy.allowNested() && NativeItemStorageData.containerIdentity(item) != null
                    && rewriter.getItemRegistry().storageProperties(item).complete()) {
                return List.of();
            }
        } else if (identifier == null || identifier.equals("minecraft:shulker_box") || identifier.endsWith("_shulker_box")) {
            return List.of();
        }
        final Set<FullContainerName> visited = new HashSet<>();
        visited.add(this.containerName);
        final Fraction itemWeight = this.itemWeight(item, visited);
        final Fraction weight = this.weight(new HashSet<>());
        if (itemWeight == null || weight == null || itemWeight.compareTo(Fraction.ZERO) <= 0) {
            return List.of();
        }
        final int amount = Math.min(item.amount(), Math.max(0,
                Fraction.ONE.subtract(weight).divideBy(itemWeight).intValue()));
        if (amount == 0) {
            return List.of();
        }
        final List<Integer> slots = this.occupiedSlots();
        int mergeIndex = -1;
        for (int index = slots.size() - 1; index >= 0; index--) {
            if (!this.getItem(slots.get(index)).isDifferent(item)) {
                mergeIndex = index;
                break;
            }
        }
        if (mergeIndex == -1 && slots.size() == this.size()) {
            return List.of();
        }
        // Validate the complete request before changing predicted contents.
        if (mergeIndex != -1) {
            for (int index = mergeIndex; index < slots.size(); index++) {
                if (this.getItem(slots.get(index)).netId() == null) {
                    return List.of();
                }
            }
        } else if (!slots.isEmpty() && slots.getLast() == this.size() - 1) {
            for (int index = 0; index < slots.size(); index++) {
                final int from = slots.get(index);
                if (from != index && this.getItem(from).netId() == null) {
                    return List.of();
                }
            }
        }
        final List<ItemStackRequestAction> actions = new ArrayList<>();
        final int destinationSlot;
        // Java moves a merged stack to the front of its reversed bundle contents.
        if (mergeIndex != -1) {
            for (int index = mergeIndex; index < slots.size() - 1; index++) {
                final int from = slots.get(index);
                final int to = slots.get(index + 1);
                final BedrockItem moving = this.getItem(from);
                final BedrockItem next = this.getItem(to);
                actions.add(new ItemStackRequestAction.SwapAction(this.requestSlotInfo(from, moving.netId()),
                        this.requestSlotInfo(to, next.netId())));
                this.setItem(from, next.copy());
                this.setItem(to, moving.copy());
            }
            destinationSlot = slots.getLast();
        } else if (!slots.isEmpty() && slots.getLast() == this.size() - 1) {
            // Reclaim holes only when appending would exceed the physical container.
            for (int index = 0; index < slots.size(); index++) {
                final int from = slots.get(index);
                if (from == index) {
                    continue;
                }
                final BedrockItem moving = this.getItem(from);
                actions.add(new ItemStackRequestAction.PlaceAction(moving.amount(), this.requestSlotInfo(from, moving.netId()),
                        this.requestSlotInfo(index, 0)));
                this.setItem(index, moving.copy());
                this.setItem(from, BedrockItem.empty());
            }
            destinationSlot = slots.size();
        } else {
            destinationSlot = slots.isEmpty() ? 0 : slots.getLast() + 1;
        }
        final BedrockItem previous = this.getItem(destinationSlot);
        final BedrockItem inserted = previous.isEmpty() ? item.copy() : previous.copy();
        inserted.setAmount(previous.amount() + amount);
        actions.add(new ItemStackRequestAction.PlaceAction(amount,
                source.requestSlotInfo(sourceSlot, item.netId()),
                this.requestSlotInfo(destinationSlot, previous.netId() == null ? 0 : previous.netId())));
        this.setItem(destinationSlot, inserted);
        final BedrockItem remainder = item.copy();
        remainder.setAmount(item.amount() - amount);
        source.setItem(sourceSlot, remainder.amount() == 0 ? BedrockItem.empty() : remainder);
        this.selectedItem = -1;
        return actions;
    }

    public List<ItemStackRequestAction> extract(final Container destination, final int destinationSlot,
                                                final boolean useSelection) {
        final List<Integer> slots = this.occupiedSlots();
        if (slots.isEmpty()) {
            return List.of();
        }
        final int slot = this.selectedSlot(useSelection, slots);
        final BedrockItem extracted = this.getItem(slot);
        if (extracted.isEmpty() || extracted.netId() == null || !destination.getItem(destinationSlot).isEmpty()) {
            return List.of();
        }
        for (final int next : slots) {
            if (next > slot && this.getItem(next).netId() == null) {
                return List.of();
            }
        }
        final List<ItemStackRequestAction> actions = new ArrayList<>();
        actions.add(new ItemStackRequestAction.TakeAction(extracted.amount(), this.requestSlotInfo(slot, extracted.netId()),
                destination.requestSlotInfo(destinationSlot, 0)));
        destination.setItem(destinationSlot, extracted.copy());
        this.setItem(slot, BedrockItem.empty());
        int previous = slot;
        for (final int next : slots) {
            if (next <= slot) {
                continue;
            }
            final BedrockItem moving = this.getItem(next);
            actions.add(new ItemStackRequestAction.PlaceAction(moving.amount(), this.requestSlotInfo(next, moving.netId()),
                    this.requestSlotInfo(previous, 0)));
            this.setItem(previous, moving.copy());
            this.setItem(next, BedrockItem.empty());
            previous = next;
        }
        this.selectedItem = -1;
        return actions;
    }

    private List<Integer> occupiedSlots() {
        final List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < this.size(); slot++) {
            if (!this.getItem(slot).isEmpty()) {
                slots.add(slot);
            }
        }
        return slots;
    }

    private int selectedSlot(final boolean useSelection, final List<Integer> slots) {
        final int index = useSelection && this.selectedItem >= 0 && this.selectedItem < slots.size() ? this.selectedItem : 0;
        return slots.get(slots.size() - index - 1);
    }

    private Fraction weight(final Set<FullContainerName> visited) {
        if (!visited.add(this.containerName)) {
            return null;
        }
        Fraction weight = Fraction.ZERO;
        for (final BedrockItem item : this.items) {
            if (!item.isEmpty()) {
                final Fraction itemWeight = this.itemWeight(item, visited);
                if (itemWeight == null) {
                    return null;
                }
                weight = weight.add(itemWeight.multiplyBy(Fraction.getFraction(item.amount(), 1)));
            }
        }
        visited.remove(this.containerName);
        return weight;
    }

    private Fraction itemWeight(final BedrockItem item, final Set<FullContainerName> visited) {
        final FullContainerName name = storageContainerName(item);
        if (this.user.get(ItemRewriter.class).isBundle(item) && name == null) {
            return null;
        }
        if (name != null) {
            final BundleContainer nested = fromItem(this.user, item);
            final Fraction weight = nested == null ? null : nested.weight(visited);
            return weight == null ? null : Fraction.getFraction(1, 16).add(weight);
        }
        final int stackSize = this.user.get(ItemRewriter.class).maxStackSize(item);
        return stackSize > 0 && stackSize <= 64 && 64 % stackSize == 0 ? Fraction.getFraction(1, stackSize) : null;
    }

    public static FullContainerName storageContainerName(final BedrockItem item) {
        if (item.tag() == null) {
            return null;
        }
        return item.tag().get("bundle_id") instanceof IntTag bundleIdTag
                ? new FullContainerName(ContainerEnumName.DynamicContainer, bundleIdTag.asInt())
                : null;
    }

    private Pair<Container, Integer> findHoldingContainer() {
        final InventoryTracker inventoryTracker = this.user.get(InventoryTracker.class);

        int slot = this.findBundleInContainer(inventoryTracker.getInventoryContainer());
        if (slot != -1) {
            return new Pair<>(inventoryTracker.getInventoryContainer(), slot);
        }

        slot = this.findBundleInContainer(inventoryTracker.getCurrentContainer());
        if (slot != -1) {
            return new Pair<>(inventoryTracker.getCurrentContainer(), slot);
        }

        slot = this.findBundleInContainer(inventoryTracker.getOffhandContainer());
        if (slot != -1) {
            return new Pair<>(inventoryTracker.getOffhandContainer(), slot);
        }

        slot = this.findBundleInContainer(inventoryTracker.getArmorContainer());
        if (slot != -1) {
            return new Pair<>(inventoryTracker.getArmorContainer(), slot);
        }

        slot = this.findBundleInContainer(inventoryTracker.getHudContainer());
        if (slot != -1) {
            return new Pair<>(inventoryTracker.getHudContainer(), slot);
        }

        return null;
    }

    private int findBundleInContainer(final Container container) {
        if (container == null) {
            return -1;
        }

        final InventoryTracker tracker = this.user.get(InventoryTracker.class);
        final ItemRewriter rewriter = this.user.get(ItemRewriter.class);
        final BedrockItem[] items = container.getItems();
        for (int slot = 0; slot < items.length; slot++) {
            final ArrayDeque<BedrockItem> pending = new ArrayDeque<>();
            final Set<FullContainerName> visited = new HashSet<>();
            pending.add(items[slot]);
            while (!pending.isEmpty()) {
                final BedrockItem item = pending.removeFirst();
                if (item.isEmpty() || !rewriter.isBundle(item)) {
                    continue;
                }
                final FullContainerName name = storageContainerName(item);
                if (this.containerName.equals(name)) {
                    return slot;
                }
                if (name != null && visited.add(name)) {
                    final BundleContainer nested = tracker.getDynamicContainer(name);
                    if (nested != null) {
                        for (final BedrockItem child : nested.items) {
                            if (!child.isEmpty()) {
                                pending.addLast(child);
                            }
                        }
                    }
                }
            }
        }

        return -1;
    }

}
