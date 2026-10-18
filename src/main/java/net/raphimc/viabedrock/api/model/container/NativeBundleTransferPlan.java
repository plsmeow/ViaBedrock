/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import net.raphimc.viabedrock.api.model.NativeItemStorageData;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Native physical-slot operations, independent of Java bundle item ordinals and wire request IDs. */
public final class NativeBundleTransferPlan {

    private NativeBundleTransferPlan() { }

    /** Desktop default extraction uses one Take and returns its admission result. */
    public static Result extractLast(final BedrockItem bundle, final BedrockItem[] contents,
                                     final BedrockItem destination, final int destinationSlot, final Source source) {
        final var state = new State(contents, destination, destinationSlot, source);
        if (NativeItemStorageData.containerIdentity(bundle) == null) {
            return state.result(false);
        }
        for (int slot = state.items.length - 1; slot >= 0; slot--) {
            final var item = state.items[slot];
            // A defined zero-count stack is not the native empty singleton. It must not expose an earlier item.
            if (item.amount() != 0 || item.definition() != null || item.identifier() != 0 && item.identifier() != -1) {
                return state.result(state.transfer(Kind.TAKE, Slot.bundle(slot), state.external, item.amount(), false));
            }
        }
        return state.result(false);
    }

    public static Result extract(final BedrockItem bundle, final BedrockItem[] contents,
                                 final BedrockItem destination, final int destinationSlot,
                                 final int selectedSlot, final Source source) {
        final var state = new State(contents, destination, destinationSlot, source);
        if (NativeItemStorageData.containerIdentity(bundle) == null || selectedSlot < 0 || selectedSlot >= contents.length
                || state.items[selectedSlot].isEmpty()) {
            return state.result(false);
        }
        final var selected = state.items[selectedSlot];
        final boolean matching = selected.identifier() == destination.identifier();
        if (matching && destination.amount() == source.maximum(destination)) {
            return state.result(false);
        }
        state.transfer(matching ? Kind.PLACE : Kind.TAKE, Slot.bundle(selectedSlot), state.external,
                selected.amount(), false);
        // The native handler compacts even when the initial transfer was rejected.
        for (int slot = selectedSlot + 1; slot < contents.length; slot++) {
            if (state.items[slot].isEmpty() || !state.transfer(Kind.TAKE, Slot.bundle(slot), Slot.bundle(slot - 1),
                    state.items[slot].amount(), false)) {
                break;
            }
        }
        return state.result(true);
    }

    public static Result insert(final BedrockItem bundle, final BedrockItem[] contents,
                                final BedrockItem incoming, final int incomingSlot,
                                final Integer quantity, final Source source) {
        final var state = new State(contents, incoming, incomingSlot, source);
        final Integer identity = NativeItemStorageData.containerIdentity(bundle);
        if (identity == null) {
            return state.result(false);
        }
        final var weights = NativeItemStorageData.resolve(bundle, state.storageSource(identity));
        if (weights == null) {
            throw new IllegalArgumentException("Native bundle storage properties are unavailable");
        }
        final int remaining = weights.capacity() - weights.weight();
        if (remaining == 0 || incoming.isEmpty() || quantity != null && quantity == 0) {
            return state.result(false);
        }
        if (remaining < 0 || quantity != null && (quantity < 0 || quantity > 255)) {
            throw new IllegalArgumentException("Unsupported native bundle transfer quantity");
        }
        // This native preparation precedes filtering and admission of the incoming item.
        state.cleanContents();
        if (!source.accepts(bundle, incoming)) {
            return state.result(false);
        }
        final var properties = source.properties(incoming);
        final Integer incomingIdentity = NativeItemStorageData.containerIdentity(incoming);
        final int weight;
        if (properties != null && properties.complete()) {
            if (incomingIdentity != null) {
                if (incomingIdentity.equals(identity) || !source.allowNested(bundle) || properties.modifier() == 0) {
                    return state.result(false);
                }
                final var nested = NativeItemStorageData.resolve(incoming, state.storageSource(identity));
                if (nested == null) {
                    throw new IllegalArgumentException("Native nested storage weight is unavailable");
                }
                weight = nested.modifier() + nested.weight();
            } else {
                weight = properties.modifier();
            }
        } else {
            weight = 64 / state.maximum(incoming);
        }
        if (weight <= 0) {
            throw new IllegalArgumentException("Unsupported native storage item weight");
        }
        final int amount = Math.min(remaining / weight,
                quantity == null ? incoming.amount() : Math.min(incoming.amount(), quantity));
        if (amount == 0) {
            return state.result(false);
        }
        for (int slot = 0; slot < contents.length; slot++) {
            final var item = state.items[slot];
            if (!item.isEmpty() && source.canMerge(incoming, item) && item.amount() < state.maximum(item)) {
                if (!state.transfer(Kind.TAKE, state.external, Slot.bundle(slot), amount, false)) {
                    return state.result(false);
                }
                // Native insertion moves a merged entry through adjacent occupied physical slots.
                for (int next = slot + 1; next < contents.length && !state.items[next].isEmpty(); next++) {
                    if (!state.transfer(Kind.PLACE, Slot.bundle(next - 1), Slot.bundle(next),
                            state.items[next - 1].amount(), true)) {
                        return state.result(false);
                    }
                }
                return state.result(true);
            }
            if (item.isEmpty()) {
                return state.result(state.transfer(Kind.TAKE, state.external, Slot.bundle(slot), amount, false));
            }
        }
        return state.result(false);
    }

    public enum Kind {
        TAKE, PLACE, SWAP
    }

    public record Slot(boolean bundle, int index) {
        public Slot {
            if (index < 0 || index > 255) {
                throw new IllegalArgumentException("Native physical slot is outside the unsigned byte range");
            }
        }

        static Slot bundle(final int index) {
            return new Slot(true, index);
        }
    }

    /** One request's owned before/after items. The executor supplies current transaction identities. */
    public record Transfer(Kind kind, int count, Slot source, Slot destination,
                           BedrockItem sourceBefore, BedrockItem destinationBefore,
                           BedrockItem sourceAfter, BedrockItem destinationAfter) { }

    public record Result(boolean successful, List<Transfer> transfers,
                         List<BedrockItem> contents, BedrockItem external) { }

    /** Trusted definition and slot policies belong to the current server-owned inventory snapshot. */
    public interface Source extends NativeItemStorageData.Source {
        boolean canMerge(BedrockItem first, BedrockItem second);

        boolean canTake(Slot slot, BedrockItem item, int amount);

        boolean canPlace(Slot slot, BedrockItem item, int amount);

        boolean accepts(BedrockItem bundle, BedrockItem incoming);

        boolean allowNested(BedrockItem bundle);
    }

    private static final class State {
        private final BedrockItem[] items;
        private final Slot external;
        private BedrockItem outside;
        private final Source source;
        private final List<Transfer> transfers = new ArrayList<>();

        private State(final BedrockItem[] contents, final BedrockItem outside,
                      final int externalSlot, final Source source) {
            if (contents.length > 256) {
                throw new IllegalArgumentException("Unsupported native dynamic container size");
            }
            this.items = Arrays.stream(contents).map(BedrockItem::copy).toArray(BedrockItem[]::new);
            this.outside = outside.copy();
            this.external = new Slot(false, externalSlot);
            this.source = Objects.requireNonNull(source);
        }

        private int maximum(final BedrockItem item) {
            final int maximum = this.source.maximum(item);
            if (maximum < 1 || maximum > 255) {
                throw new IllegalArgumentException("Native item maximum is unavailable");
            }
            return maximum;
        }

        private NativeItemStorageData.Source storageSource(final int identity) {
            return new NativeItemStorageData.Source() {
                @Override
                public ItemStorageProperties properties(final BedrockItem item) {
                    return State.this.source.properties(item);
                }

                @Override
                public BedrockItem[] contents(final int requested) {
                    return requested == identity ? State.this.items : State.this.source.contents(requested);
                }

                @Override
                public int maximum(final BedrockItem item) {
                    return State.this.maximum(item);
                }
            };
        }

        private void cleanContents() {
            for (int first = 0; first < this.items.length; first++) {
                if (this.items[first].isEmpty()) {
                    continue;
                }
                for (int next = first + 1; next < this.items.length; next++) {
                    if (!this.items[next].isEmpty() && this.source.canMerge(this.items[next], this.items[first])
                            && this.items[first].amount() < this.maximum(this.items[first])
                            && !this.transfer(Kind.PLACE, Slot.bundle(next), Slot.bundle(first), this.items[next].amount(), false)) {
                        break;
                    }
                }
            }
            int target = 0;
            for (int slot = 0; slot < this.items.length; slot++) {
                if (this.items[slot].isEmpty()) {
                    continue;
                }
                if (slot != target && !this.transfer(Kind.PLACE, Slot.bundle(slot), Slot.bundle(target),
                        this.items[slot].amount(), false)) {
                    break;
                }
                target++;
            }
        }

        private BedrockItem item(final Slot slot) {
            return slot.bundle ? this.items[slot.index] : this.outside;
        }

        private void item(final Slot slot, final BedrockItem value) {
            if (slot.bundle) {
                this.items[slot.index] = value;
            } else {
                this.outside = value;
            }
        }

        private boolean transfer(final Kind kind, final Slot from, final Slot to, final int requested, final boolean swap) {
            final BedrockItem first = this.item(from);
            final BedrockItem second = this.item(to);
            if (from.equals(to) || first.isEmpty() || requested <= 0) {
                return false;
            }
            final boolean merge = !second.isEmpty() && this.source.canMerge(first, second);
            if (!second.isEmpty() && (!merge || second.amount() >= this.maximum(second))) {
                if (!swap || kind != Kind.PLACE || requested < first.amount()
                        || !this.source.canTake(from, first, first.amount()) || !this.source.canTake(to, second, second.amount())
                        || !this.source.canPlace(to, first, first.amount()) || !this.source.canPlace(from, second, second.amount())) {
                    return false;
                }
                this.add(Kind.SWAP, 0, from, to, first, second, second.copy(), first.copy());
                return true;
            }
            final int amount = Math.min(Math.min(requested, first.amount()),
                    second.isEmpty() ? this.maximum(first) : this.maximum(second) - second.amount());
            if (amount <= 0 || !this.source.canTake(from, first, amount) || !this.source.canPlace(to, first, amount)) {
                return false;
            }
            final var placed = second.isEmpty() ? first.copy() : second.copy();
            placed.setAmount(second.amount() + amount);
            final BedrockItem remainder;
            if (first.amount() == amount) {
                remainder = BedrockItem.empty();
                remainder.setNetId(first.netId());
            } else {
                remainder = first.copy();
                remainder.setAmount(first.amount() - amount);
            }
            this.add(kind, amount, from, to, first, second, remainder, placed);
            return true;
        }

        private void add(final Kind kind, final int count, final Slot from, final Slot to,
                         final BedrockItem first, final BedrockItem second,
                         final BedrockItem remainder, final BedrockItem placed) {
            this.transfers.add(new Transfer(kind, count, from, to, first.copy(), second.copy(), remainder.copy(), placed.copy()));
            this.item(from, remainder);
            this.item(to, placed);
        }

        private Result result(final boolean successful) {
            return new Result(successful, List.copyOf(this.transfers),
                    Arrays.stream(this.items).map(BedrockItem::copy).toList(), this.outside.copy());
        }
    }

}
