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

import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Waits for full item data absent from a successful crafting acknowledgment. */
final class CraftedItemSynchronization {

    private final Set<Target> targets;
    private final Set<Container> inventories;
    private final Set<Target> refreshedTargets = new HashSet<>();

    private CraftedItemSynchronization(final Set<Target> targets, final InventoryTracker inventory) {
        this.targets = new HashSet<>(targets);
        this.inventories = new HashSet<>(List.of(inventory.getInventoryContainer(),
                inventory.getHudContainer(), inventory.getArmorContainer(), inventory.getOffhandContainer()));
    }

    static CraftedItemSynchronization from(final InventoryRequestStorage request,
                                           final ItemStackResponseInfo response,
                                           final InventoryTracker inventory) {
        // Creative results already carry the complete server palette stack. Unlike recipe
        // outputs, they cannot acquire new native identity during the acknowledgment.
        if (request.requestInfo().actions().stream()
                .anyMatch(ItemStackRequestAction.CraftCreativeAction.class::isInstance)) {
            return null;
        }
        final Set<Target> targets = new HashSet<>();
        for (final ItemStackRequestAction action : request.requestInfo().actions()) {
            final ItemStackRequestSlotInfo source;
            final ItemStackRequestSlotInfo destination;
            if (action instanceof ItemStackRequestAction.TakeAction take) {
                source = take.source();
                destination = take.destination();
            } else if (action instanceof ItemStackRequestAction.PlaceAction place) {
                source = place.source();
                destination = place.destination();
            } else {
                continue;
            }
            if (source.container().name() != ContainerEnumName.CreatedOutputContainer) {
                continue;
            }
            final int requestSlot = Byte.toUnsignedInt(destination.slot());
            final Container target = inventory.getContainerFromName(destination.container(), requestSlot);
            final int slot = target == null ? -1 : request.responseSlot(target, destination.container(), requestSlot);
            if (slot < 0 || !request.acceptsResponse(inventory, target, slot)) {
                continue;
            }
            final BedrockItem acknowledged = target.getItem(slot);
            // Ordinary recipe results have complete identity already. A successful response
            // supplies their final count and network ID; a mismatch refresh is unnecessary.
            if (!acknowledged.isEmpty() && (acknowledged.tag() == null || acknowledged.tag().isEmpty())) {
                continue;
            }
            for (final var containerInfo : response.containers()) {
                for (final var slotInfo : containerInfo.slots()) {
                    final int responseSlot = Byte.toUnsignedInt(slotInfo.slot());
                    final Container container = inventory.getContainerFromName(
                            containerInfo.containerName(), responseSlot);
                    if (container == target && slotInfo.amount() != 0
                            && request.responseSlot(container, containerInfo.containerName(), responseSlot) == slot) {
                        targets.add(new Target(target, slot, slotInfo.itemNetId(),
                                Byte.toUnsignedInt(slotInfo.amount())));
                    }
                }
            }
        }
        return targets.isEmpty() ? null : new CraftedItemSynchronization(targets, inventory);
    }

    void observe(final Container container, final boolean fullContent, final int slot) {
        if (fullContent) {
            this.inventories.remove(container);
        }
        for (final Target target : this.targets) {
            if (target.container() == container && (fullContent || target.slot() == slot)) {
                if (target.matches()) {
                    this.refreshedTargets.add(target);
                } else {
                    this.refreshedTargets.remove(target);
                }
            }
        }
    }

    boolean isComplete() {
        return this.refreshedTargets.containsAll(this.targets) && this.inventories.isEmpty();
    }

    private record Target(Container container, int slot, int networkId, int amount) {

        boolean matches() {
            final BedrockItem item = this.container.getItem(this.slot);
            return !item.isEmpty() && item.netId() != null
                    && item.netId() == this.networkId && item.amount() == this.amount;
        }
    }

}
