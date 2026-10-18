/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.connection.UserConnection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker.RecipeMatch;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

/** Manual output pickup and the separately scoped requests from one native Shift-click. */
public final class NativeCraftingOutput {

    private NativeCraftingOutput() { }

    public static boolean handle(final UserConnection user, final Container owner, final Container grid,
                                 final int firstGridSlot, final RecipeMatch match, final int revision,
                                 final boolean toInventory, final Runnable updateOutput, final Runnable refreshOutput) {
        final var requests = user.get(InventoryRequestTracker.class);
        if (!requests.canStartRecipePlacement()) {
            return false;
        }
        final List<BedrockItem> results = switch (match.data().recipe()) {
            case ShapedRecipe shaped -> shaped.getResults();
            case ShapelessRecipe shapeless -> shapeless.getResults();
            default -> List.of();
        };
        final var inventory = user.get(InventoryTracker.class);
        final var items = user.get(ItemRewriter.class);
        var step = plan(results, grid, firstGridSlot, match.amounts(), inventory, items, toInventory);
        if (step == null) {
            return false;
        }
        final var hud = inventory.getHudContainer();
        final var player = inventory.getInventoryContainer();
        final var beforeHud = hud.copy();
        final var beforePlayer = player.copy();
        final var beforeOwner = owner == player ? null : owner.copy();
        final var batch = new ArrayList<InventoryRequestStorage>();
        final boolean wasPredicting = requests.isPredictingClick();
        requests.setPredictingClick(true);
        try {
            do {
                final int id = requests.nextRequestId();
                final var request = new ItemStackRequestInfo(id, step.actions(match.data().networkId(), results, id),
                        List.of(), TextProcessingEventOrigin.unknown);
                final var storage = new InventoryRequestStorage(request, revision, hud.copy(),
                        owner == player ? List.of(player.copy()) : List.of(owner.copy(), player.copy()));
                step.apply(id);
                updateOutput.run();
                storage.capturePrediction(inventory);
                batch.add(storage);
                // Native 1.26.60 queues the remaining stack-sized crafts before sending any response.
                step = toInventory ? plan(results, grid, firstGridSlot, match.amounts(), inventory, items, true) : null;
            } while (step != null);
            requests.sendCraftingBatch(batch);
            refreshOutput.run();
        } catch (final RuntimeException error) {
            hud.setItems(beforeHud.getItems());
            player.setItems(beforePlayer.getItems());
            if (beforeOwner != null) {
                owner.setItems(beforeOwner.getItems());
            }
            refreshOutput.run();
            throw error;
        } finally {
            requests.setPredictingClick(wasPredicting);
        }
        return true;
    }

    private static Step plan(final List<BedrockItem> results, final Container grid, final int firstGridSlot,
                             final int[] amounts, final InventoryTracker inventory, final ItemRewriter items,
                             final boolean toInventory) {
        if (results.isEmpty() || results.size() > 256 || amounts.length == 0) {
            return null;
        }
        for (final var result : results) {
            if (result.isEmpty() || items.maxStackSize(result) <= 0) {
                return null;
            }
        }
        final var primary = results.getFirst();
        final int maximum = Math.min(255, items.maxStackSize(primary));
        if (primary.amount() > maximum) {
            return null;
        }
        int crafts = toInventory ? maximum / primary.amount() : 1;
        boolean ingredient = false;
        for (int index = 0; index < amounts.length; index++) {
            final int required = amounts[index];
            if (required < 0) {
                return null;
            }
            if (required != 0) {
                ingredient = true;
                final var item = grid.getItem(firstGridSlot + index);
                if (item.isEmpty() || item.netId() == null) {
                    return null;
                }
                crafts = Math.min(crafts, item.amount() / required);
            }
        }
        if (!ingredient || crafts == 0) {
            return null;
        }
        final var player = inventory.getInventoryContainer();
        final var primaryStack = primary.copy();
        primaryStack.setAmount(maximum);
        final var cursor = new Slot(inventory.getHudContainer(), 0);
        if (toInventory) {
            int capacity = 0;
            for (int index = 0; index < player.size(); index++) {
                final var previous = player.getItem(index);
                final int room = previous.isEmpty() ? maximum
                        : previous.netId() != null && items.canMerge(primary, previous) ? maximum - previous.amount() : 0;
                if (room > 0 && player.canPlaceItem(index, primaryStack, room)) {
                    capacity += room;
                }
            }
            crafts = Math.min(crafts, capacity / primary.amount());
            if (crafts == 0) {
                return null;
            }
        } else {
            final var previous = cursor.item();
            if (primary.amount() > maximum - previous.amount() || !previous.isEmpty()
                    && (previous.netId() == null || !items.canMerge(primary, previous))
                    || !cursor.container.canPlaceItem(0, primary, primary.amount())) {
                return null;
            }
        }
        final var changes = new LinkedHashMap<Slot, BedrockItem>();
        final var consumption = new ArrayList<Transfer>();
        for (int index = 0; index < amounts.length; index++) {
            if (amounts[index] == 0) {
                continue;
            }
            final var slot = new Slot(grid, firstGridSlot + index);
            final int count = amounts[index] * crafts;
            if (!grid.canDiscardItem(slot.index, count)) {
                return null;
            }
            consumption.add(new Transfer(slot, count));
            final var next = slot.item().copy();
            next.setAmount(next.amount() - count);
            changes.put(slot, next.isEmpty() ? BedrockItem.empty() : next);
        }
        final var outputs = new ArrayList<Output>();
        for (int resultSlot = 0; resultSlot < results.size(); resultSlot++) {
            final var result = results.get(resultSlot);
            if (resultSlot == 0 && !toInventory) {
                final var previous = cursor.item();
                final var next = previous.isEmpty() ? result.copy() : previous.copy();
                next.setAmount(previous.amount() + result.amount());
                changes.put(cursor, next);
                outputs.add(new Output(0, List.of(new Transfer(cursor, result.amount())), true, 0));
                continue;
            }
            final int resultMaximum = Math.min(255, items.maxStackSize(result));
            final var stack = result.copy();
            stack.setAmount(resultMaximum);
            int pending = result.amount() * crafts;
            while (pending > 0) {
                int remaining = Math.min(pending, resultMaximum);
                pending -= remaining;
                final var placements = new ArrayList<Transfer>();
                for (final boolean merge : new boolean[] {true, false}) {
                    for (int index = 0; index < player.size() && remaining > 0; index++) {
                        final var slot = new Slot(player, index);
                        final var previous = changes.getOrDefault(slot, slot.item());
                        if (merge ? previous.isEmpty() || previous.netId() == null && !changes.containsKey(slot)
                                || !items.canMerge(result, previous) : !previous.isEmpty()) {
                            continue;
                        }
                        final int count = Math.min(remaining, resultMaximum - previous.amount());
                        if (count <= 0 || !player.canPlaceItem(index, stack, count)) {
                            continue;
                        }
                        final var next = previous.isEmpty() ? result.copy() : previous.copy();
                        next.setAmount(previous.amount() + count);
                        changes.put(slot, next);
                        placements.add(new Transfer(slot, count));
                        remaining -= count;
                    }
                }
                if (resultSlot == 0 && remaining != 0) {
                    return null;
                }
                outputs.add(new Output(resultSlot, List.copyOf(placements), false, remaining));
            }
        }
        return new Step(crafts, List.copyOf(consumption), List.copyOf(outputs), changes);
    }

    private record Slot(Container container, int index) {

        BedrockItem item() {
            return this.container.getItem(this.index);
        }

        ItemStackRequestSlotInfo reference(final int networkId) {
            return this.container.requestSlotInfo(this.index, networkId);
        }
    }

    private record Transfer(Slot slot, int count) { }

    private record Output(int resultSlot, List<Transfer> placements, boolean cursor, int dropped) { }

    private record Step(int crafts, List<Transfer> consumption, List<Output> outputs,
                        Map<Slot, BedrockItem> changes) {

        List<ItemStackRequestAction> actions(final int recipeId, final List<BedrockItem> results, final int id) {
            final var actions = new ArrayList<ItemStackRequestAction>();
            final var mutated = new HashSet<Slot>();
            actions.add(new ItemStackRequestAction.CraftRecipeAction(recipeId, this.crafts));
            // Unlike catalog CraftRecipeAuto, manual CraftRecipe retains one here for a batch.
            actions.add(new ItemStackRequestAction.CraftResultsDeprecatedAction(results.stream().map(BedrockItem::copy).toList(), 1));
            for (final var transfer : this.consumption) {
                actions.add(new ItemStackRequestAction.ConsumeAction(transfer.count, transfer.slot.reference(transfer.slot.item().netId())));
                mutated.add(transfer.slot);
            }
            final var created = new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, id);
            for (final var output : this.outputs) {
                if (results.size() > 1) {
                    actions.add(new ItemStackRequestAction.CreateAction(output.resultSlot));
                }
                for (final var transfer : output.placements) {
                    final var slot = transfer.slot;
                    final var destination = slot.reference(mutated.contains(slot) ? id : slot.item().isEmpty() ? 0 : slot.item().netId());
                    actions.add(output.cursor ? new ItemStackRequestAction.TakeAction(transfer.count, created, destination)
                            : new ItemStackRequestAction.PlaceAction(transfer.count, created, destination));
                    mutated.add(slot);
                }
                if (output.dropped != 0) {
                    actions.add(new ItemStackRequestAction.DropAction(output.dropped, created, false));
                }
            }
            return List.copyOf(actions);
        }

        void apply(final int id) {
            this.changes.forEach((slot, item) -> {
                final var next = item.copy();
                if (!next.isEmpty()) {
                    next.setNetId(id);
                }
                slot.container.setItem(slot.index, next);
            });
        }
    }

}
