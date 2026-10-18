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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Native container scenes bound to actual Java menu slots, without a second inventory authority. */
public final class ContainerUi {

    /**
     * Container scenes resolve where they are used and never cross the network; only their program does. The
     * accepted 549-slot CubeCraft EggWars shop scene is 6.5 MB of JSON.
     */
    static final int MAX_SCENE_BYTES = 1 << 24;
    private final JsonUiProgram program;
    private final Title title;
    private final boolean nativeActions;
    private final UiRetainedBindings retained;

    public ContainerUi(final JsonUiProgram program) {
        this(program, null, false, null);
    }

    private ContainerUi(final JsonUiProgram program, final Title title, final boolean nativeActions, final UiRetainedBindings retained) {
        this.program = program;
        this.title = title;
        this.nativeActions = nativeActions;
        this.retained = retained;
    }

    /** A container view over a complete program, with the identity its presentation message carries. */
    public static ContainerUi forContext(final JsonUiProgram program, final Title title, final boolean nativeActions) {
        return new ContainerUi(program, title, nativeActions, new UiRetainedBindings());
    }

    /** Whether the accepted program defines the authored screen for this container kind. */
    public boolean presents(final Kind kind) {
        return kind != null && this.program.defines(kind.host);
    }

    public JsonObject resolve(final MenuView menu) {
        return this.resolve(menu, BundleTooltipUi.View.inactive());
    }

    public JsonObject resolve(final MenuView menu, final BundleTooltipUi.View tooltip) {
        try {
            return this.resolveScene(menu, tooltip);
        } catch (final IllegalArgumentException | IllegalStateException unsupported) {
            return null;
        }
    }

    /** Local component values affect presentation, independently of inventory authority. */
    public JsonObject resolve(final MenuView menu, final Map<String, Boolean> toggles) {
        try {
            return this.resolveScene(menu, toggles);
        } catch (final IllegalArgumentException | IllegalStateException unsupported) {
            return null;
        }
    }

    public JsonObject resolve(final MenuView menu, final BundleTooltipUi.View tooltip, final Map<String, Boolean> toggles) {
        try {
            return this.resolveScene(menu, tooltip, toggles);
        } catch (final IllegalArgumentException | IllegalStateException unsupported) {
            return null;
        }
    }

    JsonObject resolveScene(final MenuView menu) {
        return this.resolveScene(menu, BundleTooltipUi.View.inactive());
    }

    private JsonObject resolveScene(final MenuView menu, final Map<String, Boolean> toggles) {
        return this.resolveScene(menu, BundleTooltipUi.View.inactive(), toggles);
    }

    private JsonObject resolveScene(final MenuView menu, final BundleTooltipUi.View tooltip) {
        return this.resolveScene(menu, tooltip, Map.of());
    }

    private JsonObject resolveScene(final MenuView menu, final BundleTooltipUi.View tooltip, final Map<String, Boolean> toggles) {
        final Controller controller = new Controller(menu, this.title == null ? new Title(menu.title, false) : this.title, this.nativeActions);
        controller.toggles = Map.copyOf(toggles);
        controller.retain(this.retained);
        controller.bundle(tooltip, this.program.translate(BundleTooltipUi.EMPTY_DESCRIPTION));
        final String host = menu.kind.host;
        final var resolved = this.program.resolve(host, controller);
        if (resolved.root() == null) {
            return null;
        }
        final JsonObject scene = new JsonObject();
        scene.addProperty("format", 1);
        scene.addProperty("menu_id", menu.menuId);
        scene.add("root", resolved.root());
        final JsonArray missing = new JsonArray();
        resolved.missingTemplates().forEach(missing::add);
        scene.add("missing_templates", missing);
        if (scene.toString().getBytes(StandardCharsets.UTF_8).length > MAX_SCENE_BYTES) {
            throw new IllegalArgumentException("Container UI exceeds the payload limit");
        }
        return scene;
    }

    /** Explicit manual scopes can omit slots, but never inherit generic Java inventory shortcuts. */
    public static ActionScope actionScope(final JsonObject scene, final int containerSize) {
        if (scene == null || !scene.getAsJsonArray("missing_templates").isEmpty()) {
            throw new IllegalArgumentException("Incomplete native inventory program");
        }
        final Set<Integer> slots = new HashSet<>();
        final Set<Integer> referenced = new HashSet<>();
        final boolean[] manual = new boolean[1];
        collectActions(scene.getAsJsonObject("root"), true, true, false, containerSize, slots, referenced, manual);
        return new ActionScope(manual[0] && !slots.isEmpty(), Set.copyOf(slots), Set.copyOf(referenced));
    }

    private static void collectActions(final JsonObject node, final boolean parentVisible, final boolean parentEnabled,
                                       final boolean parentManual, final int containerSize,
                                       final Set<Integer> slots, final Set<Integer> referenced, final boolean[] manualSeen) {
        final boolean visible = parentVisible && stateFlag(node, "visible", true);
        final boolean enabled = parentEnabled && stateFlag(node, "enabled", true);
        final boolean manual = parentManual || stateFlag(node, "inventory_manual", false);
        if (manual && "container_items".equals(JsonUiProgram.string(node, "collection")) && node.has("inventory_slot")) {
            final int slot = node.get("inventory_slot").getAsBigDecimal().intValueExact();
            if (slot < 0 || slot >= containerSize) {
                throw new IllegalArgumentException("Invalid native manual item slot");
            }
            referenced.add(slot);
        }
        if (!visible) {
            return;
        }
        manualSeen[0] |= manual;
        if (node.has("inventory_actions") && enabled) {
            for (final var value : node.getAsJsonArray("inventory_actions")) {
                final var action = value.getAsJsonObject();
                final String target = action.get("to_button_id").getAsString();
                if (!"button.container_auto_place_one".equals(target)) {
                    if (manual && !"button.container_slot_hovered".equals(target)) {
                        throw new IllegalArgumentException("Unsupported native manual inventory action");
                    }
                    continue;
                }
                if (!manual || !"container_items".equals(JsonUiProgram.string(node, "collection"))
                        || !node.has("inventory_slot") || !"pressed".equals(JsonUiProgram.string(action, "mapping_type"))) {
                    throw new IllegalArgumentException("Unbound native count-one action scope");
                }
                final int slot = node.get("inventory_slot").getAsBigDecimal().intValueExact();
                if (slot < 0 || slot >= containerSize) {
                    throw new IllegalArgumentException("Invalid native action slot");
                }
                slots.add(slot);
            }
        }
        if (node.has("children")) {
            for (final var child : node.getAsJsonArray("children")) {
                collectActions(child.getAsJsonObject(), visible, enabled, manual, containerSize, slots, referenced, manualSeen);
            }
        }
    }

    private static boolean stateFlag(final JsonObject node, final String key, final boolean fallback) {
        if (!node.has(key)) {
            return fallback;
        }
        final var value = node.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("Unknown native inventory state " + key);
        }
        return value.getAsBoolean();
    }

    static Map<String, JsonElement> copy(final Map<String, JsonElement> values) {
        final Map<String, JsonElement> result = new HashMap<>();
        values.forEach((key, value) -> result.put(key, value.deepCopy()));
        return Map.copyOf(result);
    }

    public enum Kind {

        CHEST_3_ROWS(0, 27, "chest.small_chest_screen"),
        CHEST_6_ROWS(1, 54, "chest.large_chest_screen"),
        ENDER_CHEST(2, 27, "chest.ender_chest_screen"),
        SHULKER_BOX(3, 27, "chest.shulker_box_screen"),
        BARREL(4, 27, "chest.barrel_screen"),
        HOPPER(5, 5, "redstone.hopper_screen"),
        DISPENSER(6, 9, "redstone.dispenser_screen"),
        DROPPER(7, 9, "redstone.dropper_screen"),
        BREWING_STAND(8, 5, "brewing_stand.brewing_stand_screen"),
        /**
         * An actor-backed generic container with a variable metadata size. Bedrock hosts it in the small chest
         * screen, and its authored grids address every logical slot.
         */
        LOGICAL_CHEST(9, -1, "chest.small_chest_screen");

        /** Actor-backed containers may have any positive bounded slot count. */
        public static final int MIN_LOGICAL_SLOTS = 1;
        /** Bounds client-side storage and native action slot indices. */
        public static final int MAX_LOGICAL_SLOTS = 1024;

        private final int wireId;
        private final int containerSlots;
        private final String host;

        Kind(final int wireId, final int containerSlots, final String host) {
            this.wireId = wireId;
            this.containerSlots = containerSlots;
            this.host = host;
        }

        public int wireId() {
            return this.wireId;
        }

        /** The fixed container slot count, or -1 for {@link #LOGICAL_CHEST}, whose size travels separately. */
        public int containerSlots() {
            return this.containerSlots;
        }

        public boolean logical() {
            return this == LOGICAL_CHEST;
        }

        /** Java chest rows cover the visible prefix; partial final rows contain inert padding. */
        public int javaContainerSlots(final int slots) {
            this.validateContainerSlots(slots);
            return this.logical() ? Math.min(54, Math.ceilDiv(slots, 9) * 9) : slots;
        }

        /** Checks a negotiated container size against this family. */
        public void validateContainerSlots(final int slots) {
            if (this.logical() ? slots < MIN_LOGICAL_SLOTS || slots > MAX_LOGICAL_SLOTS : slots != this.containerSlots) {
                throw new IllegalArgumentException("Invalid native container size");
            }
        }

        public boolean legacy() {
            return this == CHEST_3_ROWS || this == CHEST_6_ROWS;
        }

        public int minimumFormat() {
            return this == BREWING_STAND ? 4 : this.legacy() ? 1 : 3;
        }

        public List<Integer> initialData() {
            return this == BREWING_STAND ? List.of(0, 0, 0) : List.of();
        }

        public void validateData(final List<Integer> data) {
            if (data == null || data.size() != this.initialData().size()) {
                throw new IllegalArgumentException("Invalid native container data shape");
            }
        }

        public static Kind fromWireId(final int wireId) {
            for (final Kind kind : values()) {
                if (kind.wireId == wireId) {
                    return kind;
                }
            }
            throw new IllegalArgumentException("Unsupported native container family");
        }
    }

    /** Raw authored title conditions and independent native label localization. */
    public record Title(String raw, boolean localize) {

        public Title {
            if (raw == null || raw.length() > 8192) {
                throw new IllegalArgumentException("Invalid container title");
            }
        }
    }

    public record ActionScope(boolean subset, Set<Integer> slots, Set<Integer> referencedSlots) { }

    public record Slot(int javaSlot, Map<String, JsonElement> presentation) {

        public Slot {
            if (javaSlot < 0 || javaSlot > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid Java menu slot");
            }
            presentation = copy(presentation);
        }
    }

    /** A retained source image uses selected-item bindings without becoming the real cursor. */
    public record SelectedItem(int sourceSlot, int count, Map<String, JsonElement> presentation) {
        public SelectedItem {
            if (sourceSlot < 0 || sourceSlot > Short.MAX_VALUE || count < 1 || count > 255) {
                throw new IllegalArgumentException("Invalid selected inventory item");
            }
            presentation = copy(presentation);
        }
    }

    /** Scene slot indices: container slots first, then 27 inventory and 9 hotbar slots. */
    public record MenuView(int menuId, Kind kind, String title, List<Slot> slots, Map<String, JsonElement> cursor,
                           List<Integer> data, int containerSlots) {

        public MenuView(final int menuId, final Kind kind, final String title, final List<Slot> slots,
                        final Map<String, JsonElement> cursor, final List<Integer> data) {
            this(menuId, kind, title, slots, cursor, data, kind == null ? 0 : kind.containerSlots);
        }

        public MenuView {
            if (menuId < 0 || kind == null || title == null || title.length() > 8192) {
                throw new IllegalArgumentException("Invalid Java menu identity");
            }
            kind.validateContainerSlots(containerSlots);
            slots = List.copyOf(slots);
            cursor = copy(cursor);
            data = List.copyOf(data);
            kind.validateData(data);
            final Set<Integer> ids = new HashSet<>();
            for (final Slot slot : slots) {
                if (!ids.add(slot.javaSlot)) {
                    throw new IllegalArgumentException("Duplicate Java menu slot");
                }
            }
            if (ids.size() != containerSlots + 36) {
                throw new IllegalArgumentException("Incomplete Java container menu");
            }
            for (int index = 0; index < ids.size(); index++) {
                if (!ids.contains(index)) {
                    throw new IllegalArgumentException("Missing Java container slot " + index);
                }
            }
        }
    }

    static class Controller implements UiBindings {

        private Map<String, Boolean> toggles = Map.of();

        private static final Set<String> ACTIONS = Set.of("button.container_take_all_place_all", "button.container_take_half_place_one",
                "button.container_auto_place", "button.drop_one", "button.drop_all", "button.coalesce_stack", "button.shape_drawing",
                "button.container_slot_hovered");
        private final boolean nativeActions;
        private UiRetainedBindings retained;
        protected final Map<String, Collection> collections = new HashMap<>();
        protected final Map<String, JsonElement> globals = new HashMap<>();
        private List<UiFactoryInstances.Instance> itemDetails = List.of();
        private SelectedItem selectedItem;

        private final Set<String> singletonCollections = new HashSet<>();
        private final Map<Integer, Slot> slots = new HashMap<>();

        private Controller(final MenuView menu, final Title title, final boolean nativeActions) {
            this(menu.containerSlots, menu.slots, menu.cursor, title, nativeActions);
            if (menu.kind == Kind.BREWING_STAND) {
                this.collections.put("brewing_result_items", collection(this.slots, 0, 3));
                this.registerSingleton("brewing_input_item", 3, "");
                this.registerSingleton("brewing_fuel_item", 4, "#empty_fuel_image_visible");
                this.globals.putAll(BrewingStandUi.bindings(menu.data));
            }
        }

        Controller(final int containerSize, final List<Slot> menuSlots, final Map<String, JsonElement> cursor,
                   final Title title, final boolean nativeActions) {
            this.nativeActions = nativeActions;
            menuSlots.forEach(slot -> this.slots.put(slot.javaSlot, slot));
            this.collections.put("container_items", collection(this.slots, 0, containerSize));
            this.collections.put("inventory_items", collection(this.slots, containerSize, 27));
            this.collections.put("hotbar_items", collection(this.slots, containerSize + 27, 9));
            this.globals.put("$container_title", new JsonPrimitive(title.raw));
            this.globals.put("$localize_title", new JsonPrimitive(title.localize));
            this.globals.put("$thistext", new JsonPrimitive(title.raw));
            this.globals.put("$desktop_screen", new JsonPrimitive(true));
            this.globals.put("$pocket_screen", new JsonPrimitive(false));
            this.globals.put("#is_using_gamepad", new JsonPrimitive(false));
            this.globals.put("#is_using_touch", new JsonPrimitive(false));
            this.globals.put("#is_container_screen", new JsonPrimitive(true));
            this.globals.put("#close_button_visible", new JsonPrimitive(true));
            this.globals.putAll(cursor);
            final JsonObject cursorReference = new JsonObject();
            cursorReference.addProperty("cursor", true);
            this.globals.put("#inventory_selected_item", cursorReference);
        }

        @Override
        public UiRetainedBindings retainedBindings() {
            return this.retained;
        }

        final Controller retain(final UiRetainedBindings retained) {
            this.retained = retained;
            return this;
        }

        final Controller bundle(final BundleTooltipUi.View tooltip, final String emptyDescription) {
            this.itemDetails = tooltip.details();
            this.globals.putAll(BundleTooltipUi.bindings(tooltip, emptyDescription));
            this.collections.put("bundle_items", BundleTooltipUi.collection(tooltip));
            return this;
        }

        final Controller selectedItem(final SelectedItem selected) {
            if (selected == null) {
                return this;
            }
            final Slot source = this.slots.get(selected.sourceSlot);
            if (source == null || !source.presentation.containsKey("#inventory_stack_count")
                    || selected.count > source.presentation.get("#inventory_stack_count").getAsInt()) {
                throw new IllegalArgumentException("Selected inventory item differs from its source slot");
            }
            this.selectedItem = selected;
            this.globals.putAll(selected.presentation);
            final JsonObject reference = new JsonObject();
            reference.addProperty("selected_slot", selected.sourceSlot);
            this.globals.put("#inventory_selected_item", reference);
            this.globals.put("#inventory_selected_item_stack_count", new JsonPrimitive(selected.count));
            return this;
        }

        protected final void registerSingleton(final String name, final int slot, final String emptyBinding) {
            this.collections.put(name, singleton(this.slots, slot, emptyBinding));
            this.singletonCollections.add(name);
        }

        static Collection collection(final Map<Integer, Slot> slots, final int first, final int size) {
            final List<Map<String, JsonElement>> entries = new ArrayList<>();
            for (int index = 0; index < size; index++) {
                final Slot slot = slots.get(first + index);
                final Map<String, JsonElement> values = new HashMap<>(slot.presentation);
                final JsonObject reference = new JsonObject();
                reference.addProperty("java_slot", slot.javaSlot);
                values.put("#item_renderer_data", reference);
                values.put("#collection_index", new JsonPrimitive(index));
                entries.add(values);
            }
            return new Collection(entries, Map.of("#collection_total_items", new JsonPrimitive(size)));
        }

        private static Collection singleton(final Map<Integer, Slot> slots, final int slot, final String emptyBinding) {
            final var collection = collection(slots, slot, 1);
            final var details = new HashMap<>(collection.details());
            details.putAll(collection.entries().getFirst());
            if (!emptyBinding.isEmpty()) {
                final var count = details.get("#inventory_stack_count");
                if (count == null || !count.isJsonPrimitive() || !count.getAsJsonPrimitive().isNumber()) {
                    throw new IllegalArgumentException("Brewing slot count is unavailable");
                }
                details.put(emptyBinding, new JsonPrimitive(count.getAsInt() == 0));
            }
            return new Collection(collection.entries(), details);
        }

        @Override
        public Map<String, JsonElement> globals() {
            return this.globals;
        }

        @Override
        public String defaultCollection() {
            return "container_items";
        }

        @Override
        public boolean ownsCollection(final String name) {
            return this.collections.containsKey(name) || Set.of("form_buttons", "custom_form").contains(name);
        }

        @Override
        public Collection collection(final String name, final Scope parent) {
            // Shared button templates retain form bindings in inventory screens.
            // No form controller supplies rows in this session.
            if (Set.of("form_buttons", "custom_form").contains(name)) {
                return new Collection(List.of(), Map.of());
            }
            final Collection result = this.collections.get(name);
            if (result == null) {
                throw new IllegalArgumentException("Unsupported inventory collection " + name);
            }
            return result;
        }

        @Override
        public Map<String, JsonElement> variables(final Scope scope) {
            return scope == null ? Map.of() : this.collection(scope.collection(), scope.parent()).entries().get(scope.index());
        }

        @Override
        public Map<String, JsonElement> bindings(final Scope scope) {
            final Map<String, JsonElement> values = new HashMap<>(this.globals);
            values.putAll(this.variables(scope));
            if (scope == null || !"bundle_items".equals(scope.collection())) {
                values.put("#is_selected_bundle_item_slot", new JsonPrimitive(false));
            }
            if (scope != null && Set.of("brewing_result_items", "brewing_fuel_item").contains(scope.collection())) {
                final JsonElement count = values.get("#inventory_stack_count");
                if (count == null || !count.isJsonPrimitive() || !count.getAsJsonPrimitive().isNumber()) {
                    throw new IllegalArgumentException("Brewing slot count is unavailable");
                }
                values.put(scope.collection().equals("brewing_result_items")
                        ? "#empty_bottle_image_visible" : "#empty_fuel_image_visible", new JsonPrimitive(count.getAsInt() == 0));
            }
            final JsonElement count = values.get("#inventory_stack_count");
            if (count != null && count.isJsonPrimitive() && count.getAsJsonPrimitive().isNumber()) {
                // Bindings expose native count text; raw slot data remains numeric for inventory authority.
                values.put("#inventory_stack_count", new JsonPrimitive(InventoryStackCount.format(count.getAsInt())));
            }
            return values;
        }

        @Override
        public Map<String, JsonElement> controlBindings(final String name) {
            final Boolean checked = this.toggles.get(name);
            return checked == null ? Map.of() : Map.of("#toggle_state", new JsonPrimitive(checked));
        }

        @Override
        public String factoryKey() {
            return "";
        }

        @Override
        public List<UiFactoryInstances.Instance> factoryInstances(final String name, final Scope scope) {
            return name.equals("selected_item_details_factory") ? this.itemDetails : null;
        }

        @Override
        public void decorate(final JsonObject node, final JsonObject control, final Map<String, JsonElement> resolved, final Scope scope) {
            if (this.nativeActions && "grid".equals(JsonUiProgram.string(node, "type"))
                    && node.has("collection_name") && !node.has("grid_item_template")) {
                node.addProperty("inventory_manual", true);
            }
            if (scope != null) {
                node.addProperty("collection", scope.collection());
                node.addProperty("collection_index", scope.index());
                if (this.variables(scope).get("#item_renderer_data") instanceof JsonObject reference && reference.has("java_slot")) {
                    node.addProperty("inventory_slot", reference.get("java_slot").getAsInt());
                } else if (this.variables(scope).get("#item_renderer_data") instanceof JsonObject reference && reference.has("bundle_slot")) {
                    node.addProperty("bundle_slot", reference.get("bundle_slot").getAsInt());
                    node.addProperty("bundle_identity", reference.get("bundle_identity").getAsInt());
                }
            } else if (this.singletonCollections.contains(UiExpression.text(resolved.get("$item_collection_name")))) {
                final String collection = UiExpression.text(resolved.get("$item_collection_name"));
                final var reference = this.collections.get(collection).details().get("#item_renderer_data").getAsJsonObject();
                node.addProperty("inventory_slot", reference.get("java_slot").getAsInt());
                node.addProperty("collection", collection);
                node.addProperty("collection_index", 0);
            }
            if ("inventory_item_renderer".equals(JsonUiProgram.string(node, "renderer"))
                    && resolved.get("#item_id_aux") instanceof JsonObject reference
                    && (reference.has("selected_slot") || reference.has("cursor"))) {
                // Explicit image bindings take precedence over an enclosing collection cell.
                node.remove("inventory_slot");
                node.remove("bundle_slot");
                node.remove("bundle_identity");
                if (reference.has("selected_slot")) {
                    node.addProperty("inventory_selected_slot", reference.get("selected_slot").getAsInt());
                } else {
                    node.addProperty("inventory_cursor", true);
                }
            }
            if ("label".equals(JsonUiProgram.string(node, "type"))) {
                final String countSource = countSource(control, resolved);
                if (node.has("inventory_slot") && "#inventory_stack_count".equals(countSource)) {
                    node.addProperty("inventory_count", "slot");
                } else if (node.has("bundle_slot") && "#inventory_stack_count".equals(countSource)) {
                    node.addProperty("inventory_count", "bundle");
                } else if ("#inventory_selected_item_stack_count".equals(countSource)) {
                    node.remove("inventory_slot");
                    node.remove("bundle_slot");
                    node.remove("bundle_identity");
                    node.addProperty("inventory_count", this.selectedItem == null ? "cursor" : "selected");
                    if (this.selectedItem != null) {
                        node.addProperty("inventory_selected_slot", this.selectedItem.sourceSlot);
                    }
                }
            }
            if (!node.has("button_mappings") || !node.get("button_mappings").isJsonArray()) {
                return;
            }
            final JsonArray actions = new JsonArray();
            for (final JsonElement element : node.getAsJsonArray("button_mappings")) {
                final JsonObject mapping = element.getAsJsonObject();
                for (final String field : List.of("from_button_id", "to_button_id", "mapping_type")) {
                    if (mapping.has(field)) {
                        mapping.addProperty(field, UiExpression.text(JsonUiProgram.resolveValue(mapping.get(field), resolved, 0)));
                    }
                }
                final boolean ignored = UiExpression.truth(JsonUiProgram.resolveValue(mapping.get("ignored"), resolved, 0));
                if (mapping.has("ignored")) {
                    mapping.addProperty("ignored", ignored);
                }
                if (ignored) {
                    continue;
                }
                final String action = JsonUiProgram.string(mapping, "to_button_id");
                if (node.has("inventory_slot") && (ACTIONS.contains(action)
                        || this.nativeActions && "button.container_auto_place_one".equals(action))) {
                    final JsonObject translated = mapping.deepCopy();
                    translated.addProperty("to_button_id", action);
                    actions.add(translated);
                } else if (Set.of("button.menu_exit", "button.try_menu_exit").contains(action)) {
                    node.addProperty("inventory_command", "close");
                }
            }
            if (!actions.isEmpty()) {
                node.add("inventory_actions", actions);
            }
        }

        private static String countSource(final JsonObject control, final Map<String, JsonElement> values) {
            String source = JsonUiProgram.bindingName(control, "text", values);
            final JsonElement bindings = control.has("bindings") && control.get("bindings").isJsonArray()
                    ? control.get("bindings") : JsonUiProgram.resolveValue(control.get("bindings"), values, 0);
            if (!bindings.isJsonArray()) {
                return source;
            }
            for (final JsonElement element : bindings.getAsJsonArray()) {
                final JsonObject binding = element.getAsJsonObject();
                if ("none".equals(JsonUiProgram.bindingName(binding, "binding_type", values))
                        || UiExpression.truth(JsonUiProgram.resolveValue(binding.get("ignored"), values, 0))) {
                    continue;
                }
                final String expression = JsonUiProgram.bindingSource(binding, values);
                final String target = binding.has("target_property_name") ? JsonUiProgram.bindingName(binding, "target_property_name", values)
                        : binding.has("binding_name_override") ? JsonUiProgram.bindingName(binding, "binding_name_override", values) : expression;
                if ("#text".equals(target)) {
                    source = JsonUiProgram.bindingName(binding, "source_control_name", values).isEmpty() ? expression : "";
                }
            }
            return source;
        }
    }

}
