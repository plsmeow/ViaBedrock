/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import net.raphimc.viabedrock.api.model.NativeBundleTooltipData;
import net.raphimc.viabedrock.api.model.NativeItemStorageData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Native tooltip bindings use physical contents and input mode independently of screen layout. */
public final class BundleTooltipUi {

    static final String EMPTY_DESCRIPTION = "item.bundle.empty.description";

    private BundleTooltipUi() { }

    static Map<String, JsonElement> bindings(final View view, final String emptyDescription) {
        final var layout = view.layout();
        final boolean active = view.active();
        final var storage = view.storage;
        final Map<String, JsonElement> values = new HashMap<>();
        final JsonArray dimensions = new JsonArray();
        dimensions.add(layout.columns());
        dimensions.add(layout.rows());
        values.put("#bundle_tooltip_grid_dimensions", dimensions);
        values.put("#using_touch", new JsonPrimitive(view.inputMode == 2));
        values.put("#is_using_touch", new JsonPrimitive(view.inputMode == 2));
        values.put("#is_using_gamepad", new JsonPrimitive(view.inputMode == 3));
        values.put("#show_persistent_bundle_hover_text", new JsonPrimitive(view.persistentHoverText));
        values.put("#show_bundle_tooltip_hover", new JsonPrimitive(view.mode == 2 && view.inputMode != 2));
        values.put("#show_bundle_tooltip_pocket", new JsonPrimitive(view.mode == 1 && view.inputMode == 2 && !view.hidden));
        values.put("#bundle_name", new JsonPrimitive(active ? view.contents.primaryName() + (view.inputMode == 2 ? "  " : "") : "Bundle"));
        values.put("#bundle_empty_description", new JsonPrimitive(active ? view.contents.emptyDescription() : emptyDescription));
        values.put("#bundle_has_selected_item", new JsonPrimitive(view.selectedCell != null));
        String selectedName = "";
        if (active && view.selectedCell != null && view.selectedCell >= 0 && view.selectedCell < layout.sourceSlots().size()) {
            final int slot = layout.sourceSlots().get(view.selectedCell);
            if (slot >= 0 && view.contents.amounts().get(slot) != 0) {
                selectedName = view.items.get(slot).primaryName;
            }
        }
        values.put("#selected_bundle_item_text", new JsonPrimitive(selectedName));
        values.put("#more_hidden_items_text", new JsonPrimitive(layout.hiddenEntries() == 0 ? "" : "+" + layout.hiddenItemCount()));
        values.put("#is_selected_bundle_empty", new JsonPrimitive(active && (storage == null || storage.weight() == 0)));
        values.put("#is_selected_bundle_full", new JsonPrimitive(active && storage != null && storage.weight() == storage.capacity()));
        final float remaining = !active ? 1F : storage == null ? Float.NaN : (float) (storage.capacity() - storage.weight()) / storage.capacity();
        values.put("#bundle_weight_bar_ratio", new JsonPrimitive(remaining));
        return Map.copyOf(values);
    }

    static UiBindings.Collection collection(final View view) {
        final var layout = view.layout();
        final List<Map<String, JsonElement>> entries = new ArrayList<>();
        for (int cell = 0; cell < layout.sourceSlots().size(); cell++) {
            final int slot = layout.sourceSlots().get(cell);
            final Map<String, JsonElement> values = new HashMap<>(slot < 0 ? Map.of() : view.items.get(slot).presentation);
            values.put("#collection_index", new JsonPrimitive(cell));
            values.put("#inventory_stack_count", new JsonPrimitive(slot < 0 ? "" : InventoryStackCount.format(view.contents.amounts().get(slot))));
            values.put("#show_bundle_item_slot", new JsonPrimitive(slot >= 0 && view.contents.amounts().get(slot) != 0));
            values.put("#is_hidden_items_label", new JsonPrimitive(layout.hiddenEntries() != 0 && cell == layout.sourceSlots().size() - 1));
            values.put("#is_selected_bundle_item_slot", new JsonPrimitive(view.selectedCell != null && view.selectedCell == cell));
            final JsonObject reference = new JsonObject();
            reference.addProperty("bundle_identity", view.contents.identity());
            reference.addProperty("bundle_slot", slot);
            values.put("#item_renderer_data", reference);
            entries.add(values);
        }
        return new UiBindings.Collection(entries, Map.of("#collection_total_items", new JsonPrimitive(entries.size())));
    }

    public record Item(String primaryName, Map<String, JsonElement> presentation) {
        public Item {
            if (primaryName == null) {
                throw new IllegalArgumentException("Missing native bundle item name");
            }
            presentation = ContainerUi.copy(presentation);
        }
    }

    /** Modes 1 and 2 activate the retained tooltip source. Selection is a grid cell. */
    public record View(int mode, int inputMode, boolean hidden, Integer selectedCell,
                       NativeBundleTooltipData contents, NativeItemStorageData storage, List<Item> items,
                       List<UiFactoryInstances.Instance> details, boolean persistentHoverText) {
        public View(final int mode, final int inputMode, final boolean hidden, final Integer selectedCell,
                    final NativeBundleTooltipData contents, final NativeItemStorageData storage, final List<Item> items) {
            this(mode, inputMode, hidden, selectedCell, contents, storage, items, List.of(), false);
        }

        public View(final int mode, final int inputMode, final boolean hidden, final Integer selectedCell,
                    final NativeBundleTooltipData contents, final NativeItemStorageData storage, final List<Item> items,
                    final List<UiFactoryInstances.Instance> details) {
            this(mode, inputMode, hidden, selectedCell, contents, storage, items, details, false);
        }

        public View {
            items = List.copyOf(items);
            details = List.copyOf(details);
            if (mode < 0 || mode > 2 || mode != 0 && (contents == null || contents.primaryName() == null
                    || contents.emptyDescription() == null || items.size() != contents.amounts().size())) {
                throw new IllegalArgumentException("Incomplete native bundle tooltip view");
            }
        }

        public static View inactive() {
            return new View(0, 1, false, null, null, null, List.of());
        }

        public View withDetails(final List<UiFactoryInstances.Instance> instances) {
            return new View(this.mode, this.inputMode, this.hidden, this.selectedCell, this.contents, this.storage, this.items, instances, this.persistentHoverText);
        }

        public View withPersistentHoverText(final boolean persistentHoverText) {
            return new View(this.mode, this.inputMode, this.hidden, this.selectedCell, this.contents, this.storage, this.items,
                    this.details, persistentHoverText);
        }

        boolean active() {
            return this.mode == 1 || this.mode == 2;
        }

        BundleTooltipLayout layout() {
            return this.active() ? BundleTooltipLayout.resolve(this.contents)
                    : new BundleTooltipLayout(0, 4, 0, 0, 0, List.of());
        }
    }

}
