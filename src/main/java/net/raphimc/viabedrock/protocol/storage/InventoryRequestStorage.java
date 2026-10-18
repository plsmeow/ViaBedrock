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

import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class InventoryRequestStorage {

    private final ItemStackRequestInfo requestInfo;
    private final int javaRevision;
    private final Container prevCursorContainer;
    private final List<Container> prevContainers;
    private final ResponsePolicy responsePolicy;
    private Prediction prediction;

    public InventoryRequestStorage(final ItemStackRequestInfo requestInfo, final int javaRevision,
                                   final Container prevCursorContainer, final List<Container> prevContainers) {
        this(requestInfo, javaRevision, prevCursorContainer, prevContainers, ResponsePolicy.PREDICTED_SLOTS);
    }

    public InventoryRequestStorage(final ItemStackRequestInfo requestInfo, final int javaRevision,
                                   final Container prevCursorContainer, final List<Container> prevContainers,
                                   final ResponsePolicy responsePolicy) {
        this.requestInfo = requestInfo;
        this.javaRevision = javaRevision;
        this.prevCursorContainer = prevCursorContainer;
        this.prevContainers = List.copyOf(prevContainers);
        this.responsePolicy = java.util.Objects.requireNonNull(responsePolicy, "responsePolicy");
    }

    public ItemStackRequestInfo requestInfo() {
        return this.requestInfo;
    }

    public int javaRevision() {
        return this.javaRevision;
    }

    public Container prevCursorContainer() {
        return this.prevCursorContainer;
    }

    public List<Container> prevContainers() {
        return this.prevContainers;
    }

    public boolean hasPrediction() {
        return this.prediction != null;
    }

    public void capturePrediction(final InventoryTracker tracker) {
        if (this.prediction != null) {
            throw new IllegalStateException("Inventory request prediction was already captured");
        }
        final List<ContainerPrediction> containers = new ArrayList<>(this.prevContainers.size());
        for (final Container previous : this.prevContainers) {
            Container current = resolveSnapshotContainer(tracker, previous);
            if (current == null) {
                throw new IllegalStateException("Inventory request container is no longer available");
            }
            // Open player windows share the permanent inventory, which receives named responses.
            if (current instanceof InventoryContainer) {
                current = tracker.getInventoryContainer();
            }
            containers.add(new ContainerPrediction(current, previous, current.copy()));
        }
        this.prediction = new Prediction(
                new ContainerPrediction(tracker.getHudContainer(), this.prevCursorContainer, tracker.getHudContainer().copy()),
                List.copyOf(containers), tracker.getCurrentContainer(), tracker.latestContainerGeneration());
    }

    /** Replay only this request's delta after restoring the batch's initial snapshot. */
    Set<Container> applyPrediction(final InventoryTracker tracker) {
        final Set<Container> changed = new HashSet<>();
        this.applyPrediction(tracker, this.prediction.cursor(), changed);
        for (final ContainerPrediction snapshot : this.prediction.containers()) {
            this.applyPrediction(tracker, snapshot, changed);
        }
        return changed;
    }

    private void applyPrediction(final InventoryTracker tracker, final ContainerPrediction snapshot,
                                 final Set<Container> changed) {
        final Container owner = snapshot.owner();
        if (resolveSnapshotContainer(tracker, owner) != owner || !this.acceptsResponse(tracker, owner)
                || owner.serverRevision() != snapshot.before().serverRevision()) {
            return;
        }
        for (final int slot : owner.storageSlots()) {
            if (slot >= 0 && this.acceptsResponse(tracker, owner, slot)
                    && !snapshot.before().getItem(slot).equals(snapshot.after().getItem(slot))) {
                owner.setItem(slot, snapshot.after().getItem(slot).copy());
                changed.add(owner);
            }
        }
    }

    /**
     * Resolves a response slot byte to the container slot it reports, or -1. A logical container can share one byte
     * among several slots. This request's own prediction then selects the one slot it changed under that byte, so
     * the response never updates a different slot through a truncated index.
     */
    public int responseSlot(final Container container, final FullContainerName name, final int requestSlot) {
        if (!container.ownsBedrockSlot(name, requestSlot)) {
            return -1;
        }
        final int direct = container.slotFromRequest(requestSlot);
        if (direct >= 0 || !(container instanceof ChestContainer chest) || !chest.logical() || this.prediction == null) {
            return direct;
        }
        int match = -1;
        for (final ContainerPrediction snapshot : this.prediction.containers()) {
            if (snapshot.owner() != container) {
                continue;
            }
            for (final int slot : chest.requestSlotAliases(requestSlot)) {
                if (!snapshot.before().getItem(slot).equals(snapshot.after().getItem(slot))) {
                    if (match >= 0 && match != slot) {
                        return -1;
                    }
                    match = slot;
                }
            }
        }
        return match;
    }

    public BedrockItem predictedItem(final Container target, final int slot) {
        if (this.prediction == null) {
            throw new IllegalStateException("Inventory request prediction has not been captured");
        }
        // A menu opened with the player UI's id 124 is not the cursor; CubeCraft does this for crafting tables.
        if (this.prediction.cursor().owner() == target) {
            return this.prediction.cursor().after().getItem(slot);
        }
        for (final ContainerPrediction snapshot : this.prediction.containers()) {
            final Container container = snapshot.after();
            if (container.containerId() == target.containerId()
                    && container.getFullContainerName(slot).equals(target.getFullContainerName(slot))) {
                return container.getItem(slot);
            }
        }
        return null;
    }

    boolean hasServerUpdate(final Container target) {
        if (this.prediction.cursor().owner() == target) {
            return target.serverRevision() != this.prediction.cursor().before().serverRevision();
        }
        for (final ContainerPrediction snapshot : this.prediction.containers()) {
            if (snapshot.owner() == target) {
                return target.serverRevision() != snapshot.before().serverRevision();
            }
        }
        return false;
    }

    boolean acceptsResponse(final InventoryTracker tracker, final Container container) {
        if (this.prediction == null) {
            throw new IllegalStateException("Inventory request prediction has not been captured");
        }
        if (container instanceof BundleContainer) {
            return this.prediction.containers().stream().anyMatch(snapshot -> snapshot.owner() == container);
        }
        return container != tracker.getCurrentContainer() || container == tracker.getInventoryContainer()
                || this.hasCurrentMenu(tracker);
    }

    boolean hasCurrentMenu(final InventoryTracker tracker) {
        if (this.prediction == null) {
            throw new IllegalStateException("Inventory request prediction has not been captured");
        }
        return tracker.getCurrentContainer() == this.prediction.menu()
                && tracker.latestContainerGeneration() == this.prediction.menuGeneration();
    }

    boolean acceptsResponse(final InventoryTracker tracker, final Container container, final int slot) {
        return this.acceptsResponse(tracker, container)
                && (container != tracker.getHudContainer() || slot == 0 || this.hasCurrentMenu(tracker));
    }

    Set<Container> restoreUnconfirmedPredictions(final InventoryTracker tracker, final ItemStackResponseInfo response) {
        // Preserve the ordinary prediction policy unless the response actually redirects a slot.
        if (this.responsePolicy == ResponsePolicy.PREDICTED_SLOTS && response.containers().stream()
                .allMatch(container -> container.slots().stream().allMatch(slot -> slot.requestedSlot() == slot.slot()))) {
            return Set.of();
        }
        if (this.prediction == null) {
            throw new IllegalStateException("Inventory request prediction has not been captured");
        }
        final Map<Container, Set<Integer>> reported = new HashMap<>();
        final Map<Container, Set<Integer>> remapped = new HashMap<>();
        for (final var containerInfo : response.containers()) {
            for (final var slotInfo : containerInfo.slots()) {
                final int requestSlot = Byte.toUnsignedInt(slotInfo.slot());
                final Container container = tracker.getContainerFromName(containerInfo.containerName(), requestSlot);
                final int slot = container == null ? -1 : this.responseSlot(container, containerInfo.containerName(), requestSlot);
                if (slot >= 0 && this.acceptsResponse(tracker, container, slot)) {
                    reported.computeIfAbsent(container, key -> new HashSet<>()).add(slot);
                    final int requested = this.responseSlot(container, containerInfo.containerName(), Byte.toUnsignedInt(slotInfo.requestedSlot()));
                    if (requested >= 0 && requested != slot && this.acceptsResponse(tracker, container, requested)) {
                        final BedrockItem predicted = this.predictedItem(container, requested);
                        if (slotInfo.amount() == 0 || predicted != null && !predicted.isEmpty()) {
                            remapped.computeIfAbsent(container, key -> new HashSet<>()).add(requested);
                        }
                    }
                }
            }
        }
        final Set<Container> restored = new HashSet<>();
        this.restoreUnconfirmedSlots(tracker, this.prediction.cursor(), reported, remapped, restored);
        for (final ContainerPrediction snapshot : this.prediction.containers()) {
            this.restoreUnconfirmedSlots(tracker, snapshot, reported, remapped, restored);
        }
        return restored;
    }

    private void restoreUnconfirmedSlots(final InventoryTracker tracker, final ContainerPrediction snapshot,
                                        final Map<Container, Set<Integer>> reported, final Map<Container, Set<Integer>> remapped,
                                        final Set<Container> restored) {
        final Container owner = snapshot.owner();
        if (resolveSnapshotContainer(tracker, owner) != owner || !this.acceptsResponse(tracker, owner)
                || owner.serverRevision() != snapshot.before().serverRevision()) {
            return;
        }
        final Set<Integer> acknowledged = reported.getOrDefault(owner, Set.of());
        final Set<Integer> redirected = remapped.getOrDefault(owner, Set.of());
        for (final int slot : owner.storageSlots()) {
            if (slot < 0 || !this.acceptsResponse(tracker, owner, slot)) {
                continue;
            }
            final BedrockItem before = snapshot.before().getItem(slot);
            final BedrockItem after = snapshot.after().getItem(slot);
            if (!acknowledged.contains(slot) && (this.responsePolicy == ResponsePolicy.REPORTED_SLOTS || redirected.contains(slot))
                    && !before.equals(after) && owner.getItem(slot).equals(after)) {
                owner.setItem(slot, before.copy());
                restored.add(owner);
            }
        }
    }

    static Container resolveSnapshotContainer(final InventoryTracker tracker, final Container snapshot) {
        // Servers may open a menu with the player UI's container id 124; CubeCraft does this for crafting tables.
        // The menu's type tells its snapshot apart from the HUD's.
        final Container open = tracker.getCurrentContainer();
        if (open != null && open.containerId() == snapshot.containerId() && open.type() == snapshot.type()) {
            return open;
        }
        Container current = tracker.getContainerClientbound(snapshot.containerId(), null, null);
        if (current == null && snapshot.containerId() == ContainerID.CONTAINER_ID_REGISTRY.getValue()) {
            current = tracker.getContainerFromName(snapshot.getFullContainerName(0), 0);
        }
        return current;
    }

    public enum ResponsePolicy {
        PREDICTED_SLOTS,
        REPORTED_SLOTS
    }

    private record ContainerPrediction(Container owner, Container before, Container after) { }

    private record Prediction(ContainerPrediction cursor, List<ContainerPrediction> containers,
                              Container menu, long menuGeneration) { }

}
