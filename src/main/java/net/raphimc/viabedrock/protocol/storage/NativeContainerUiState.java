/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.minecraft.item.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;
import net.raphimc.viabedrock.api.model.NativeContainerAction;
import net.raphimc.viabedrock.api.model.NativeContainerData;
import net.raphimc.viabedrock.api.model.NativeContainerItems;
import net.raphimc.viabedrock.api.model.NativeContainerMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

/** Connection-local presentation ownership; the selected inventory backend retains item authority. */
public final class NativeContainerUiState implements StorableObject {

    private long sequence;
    private Actions actions;
    private int menuId = -1;
    private boolean active;
    private ContainerUi.Kind kind;
    private List<Integer> data = List.of();
    private int containerSlots;
    private BedrockItem[] published;

    public NativeContainerMessage prepare(final int context, final int menuId, final ContainerUi.Kind kind,
                                         final ContainerUi.Title title, final ContainerUi ui, final List<Integer> data) {
        return this.prepare(context, menuId, kind, kind == null ? 0 : kind.containerSlots(), title, ui, null, data);
    }

    public NativeContainerMessage prepareActions(final int context, final int menuId, final ContainerUi.Kind kind,
                                                final ContainerUi.Title title, final ContainerUi ui,
                                                final Function<NativeContainerMessage, Actions> backend) {
        return this.prepareActions(context, menuId, kind, kind == null ? 0 : kind.containerSlots(), title, ui, backend);
    }

    /** A logical family needs native actions, because its high slots have no Java menu slot for vanilla input. */
    public NativeContainerMessage prepareActions(final int context, final int menuId, final ContainerUi.Kind kind, final int containerSlots,
                                                final ContainerUi.Title title, final ContainerUi ui,
                                                final Function<NativeContainerMessage, Actions> backend) {
        if (backend == null) {
            throw new IllegalArgumentException("Native container action backend is required");
        }
        return this.prepare(context, menuId, kind, containerSlots, title, ui, backend, kind == null ? List.of() : kind.initialData());
    }

    private NativeContainerMessage prepare(final int context, final int menuId, final ContainerUi.Kind kind, final int containerSlots,
                                          final ContainerUi.Title title, final ContainerUi ui,
                                          final Function<NativeContainerMessage, Actions> backend, final List<Integer> data) {
        this.clearActions();
        if (kind == null || ui == null || title == null || this.sequence == Long.MAX_VALUE || kind.logical() && backend == null
                || !ui.presents(kind)) {
            return null;
        }
        try {
            // The frontend resolves the screen with its confirmed program; the message carries only the screen identity.
            final var message = new NativeContainerMessage(context, menuId, this.sequence + 1, kind, title.raw(), title.localize(),
                    backend != null, backend != null, data, containerSlots);
            final Actions actions = backend == null ? null : backend.apply(message);
            if (backend != null && (actions == null || !actions.current())) {
                return null;
            }
            this.actions = actions;
            this.menuId = menuId;
            this.sequence = message.sequence();
            this.kind = kind;
            this.data = message.data();
            this.containerSlots = message.containerSlots();
            return message;
        } catch (final IllegalArgumentException unsupported) {
            return null;
        }
    }

    public boolean handleAction(final NativeContainerAction action) {
        if (this.actions == null || this.menuId != action.menuId() || this.sequence != action.sequence()) {
            return false;
        }
        if (!this.actions.current()) {
            this.active = false;
            return false;
        }
        try {
            return switch (action.mode()) {
                case ACTIVATE -> {
                    this.active = false;
                    this.active = this.actions.hasActions();
                    yield this.active;
                }
                case DEACTIVATE -> {
                    this.active = false;
                    yield true;
                }
                case AUTO_PLACE_ONE -> this.active && this.actions.autoPlaceOne(action.revision(), action.sourceSlot());
            };
        } catch (final IllegalArgumentException unsupported) {
            return false;
        }
    }

    public boolean blocksVanillaClicks() {
        return this.active && this.actions != null && this.actions.current();
    }

    public NativeContainerData updateData(final int menuId, final ContainerUi.Kind kind, final List<Integer> data) {
        if (this.menuId != menuId || this.kind != kind || kind == null || kind.initialData().isEmpty()
                || this.data.equals(data)) {
            return null;
        }
        final var update = new NativeContainerData(menuId, this.sequence, kind, data);
        this.data = update.data();
        return update;
    }

    /**
     * Returns the messages that bring the presented logical container up to date with {@code items}. The first call
     * after a presentation resets every slot; later calls send only the slots that changed. Returns no messages when
     * no logical presentation owns {@code menuId}.
     */
    public List<NativeContainerItems> publishItems(final int menuId, final BedrockItem[] items, final IntFunction<Item> javaItem) {
        if (this.kind == null || !this.kind.logical() || this.menuId != menuId || this.actions == null
                || !this.actions.current()) {
            return List.of();
        }
        if (items.length != this.containerSlots) {
            throw new IllegalArgumentException("Logical container size differs from its presentation");
        }
        final boolean reset = this.published == null;
        final List<NativeContainerItems.Entry> entries = new ArrayList<>();
        for (int slot = 0; slot < items.length; slot++) {
            final boolean changed = reset ? !items[slot].isEmpty() : !this.published[slot].equals(items[slot]);
            if (changed) {
                entries.add(new NativeContainerItems.Entry(slot, javaItem.apply(slot)));
            }
        }
        if (!reset && entries.isEmpty()) {
            return List.of();
        }
        final var messages = NativeContainerItems.messages(menuId, this.sequence, this.containerSlots, reset, entries);
        final BedrockItem[] snapshot = new BedrockItem[items.length];
        for (int slot = 0; slot < items.length; slot++) {
            snapshot[slot] = items[slot].copy();
        }
        this.published = snapshot;
        return messages;
    }

    public void clearActions() {
        this.actions = null;
        this.menuId = -1;
        this.active = false;
        this.kind = null;
        this.data = List.of();
        this.containerSlots = 0;
        this.published = null;
    }

    /** The genuine current-menu backend, not a client-supplied item or destination plan. */
    public interface Actions {

        boolean current();

        boolean hasActions();

        boolean autoPlaceOne(int revision, int sourceSlot);

    }

}
