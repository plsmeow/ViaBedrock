/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.NativeBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingControl;
import net.raphimc.viabedrock.api.model.NativeCookingMessage;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.model.NativeBundleTooltipData;
import net.raphimc.viabedrock.api.resourcepack.ui.BundleTooltipLayout;
import net.raphimc.viabedrock.api.model.NativeItemStorageData;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryMessage;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Published physical source values own commands independently of client item previews. */
public final class NativeBundleInputSession {

    private final UserConnection user;
    private final InventoryTracker inventory;
    private final ItemRegistry definitions;
    private final Container menu;
    private final NativePlayerInventoryMessage publication;
    private final NativeCookingControl cookingPublication;
    private final long generation;
    private final Map<Source, Slot> sources = new HashMap<>();
    private final Map<Container, Container> snapshots = new LinkedHashMap<>();
    private final Map<FullContainerName, BundleContainer> dynamic = new HashMap<>();

    private NativeBundleInputSession(final UserConnection user, final NativePlayerInventoryMessage publication,
                                     final NativeCookingControl cookingPublication) {
        this.user = user;
        this.inventory = user.get(InventoryTracker.class);
        this.definitions = user.get(ItemRewriter.class).getItemRegistry();
        this.menu = this.inventory.getCurrentContainer();
        this.publication = publication;
        this.cookingPublication = cookingPublication;
        this.generation = publication == null ? this.inventory.currentContainerGeneration() : publication.generation();
        final int playerStart = this.menu instanceof InventoryContainer ? 9 : this.menu.javaSize();
        this.add("inventory_items", playerStart, 27);
        this.add("hotbar_items", playerStart + 27, 9);
        if (this.menu instanceof FurnaceContainer) {
            this.add("furnace_ingredient_items", 0, 1);
            this.add("furnace_fuel_items", 1, 1);
            this.add("furnace_output_items", 2, 1);
        } else {
            this.add("container_items", 0, this.menu instanceof InventoryContainer ? 9 : this.menu.javaSize());
            this.add("crafting_input_items", 1, this.menu instanceof CraftingTableContainer ? 9 : 4);
        }
        if (this.menu instanceof InventoryContainer) {
            this.add("armor_items", 5, 4);
            this.add("offhand_items", 45, 1);
        }
        for (int index = 0; index < 36; index++) {
            this.sources.put(new Source("combined_hotbar_and_inventory_items", index), new Slot(this.inventory.getInventoryContainer(), index));
        }
        this.sources.put(new Source("cursor_items", 0), new Slot(this.inventory.getHudContainer(), 0));
        final var pending = new ArrayDeque<Container>();
        for (final var source : this.sources.values()) {
            if (!this.snapshots.containsKey(source.owner)) {
                this.snapshots.put(source.owner, source.owner.copy());
                pending.add(source.owner);
            }
        }
        int slots = 0;
        while (!pending.isEmpty()) {
            final var owner = pending.removeFirst();
            // Bound the publication snapshot independently of native gameplay limits.
            slots += owner.size();
            if (slots > 4096) {
                throw new IllegalArgumentException("Native bundle publication is too large");
            }
            for (final var item : this.snapshots.get(owner).getItems()) {
                final var properties = this.definitions.storageProperties(item);
                final Integer identity = NativeItemStorageData.containerIdentity(item);
                if (properties == null || !properties.storage() || identity == null) {
                    continue;
                }
                final var name = new FullContainerName(ContainerEnumName.DynamicContainer, identity);
                final var container = this.inventory.getDynamicContainer(name);
                this.dynamic.put(name, container);
                if (container != null && !this.snapshots.containsKey(container)) {
                    this.snapshots.put(container, container.copy());
                    pending.add(container);
                }
            }
        }
    }

    public static NativeBundleInputSession capture(final UserConnection user, final NativePlayerInventoryMessage publication) {
        final var inventory = user.get(InventoryTracker.class);
        final var menu = inventory.getCurrentContainer();
        if (publication.generation() <= 0 || publication.generation() != inventory.currentContainerGeneration()
                || !(menu instanceof InventoryContainer) && !(menu instanceof CraftingTableContainer)
                || Byte.toUnsignedInt(menu.javaContainerId()) != publication.menuId()
                || user.get(ItemRewriter.class).getItemRegistry() == null) {
            return null;
        }
        try {
            return new NativeBundleInputSession(user, publication, null);
        } catch (final IllegalArgumentException unsupported) {
            return null;
        }
    }

    public static NativeBundleInputSession capture(final UserConnection user, final NativeCookingMessage publication) {
        final var inventory = user.get(InventoryTracker.class);
        final var menu = inventory.getCurrentContainer();
        if (!(menu instanceof FurnaceContainer) || Byte.toUnsignedInt(menu.javaContainerId()) != publication.menuId()
                || menu.serverRevision() != publication.menuRevision()
                || inventory.getInventoryContainer().serverRevision() != publication.inventoryRevision()
                || inventory.getHudContainer().serverRevision() != publication.cursorRevision()
                || user.get(ItemRewriter.class).getItemRegistry() == null) {
            return null;
        }
        try {
            return new NativeBundleInputSession(user, null, NativeCookingControl.forMessage(publication, NativeCookingControl.Mode.ACTIVATE));
        } catch (final IllegalArgumentException unsupported) {
            return null;
        }
    }

    public boolean current() {
        return this.inventory == this.user.get(InventoryTracker.class)
                && this.definitions == this.user.get(ItemRewriter.class).getItemRegistry()
                && this.menu == this.inventory.getCurrentContainer() && this.inventory.getPendingCloseContainer() == null
                && this.sources.get(new Source("cursor_items", 0)).owner == this.inventory.getHudContainer()
                && this.sources.get(new Source("combined_hotbar_and_inventory_items", 0)).owner == this.inventory.getInventoryContainer()
                && this.generation == this.inventory.currentContainerGeneration()
                && this.dynamic.entrySet().stream().allMatch(entry -> this.inventory.getDynamicContainer(entry.getKey()) == entry.getValue())
                && this.snapshots.entrySet().stream().allMatch(entry -> entry.getKey().serverRevision() == entry.getValue().serverRevision()
                    && Arrays.equals(entry.getKey().getItems(), entry.getValue().getItems()));
    }

    public NativeBundleActionSession.Outcome execute(final NativeBundleAction action) {
        return this.publication != null && action.belongsTo(this.publication, 0)
                ? this.execute(action.collection(), action.index(), action.kind(), action.tooltipMode(), action.selectedCell()) : null;
    }

    public NativeBundleActionSession.Outcome execute(final NativeCookingBundleAction action) {
        return action.source().equals(this.cookingPublication)
                ? this.execute(action.collection(), action.index(), action.kind(), action.tooltipMode(), action.selectedCell()) : null;
    }

    private NativeBundleActionSession.Outcome execute(final String collection, final int index, final NativeBundleAction.Kind kind,
                                                       final int tooltipMode, final int selectedCell) {
        final var requests = this.user.get(InventoryRequestTracker.class);
        if (!this.current() || !requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return null;
        }
        final var clicked = this.sources.get(new Source(collection, index));
        if (clicked == null || clicked.owner == this.inventory.getHudContainer() && clicked.index == 0) {
            return null;
        }
        final var cursor = new Slot(this.inventory.getHudContainer(), 0);
        final var held = cursor.owner.getItem(cursor.index);
        final var target = clicked.owner.getItem(clicked.index);
        final boolean heldStorage = this.storage(held);
        final boolean targetStorage = this.storage(target);
        final Slot root;
        final Slot external;
        if (kind == NativeBundleAction.Kind.PRIMARY) {
            if (heldStorage && !target.isEmpty()) {
                root = cursor;
                external = clicked;
            } else if (!heldStorage && !held.isEmpty() && targetStorage) {
                root = clicked;
                external = cursor;
            } else {
                return null;
            }
        } else if (heldStorage && target.isEmpty()) {
            root = cursor;
            external = clicked;
        } else if (held.isEmpty() && targetStorage && tooltipMode == 2) {
            root = clicked;
            external = cursor;
        } else {
            return null;
        }
        final var session = NativeBundleActionSession.create(this.user, root.owner, root.index);
        if (session == null) {
            return null;
        }
        if (kind == NativeBundleAction.Kind.PRIMARY) {
            return session.insert(external.owner, external.index, null, 0);
        }
        if (selectedCell < 0) {
            return session.extractLast(external.owner, external.index, 0);
        }
        final var item = this.snapshots.get(root.owner).getItem(root.index);
        final var contents = NativeBundleTooltipData.resolve(item, this.definitions.storageProperties(item), identity -> {
            final var owner = this.dynamic.get(new FullContainerName(ContainerEnumName.DynamicContainer, identity));
            final var snapshot = this.snapshots.get(owner);
            return snapshot == null ? null : snapshot.getItems();
        });
        if (contents == null) {
            return null;
        }
        final var cells = BundleTooltipLayout.resolve(contents).sourceSlots();
        if (selectedCell >= cells.size() || cells.get(selectedCell) < 0) {
            return null;
        }
        return session.extract(external.owner, external.index, cells.get(selectedCell), 0);
    }

    private boolean storage(final BedrockItem item) {
        final var properties = this.definitions.storageProperties(item);
        final Integer identity = NativeItemStorageData.containerIdentity(item);
        return properties != null && properties.storage() && properties.viewableSlots() != null && identity != null
                && this.inventory.getDynamicContainer(new FullContainerName(ContainerEnumName.DynamicContainer, identity)) != null;
    }

    private void add(final String collection, final int first, final int count) {
        for (int index = 0; index < count; index++) {
            final var slot = this.menu.resolveJavaSlot(this.inventory, (short) (first + index));
            if (slot == null) {
                continue;
            }
            final var owner = slot.container() instanceof InventoryContainer ? this.inventory.getInventoryContainer() : slot.container();
            final var name = owner.getFullContainerName(slot.bedrockSlot()).name();
            if (name != ContainerEnumName.CreatedOutputContainer && name != ContainerEnumName.CraftingOutputPreviewContainer) {
                this.sources.put(new Source(collection, index), new Slot(owner, slot.bedrockSlot()));
            }
        }
    }

    private record Source(String collection, int index) { }

    private record Slot(Container owner, int index) { }

}
