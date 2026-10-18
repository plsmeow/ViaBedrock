/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonNull;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParseException;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.function.Predicate;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.ResourcePackExecutor;
import net.raphimc.viabedrock.api.resourcepack.definition.TextFormattingDefinitions;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

/** Immutable loaded JSON UI declarations, resolved with a domain controller for each session. */
public final class JsonUiProgram {

    public static final int MAX_NODES = 8192;
    /** Marks a HUD decoration branch whose path definitions the selection already applied. */
    private static final String PATHS_APPLIED = "$__decoration_paths_applied";
    /**
     * Bounds named definitions across the native UI and every accepted pack. Native 1.26.60 alone declares about 6,500,
     * and CubeCraft's UI pack adds about 2,000, so this cannot share the per-scene node limit.
     */
    static final int MAX_DEFINITIONS = 65536;
    /**
     * Bounds one resolved scene. Authored logical containers repeat a cell template for every slot: the accepted
     * 549-slot CubeCraft EggWars shop resolves to 15,296 nodes.
     */
    public static final int MAX_SCENE_NODES = 1 << 15;
    public static final int MAX_PAYLOAD_BYTES = 1 << 20;
    private static final int MAX_FILE_BYTES = 1 << 20;
    private static final int MAX_VISIBILITY_CHANGES = 4;
    // Every expanded control checks these, so they are built once rather than per node.
    private static final Set<String> UNRESOLVED_CONTROL_KEYS = Set.of("bindings", "variables", "controls", "factory", "property_bag", "modifications");
    private static final List<String> BOUND_PROPERTIES = List.of("text", "hover_text", "texture", "texture_file_system", "visible", "enabled", "alpha", "clip_ratio", "collection_length", "maximum_grid_items", "toggle_state", "slider_value", "slider_steps", "slider_text", "text_edit_box_text", "item_id_aux", "touch_progress_bar_visible", "progress_bar_visible", "progress_bar_total_amount", "progress_bar_current_amount", "disabled_filter_visible", "filtered_light_multiplier");
    private static final List<String> BOUND_PROPERTY_KEYS = BOUND_PROPERTIES.stream().map(property -> "#" + property).toList();
    private static final Set<String> ALWAYS_BOUND_PROPERTIES = Set.of("visible", "enabled", "alpha");
    private static final Pattern BINDING_REFERENCE = Pattern.compile("[#$][A-Za-z_][A-Za-z0-9_]*");
    private static final String HUD_SIDEBAR = "scoreboard.scoreboard_sidebar";
    private static final Set<String> HOST_FILES = Set.of("ui/server_form.json", "ui/chest_screen.json", "ui/redstone_screen.json", "ui/inventory_screen.json", "ui/npc_interact_screen.json", "ui/hud_screen.json", "ui/ui_common.json", "ui/_global_variables.json");
    private final Map<String, Definition> definitions = new LinkedHashMap<>();
    private final Map<String, Definition> nativeDefinitions = new LinkedHashMap<>();
    private final Map<String, Map<String, JsonObject>> fileDeclarations = new HashMap<>();
    private volatile Map<String, JsonObject> templates;
    // Each chat line or title resolves its factory again. The host search below does not depend on the message.
    private final Map<HudFactoryKey, HudFactoryHost> hudFactoryHosts = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<HudFactoryKey, HudFactoryHost> eldest) {
            return this.size() > 32;
        }
    });
    // Declaration paths and every parent path they extend, computed with the templates after loading.
    private volatile Set<String> definitionPrefixes;
    private volatile Map<String, JsonObject> nativeTemplates;
    private final Map<String, JsonElement> globals = new HashMap<>();
    private final Map<String, byte[]> textureFiles = new LinkedHashMap<>();
    private final UiFonts fonts = new UiFonts();
    private final Set<String> customizedFiles = new HashSet<>();
    private final Map<String, String> fileNamespaces = new HashMap<>();
    // "replace" modifications by their target, such as hud.root_panel/sidebar, as the replacing control's key.
    private final Map<String, String> replacedControls = new HashMap<>();
    private final UnaryOperator<String> translator;
    private final Map<Character, Integer> formattingColors = new HashMap<>();

    public JsonUiProgram(final ResourcePackStorage storage) {
        this(storage.getPackStackBottomToTop(), storage::isServerPack, storage.getTexts()::translate);
    }

    /**
     * The program for an accepted pack stack, independent of other resource definitions. A frontend builds the same
     * program from the accepted layers nested in the Java pack, so both resolve the same scenes from the same inputs.
     */
    public JsonUiProgram(final Collection<ResourcePack> bottomToTop, final Predicate<ResourcePack> server,
                         final UnaryOperator<String> translator) {
        this.translator = translator;
        final Map<String, byte[]> builtin = Builtins.FILES;
        final ResourcePackExecutor workers = new ResourcePackExecutor(2, 3, "ViaBedrock UI Layer Preparation");
        final Deque<PendingLayer> pending = new ArrayDeque<>();
        try {
            pending.add(new PendingLayer(builtin, builtin, builtin, false,
                    workers.submit(() -> UiPreparedLayer.load(builtin, builtin))));
            for (final ResourcePack pack : bottomToTop) {
                // Keep at most three layers in flight and publish strictly in accepted pack order.
                if (pending.size() == 3) {
                    this.finishLayer(pending.removeFirst());
                }
                final Map<String, byte[]> files = new LinkedHashMap<>();
                for (final String path : loadedPaths(pack)) {
                    final byte[] bytes = pack.content().get(path);
                    if (bytes != null && bytes.length <= MAX_FILE_BYTES) {
                        files.put(path, bytes);
                    }
                }
                final Map<String, byte[]> textures = UiTextures.layer(pack.content().getFilesDeep("textures/", ""), pack.content()::get);
                final Map<String, byte[]> fontFiles = new LinkedHashMap<>();
                for (final String path : pack.content().getFilesDeep("font/", "")) {
                    final byte[] bytes = pack.content().get(path);
                    if (safePath(path) && bytes != null && bytes.length <= 16 * MAX_FILE_BYTES && fontFiles.size() < 1024) {
                        fontFiles.put(path, bytes);
                    }
                }
                pending.add(new PendingLayer(files, textures, fontFiles, server.test(pack),
                        workers.submit(() -> UiPreparedLayer.load(files, textures))));
            }
            while (!pending.isEmpty()) {
                this.finishLayer(pending.removeFirst());
            }
        } finally {
            workers.stop();
        }
    }

    /** Test and tooling entry point. Files have the same load order as a resource-pack stack. */
    public JsonUiProgram(final List<Map<String, byte[]>> layers) {
        this(layers, UnaryOperator.identity(), Map.of());
    }

    /** Explicit native and accepted layers, preserving decoration provenance for tools and tests. */
    public JsonUiProgram(final Map<String, byte[]> nativeFiles, final List<Map<String, byte[]>> acceptedLayers) {
        this(List.of());
        this.loadFiles(nativeFiles, false);
        UiTextures.load(nativeFiles, this.textureFiles);
        this.fonts.load(nativeFiles);
        for (final var files : acceptedLayers) {
            this.loadFiles(files, true);
            UiTextures.load(files, this.textureFiles);
            this.fonts.load(files, false);
        }
    }

    /** Resolves the same resource-pack files with their language translations. */
    public JsonUiProgram(final List<Map<String, byte[]>> layers, final UnaryOperator<String> translator) {
        this(layers, translator, Map.of());
    }

    private JsonUiProgram(final List<Map<String, byte[]>> layers, final UnaryOperator<String> translator,
                         final Map<Character, Integer> formattingColors) {
        this.translator = translator;
        for (final Map<String, byte[]> files : layers) {
            this.loadFiles(files, true);
            UiTextures.load(files, this.textureFiles);
            this.fonts.load(files);
        }
        this.formattingColors.putAll(formattingColors);
    }

    public Map<String, byte[]> textures() {
        final Map<String, byte[]> result = new LinkedHashMap<>();
        this.textureFiles.forEach((path, bytes) -> result.put(path, bytes.clone()));
        return Collections.unmodifiableMap(result);
    }

    public Map<String, byte[]> bitmapFontResources() {
        return this.fonts.bitmapResources();
    }

    public Map<String, byte[]> fontResources() {
        return this.fonts.resources();
    }

    public boolean customizes(final String file) {
        return this.customizedFiles.contains(file);
    }

    JsonElement textComponent(final String text) {
        return TextUtil.textComponentToGson(TextUtil.stringToTextComponent(text, this.formattingColors));
    }

    String translate(final String key) {
        return this.translator.apply(key);
    }

    public Resolution resolve(final String reference, final UiBindings bindings) {
        final Session session = new Session(bindings);
        final JsonObject root = session.expand(reference, new JsonObject(), session.initial, null, null, 0);
        if (root != null && UiExpression.truth(root.get("close_on_player_hurt"))) {
            root.addProperty("native_hurt_policy", 1);
        }
        return new Resolution(root, Set.copyOf(session.requiredDefinitions), Set.copyOf(session.missingTemplates));
    }

    /** Select accepted-pack visual additions without replaying the native default HUD or its factories. */
    public Resolution resolveHudDecorations(final UiBindings bindings) {
        final Session session = new Session(bindings);
        final Set<JsonObject> dataControls = Collections.newSetFromMap(new IdentityHashMap<>());
        final JsonObject selected = this.hudDecorationBranch("hud.root_panel", new JsonObject(), new JsonObject(),
                session.initial, bindings, session.requiredDefinitions, dataControls, new int[1], 0);
        // base_screen draws $screen_bg_content behind the HUD content. Vanilla leaves it as an empty panel, so an
        // accepted pack that assigns it a control owns that whole branch, for example a persistent objective panel.
        final Map<String, JsonElement> screenValues = new HashMap<>(session.initial);
        final JsonObject host = this.template("hud.hud_screen", session.requiredDefinitions);
        String background = "";
        if (host != null) {
            declarations(host, screenValues);
            background = UiExpression.text(resolveValue(new JsonPrimitive("$screen_bg_content"), screenValues, 0));
        }
        JsonObject backgroundBranch = null;
        if (!background.isEmpty() && !background.startsWith("$") && !background.equals("common.base_screen_empty_panel")) {
            try {
                backgroundBranch = this.hudDecorationBranch(background, new JsonObject(), null, screenValues, bindings,
                        session.requiredDefinitions, dataControls, new int[1], 0);
            } catch (final RuntimeException unsupported) {
                // An unsupported background cannot hide supported root decorations.
            }
        }
        if (backgroundBranch == null) {
            final JsonObject root = selected == null ? null : session.expand("hud.root_panel", selected, session.initial, null, null, 0);
            return new Resolution(root, Set.copyOf(session.requiredDefinitions), Set.copyOf(session.missingTemplates));
        }
        final JsonArray controls = new JsonArray();
        final JsonObject backgroundControl = new JsonObject();
        backgroundControl.add(background, backgroundBranch);
        controls.add(backgroundControl);
        if (selected != null) {
            final JsonObject rootControl = new JsonObject();
            rootControl.add("root_panel@hud.root_panel", selected);
            controls.add(rootControl);
        }
        final JsonObject content = new JsonObject();
        content.addProperty("type", "panel");
        content.add("controls", controls);
        final JsonObject root = session.expand("hud.decoration_content", content, screenValues, null, null, 0);
        return new Resolution(root, Set.copyOf(session.requiredDefinitions), Set.copyOf(session.missingTemplates));
    }

    private JsonObject hudDecorationBranch(final String reference, final JsonObject overrides, final JsonObject nativeOverrides,
                                          final Map<String, JsonElement> inherited, final UiBindings bindings,
                                          final Set<String> required, final Set<JsonObject> dataControls,
                                          final int[] count, final int depth) {
        if (++count[0] > MAX_NODES || depth > 64) {
            throw new IllegalArgumentException("HUD decoration exceeds limits");
        }
        final String[] parts = substitute(reference, inherited).split("@", 2);
        final String declared = parts.length == 2 ? parts[1] : parts[0];
        final String base = parts.length == 2 && !declared.contains(".")
                ? UiExpression.text(inherited.get("$__namespace")) + "." + declared : declared;
        // The scoreboard scene presents the native sidebar; a decoration copy would draw its rows twice.
        if (base.equals("scoreboard.scoreboard_sidebar")) {
            return null;
        }
        JsonObject template = this.template(base, required);
        if (template == null && parts.length == 2) {
            return null;
        }
        // Path definitions such as hud.root_panel/chat_stack edit this instance, as they do during expansion.
        final String parentPath = UiExpression.text(inherited.get("$__decoration_path"));
        final String path = parentPath.isEmpty() ? base : parentPath + "/" + parts[0];
        final Definition instance = this.definitions.get(path);
        if (instance != null && !instance.parent.isEmpty()) {
            template = this.template(instance.parent, required);
        }
        if (instance != null) {
            required.addAll(this.definitionPaths(path));
        }
        final JsonObject control = template == null ? new JsonObject() : template;
        merge(control, overrides);
        if (instance != null) {
            merge(control, instance.value.deepCopy());
            // The selected children already include this path definition; expansion must not restore its full array.
            control.addProperty(PATHS_APPLIED, true);
        }
        applyModifications(control);
        // A template grid over a collection the HUD controller supplies expands like its native grid.
        final boolean collectionGrid = "grid".equals(string(control, "type")) && control.has("grid_item_template")
                && !control.has("collection_index") && control.has("collection_name")
                && bindings.ownsCollection(UiExpression.text(resolveValue(control.get("collection_name"), inherited, 0)));
        // A panel whose factory creates one row per entry of an owned collection expands like that collection.
        final JsonElement factory = control.has("factory") ? resolveValue(control.get("factory"), inherited, 0) : JsonNull.INSTANCE;
        final boolean collectionFactory = !collectionGrid && factory.isJsonObject() && factory.getAsJsonObject().has("control_name")
                && Set.of("panel", "stack_panel").contains(control.has("type") ? string(control, "type") : "panel")
                && !control.has("collection_index") && control.has("collection_name")
                && bindings.ownsCollection(UiExpression.text(resolveValue(control.get("collection_name"), inherited, 0)))
                && this.hudPresentable(UiExpression.text(resolveValue(factory.getAsJsonObject().get("control_name"), inherited, 0)),
                        new HashSet<>());
        if (!collectionFactory && (control.has("factory") || "factory".equals(string(control, "type"))
                || !collectionGrid && (control.has("collection_name") || control.has("collection_index")))) {
            return null;
        }
        final String type = control.has("type") ? string(control, "type") : "panel";
        if (!collectionGrid && !collectionFactory && !Set.of("panel", "stack_panel", "image", "label").contains(type)) {
            return null;
        }
        final Map<String, JsonElement> values = new HashMap<>(inherited);
        if (template != null && base.contains(".")) {
            values.put("$__namespace", new JsonPrimitive(base.substring(0, base.indexOf('.'))));
        }
        values.put("$__decoration_path", new JsonPrimitive(path));
        declarations(control, values);
        if (!supportedHudBindings(control, values, bindings)) {
            return null;
        }
        if (UiExpression.truth(resolveValue(control.get("ignored"), inherited, 0))) {
            return null;
        }
        JsonObject original = nativeOverrides == null ? null : this.nativeTemplate(base);
        if (nativeOverrides != null) {
            if (original == null) {
                original = new JsonObject();
            }
            merge(original, nativeOverrides);
            applyModifications(original);
        }
        final Map<String, JsonObject> originalChildren = new HashMap<>();
        if (original != null && original.has("controls") && original.get("controls").isJsonArray()) {
            for (final JsonElement child : original.getAsJsonArray("controls")) {
                child.getAsJsonObject().entrySet().forEach(entry -> originalChildren.put(entry.getKey(), entry.getValue().getAsJsonObject()));
            }
        }
        final JsonElement rawChildren = resolveValue(control.get("controls"), values, 0);
        final JsonArray selected = new JsonArray();
        boolean draws = false;
        if (rawChildren.isJsonArray()) {
            for (final JsonElement child : rawChildren.getAsJsonArray()) {
                for (final var entry : child.getAsJsonObject().entrySet()) {
                    try {
                        final JsonObject branch = this.hudDecorationBranch(entry.getKey(), entry.getValue().getAsJsonObject(),
                                originalChildren.get(entry.getKey()), values, bindings, required, dataControls, count, depth + 1);
                        if (branch != null) {
                            final JsonObject declaration = new JsonObject();
                            declaration.add(entry.getKey(), branch);
                            selected.add(declaration);
                            draws |= !dataControls.contains(branch);
                        }
                    } catch (final RuntimeException unsupported) {
                        // An unsupported decoration cannot hide its independent supported siblings.
                    }
                }
            }
        }
        if (!draws) {
            // A childless panel can hold binding state that drawn siblings read through source_control_name.
            // It is kept only beside another selected decoration, so it never makes a branch a decoration alone.
            if (type.equals("panel") && !rawChildren.isJsonArray() && control.has("bindings")) {
                dataControls.add(control);
                return control;
            }
            // The client presents native boss bars itself; only an accepted change to a collection grid or to the
            // cells it instantiates is a decoration. A factory over an owned collection exists only in accepted packs.
            if (collectionFactory) {
                control.add("controls", selected);
                return control;
            }
            if (!collectionGrid && !type.equals("label") && !type.equals("image")
                    || control.equals(original) && !(collectionGrid && this.authoredTemplate(
                        UiExpression.text(resolveValue(control.get("grid_item_template"), values, 0)), new HashSet<>()))) {
                return null;
            }
        }
        control.add("controls", selected);
        return control;
    }

    /**
     * A decoration can bind controller values this HUD controller publishes, owned collections, or view expressions over
     * properties that its earlier bindings or a named source control produce during expansion.
     */
    private static boolean supportedHudBindings(final JsonObject control, final Map<String, JsonElement> values, final UiBindings controller) {
        final JsonArray bindings = control.getAsJsonArray("bindings");
        if (bindings == null) {
            return true;
        }
        final Set<String> bound = new HashSet<>();
        for (final JsonElement entry : bindings) {
            final JsonObject binding = entry.getAsJsonObject();
            final String name = string(binding, "binding_name");
            final String collection = string(binding, "binding_collection_name");
            if ("view".equals(string(binding, "binding_type"))) {
                final String source = string(binding, "source_property_name");
                if (source.isEmpty() || string(binding, "source_control_name").isEmpty() && !viewSourceKnown(source, values, bound)) {
                    return false;
                }
            } else if (!collection.isEmpty() ? !controller.ownsCollection(collection) : name.isEmpty() || !values.containsKey(name) && !knownExpression(name, values)) {
                return false;
            }
            final String target = binding.has("target_property_name") ? string(binding, "target_property_name")
                    : binding.has("binding_name_override") ? string(binding, "binding_name_override") : name;
            bound.add(target);
        }
        return true;
    }

    private static boolean viewSourceKnown(final String expression, final Map<String, JsonElement> values, final Set<String> bound) {
        final var references = BINDING_REFERENCE.matcher(expression);
        while (references.find()) {
            final String reference = references.group();
            if (!values.containsKey(reference) && !bound.contains(reference)) {
                return false;
            }
        }
        return true;
    }

    /** Binding names can be expressions, such as native {@code (not #on_new_death_screen)}, over known controller values. */
    private static boolean knownExpression(final String expression, final Map<String, JsonElement> values) {
        final var references = BINDING_REFERENCE.matcher(expression);
        boolean referenced = false;
        while (references.find()) {
            if (!values.containsKey(references.group())) {
                return false;
            }
            referenced = true;
        }
        return referenced && expression.startsWith("(");
    }

    /**
     * Whether a factory row template draws only the controls the HUD frontend presents. Rows expand without the
     * decoration walk, so a row with a custom renderer, such as Mineville's player head, would reject the whole root.
     */
    private boolean hudPresentable(final String name, final Set<String> visited) {
        if (!visited.add(name) || visited.size() > 64) {
            return visited.size() <= 64;
        }
        final JsonObject template = this.template(name, null);
        if (template == null) {
            return false;
        }
        final String namespace = name.contains(".") ? name.substring(0, name.indexOf('.')) : "";
        return this.hudPresentableControl(template, namespace, visited);
    }

    private boolean hudPresentableControl(final JsonObject control, final String namespace, final Set<String> visited) {
        if (control.has("type") && !Set.of("panel", "stack_panel", "image", "label").contains(string(control, "type"))
                || control.has("factory")) {
            return false;
        }
        final JsonElement controls = control.get("controls");
        if (controls == null || !controls.isJsonArray()) {
            return true;
        }
        for (final JsonElement child : controls.getAsJsonArray()) {
            if (!child.isJsonObject()) {
                continue;
            }
            for (final var entry : child.getAsJsonObject().entrySet()) {
                final int at = entry.getKey().indexOf('@');
                if (at >= 0) {
                    final String reference = entry.getKey().substring(at + 1);
                    if (!reference.startsWith("$") && !this.hudPresentable(reference.contains(".") ? reference : namespace + "." + reference, visited)) {
                        return false;
                    }
                }
                if (entry.getValue().isJsonObject() && !this.hudPresentableControl(entry.getValue().getAsJsonObject(), namespace, visited)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Reports whether an accepted pack changes a template or any template its controls reference. Packs often
     * restyle native boss bars by redefining {@code hud.boss_health_panel} or a texture control inside it while
     * keeping the native grid that instantiates it.
     */
    private boolean authoredTemplate(final String name, final Set<String> visited) {
        if (!visited.add(name) || visited.size() > 64) {
            return false;
        }
        final JsonObject accepted = this.template(name, null);
        if (accepted == null) {
            return false;
        }
        if (!accepted.equals(this.nativeTemplate(name))) {
            return true;
        }
        final String namespace = name.contains(".") ? name.substring(0, name.indexOf('.')) : "";
        return this.authoredReferences(accepted, namespace, visited);
    }

    private boolean authoredReferences(final JsonObject control, final String namespace, final Set<String> visited) {
        final JsonElement controls = control.get("controls");
        if (controls == null || !controls.isJsonArray()) {
            return false;
        }
        for (final JsonElement child : controls.getAsJsonArray()) {
            if (!child.isJsonObject()) {
                continue;
            }
            for (final var entry : child.getAsJsonObject().entrySet()) {
                final int at = entry.getKey().indexOf('@');
                if (at >= 0) {
                    final String reference = entry.getKey().substring(at + 1);
                    if (this.authoredTemplate(reference.contains(".") ? reference : namespace + "." + reference, visited)) {
                        return true;
                    }
                }
                if (entry.getValue().isJsonObject() && this.authoredReferences(entry.getValue().getAsJsonObject(), namespace, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private JsonObject nativeTemplate(final String name) {
        if (this.nativeTemplates == null) {
            this.nativeTemplates = inheritDefinitions(this.nativeDefinitions);
        }
        return templateCopy(this.nativeTemplates.get(name));
    }

    /** Event factories can live in the HUD screen's background as well as its ordinary content. */
    public Resolution resolveHudFactory(final String factory, final UiBindings bindings) {
        final Session session = new Session(bindings);
        final HudFactoryKey key = new HudFactoryKey(factory, Map.copyOf(bindings.globals()));
        HudFactoryHost host = this.hudFactoryHosts.get(key);
        if (host == null) {
            host = this.hudFactoryHost(factory, session);
            this.hudFactoryHosts.put(key, host);
        }
        if (host.controls() == null) {
            return this.resolveFactory("hud.root_panel", factory, bindings);
        }
        session.requiredDefinitions.addAll(host.required());
        // Screen entrance/exit animations belong to the HUD screen, not to each new event factory instance.
        final JsonObject selected = new JsonObject();
        selected.addProperty("type", "panel");
        selected.add("controls", host.controls().deepCopy());
        final JsonObject root = session.expand("hud.factory_content", selected, new HashMap<>(host.values()), null, null, 0);
        return new Resolution(root, Set.copyOf(session.requiredDefinitions), Set.copyOf(session.missingTemplates));
    }

    /** Finds the HUD screen branches that host a factory. Null controls select the root panel fallback. */
    private HudFactoryHost hudFactoryHost(final String factory, final Session session) {
        final Set<String> required = new LinkedHashSet<>();
        final JsonObject host = this.template("hud.hud_screen", required);
        if (host == null) {
            return new HudFactoryHost(null, Map.of(), Set.of());
        }
        final Map<String, JsonElement> values = new HashMap<>(session.initial);
        declarations(host, values);
        final JsonArray controls = new JsonArray();
        for (final String key : List.of("$screen_bg_content", "$screen_content")) {
            final String reference = UiExpression.text(resolveValue(new JsonPrimitive(key), values, 0));
            if (reference.isEmpty()) {
                continue;
            }
            final JsonObject branch = this.factoryBranch(reference, new JsonObject(), values,
                    factory, required, new int[1], 0);
            if (branch != null) {
                final JsonObject control = new JsonObject();
                control.add(reference, branch);
                controls.add(control);
            }
        }
        return controls.isEmpty() ? new HudFactoryHost(null, Map.of(), Set.of())
                : new HudFactoryHost(controls, values, Set.copyOf(required));
    }

    /** Selects authored factory hosts before expansion, so unrelated HUD collections need no controller data. */
    public Resolution resolveFactory(final String reference, final String factory, final UiBindings bindings) {
        final Session session = new Session(bindings);
        final JsonObject selected = this.factoryBranch(reference, new JsonObject(), session.initial,
                factory, session.requiredDefinitions, new int[1], 0);
        final JsonObject root = selected == null ? null
                : session.expand(reference, selected, session.initial, null, null, 0);
        return new Resolution(root, Set.copyOf(session.requiredDefinitions), Set.copyOf(session.missingTemplates));
    }

    private JsonObject factoryBranch(final String reference, final JsonObject overrides,
                                    final Map<String, JsonElement> inherited, final String factory,
                                    final Set<String> required, final int[] count, final int depth) {
        if (++count[0] > MAX_NODES || depth > 64) {
            throw new IllegalArgumentException("UI factory exceeds limits");
        }
        final String[] parts = substitute(reference, inherited).split("@", 2);
        final String declared = parts.length == 2 ? parts[1] : parts[0];
        final String base = parts.length == 2 && !declared.contains(".")
                ? UiExpression.text(inherited.get("$__namespace")) + "." + declared : declared;
        final JsonObject template = this.template(base, required);
        final JsonObject control = template == null ? new JsonObject() : template;
        merge(control, overrides);
        applyModifications(control);
        final Map<String, JsonElement> values = new HashMap<>(inherited);
        if (template != null && base.contains(".")) {
            values.put("$__namespace", new JsonPrimitive(base.substring(0, base.indexOf('.'))));
        }
        declarations(control, values);
        final JsonObject host = control.getAsJsonObject("factory");
        if (host != null && factory.equals(string(host, "name"))) {
            return control;
        }
        if (factory.equals(string(control, "name")) && "factory".equals(string(control, "type"))) {
            return control;
        }
        final JsonElement raw = resolveValue(control.get("controls"), values, 0);
        final JsonArray selected = new JsonArray();
        if (raw.isJsonArray()) {
            for (final JsonElement child : raw.getAsJsonArray()) {
                for (final Map.Entry<String, JsonElement> entry : child.getAsJsonObject().entrySet()) {
                    final JsonObject branch = this.factoryBranch(entry.getKey(), entry.getValue().getAsJsonObject(),
                            values, factory, required, count, depth + 1);
                    if (branch != null) {
                        final JsonObject declaration = new JsonObject();
                        declaration.add(entry.getKey(), branch);
                        selected.add(declaration);
                    }
                }
            }
        }
        if (selected.isEmpty()) {
            return null;
        }
        control.add("controls", selected);
        return control;
    }

    public Resolution resolveScreen(final String host, final String fallback, final UiBindings bindings) {
        final Session session = new Session(bindings);
        final JsonObject screen = this.template(host, session.requiredDefinitions);
        final Map<String, JsonElement> values = new HashMap<>(session.initial);
        if (screen != null) {
            declarations(screen, values);
        }
        final String selected = UiExpression.text(resolveValue(new JsonPrimitive("$screen_content"), values, 0));
        final String content = selected.isEmpty() ? fallback : selected;
        final String reference = content.contains("@") ? content : content + "@" + content;
        final JsonObject root = session.expand(reference, new JsonObject(), values, null, null, 0);
        final boolean forceRenderBelow = screen != null && UiExpression.truth(resolveValue(screen.get("force_render_below"), values, 0));
        return new Resolution(root, Set.copyOf(session.requiredDefinitions), Set.copyOf(session.missingTemplates), forceRenderBelow);
    }

    private void loadFiles(final Map<String, byte[]> files, final boolean server) {
        this.loadDocuments(files, server, true);
    }

    private void finishLayer(final PendingLayer layer) {
        this.loadLayer(layer.files(), layer.textures(), layer.server(), layer.prepared().join());
        this.fonts.load(layer.fonts(), !layer.server());
    }

    private void loadLayer(final Map<String, byte[]> files, final Map<String, byte[]> textures, final boolean server) {
        this.loadLayer(files, textures, server, UiPreparedLayer.load(files, textures));
    }

    private void loadLayer(final Map<String, byte[]> files, final Map<String, byte[]> textures, final boolean server,
                           final UiPreparedLayer.Prepared prepared) {
        final Map<String, byte[]> orderedDocuments = new LinkedHashMap<>();
        for (final String path : files.keySet()) {
            final byte[] document = prepared.documents().get(path);
            if (document != null) {
                orderedDocuments.put(path, document);
            }
        }
        this.loadDocuments(orderedDocuments, server, false);
        UiTextures.merge(textures, prepared.textures(), this.textureFiles);
    }

    private void loadDocuments(final Map<String, byte[]> documents, final boolean server, final boolean normalize) {
        for (final Map.Entry<String, byte[]> file : documents.entrySet()) {
            final int limit = normalize ? MAX_FILE_BYTES : UiPreparedLayer.MAX_NORMALIZED_DOCUMENT_BYTES;
            if (!safePath(file.getKey()) || file.getValue().length > limit || !file.getKey().endsWith(".json")) {
                continue;
            }
            try {
                final JsonElement parsed = JsonParser.parseString(new String(file.getValue(), StandardCharsets.UTF_8));
                if (!parsed.isJsonObject()) {
                    continue;
                }
                final JsonObject document = parsed.getAsJsonObject();
                if (normalize) {
                    withoutOmittedArrayValues(document);
                }
                if (file.getKey().equals("ui/_global_variables.json")) {
                    document.entrySet().forEach(entry -> this.globals.put(entry.getKey(), entry.getValue()));
                    this.formattingColors.clear();
                    this.formattingColors.putAll(TextFormattingDefinitions.uiColors(this.globals));
                    continue;
                }
                final String declaredNamespace = string(document, "namespace");
                final String namespace = declaredNamespace.isEmpty() ? this.fileNamespaces.getOrDefault(file.getKey(), "") : declaredNamespace;
                if (namespace.isEmpty() || namespace.length() > 128) {
                    continue;
                }
                this.fileNamespaces.put(file.getKey(), namespace);
                for (final Map.Entry<String, JsonElement> entry : document.entrySet()) {
                    if (!entry.getValue().isJsonObject()) {
                        continue;
                    }
                    this.loadDefinition(file.getKey(), namespace, entry.getKey(), entry.getValue().getAsJsonObject(), server);
                }
                if (server) {
                    this.customizedFiles.add(file.getKey());
                }
            } catch (final RuntimeException malformed) {
                // A malformed unrelated UI file cannot activate an unused control.
            }
        }
    }

    /**
     * Bedrock's UI reader accepts a trailing comma before an array closes, and authored packs ship that form.
     * Gson's lenient reader instead inserts a null element for the omitted value, which no UI property or
     * control declaration can use. Removing it keeps one stray comma from rejecting every control in the file.
     */
    static void withoutOmittedArrayValues(final JsonElement element) {
        if (element.isJsonObject()) {
            element.getAsJsonObject().entrySet().forEach(entry -> withoutOmittedArrayValues(entry.getValue()));
        } else if (element.isJsonArray()) {
            final JsonArray array = element.getAsJsonArray();
            array.asList().removeIf(JsonElement::isJsonNull);
            array.forEach(JsonUiProgram::withoutOmittedArrayValues);
        }
    }

    private void loadDefinition(final String file, final String namespace, final String reference, final JsonObject declaration,
                                final boolean server) {
        final String[] name = reference.split("@", 2);
        final String identity = namespace + "." + name[0];
        final String parent = name.length == 2 ? (name[1].contains(".") ? name[1] : namespace + "." + name[1]) : null;
        final Map<String, JsonObject> local = this.fileDeclarations.computeIfAbsent(file, ignored -> new HashMap<>());
        final JsonObject lower = local.get(identity);
        JsonObject own = new JsonObject();
        if (lower != null) {
            for (final var entry : lower.entrySet()) {
                own.add(entry.getKey(), entry.getValue());
            }
        }
        for (final var entry : declaration.entrySet()) {
            own.add(entry.getKey(), entry.getValue());
        }
        JsonObject overlay = declaration;
        boolean consumed = false;
        // Native file-layer modifications edit a previous declaration's own arrays, before inheritance.
        // New declarations ignore them; declarations from another file are not that previous declaration.
        // Instance/path overrides still operate on their selected control during expansion.
        if (!name[0].contains("/") && declaration.has("modifications")) {
            this.recordReplacements(identity, declaration.get("modifications"));
            final JsonObject modified = own.deepCopy();
            try {
                applyModifications(modified);
                overlay = declaration.deepCopy();
                overlay.remove("modifications");
                if (lower != null) {
                    for (final JsonElement entry : declaration.getAsJsonArray("modifications")) {
                        final String array = string(entry.getAsJsonObject(), "array_name");
                        final String target = array.isEmpty() ? "controls" : array;
                        if (modified.has(target)) {
                            overlay.add(target, modified.get(target).deepCopy());
                        }
                    }
                    own = modified;
                } else {
                    own.remove("modifications");
                }
                consumed = true;
            } catch (final RuntimeException unsupported) {
                // Keep invalid/unsupported operations for resolution to reject, rather than admitting the scene.
            }
        }
        overlayDefinition(this.definitions, identity, parent, overlay, consumed);
        if (!server) {
            overlayDefinition(this.nativeDefinitions, identity, parent, overlay, consumed);
        }
        // Published declarations are immutable. Retain each file's own fields as views of those values,
        // rather than another complete copy of every built-in control tree. Modifications copy before editing.
        final JsonObject published = this.definitions.get(identity).value;
        boolean sameFields = own.size() == published.size();
        for (final var entry : own.entrySet()) {
            // A layered object holds lower fields that are not this file's own declaration.
            if (overlay.has(entry.getKey()) && !entry.getValue().isJsonObject()) {
                entry.setValue(published.get(entry.getKey()));
            }
            sameFields &= entry.getValue() == published.get(entry.getKey());
        }
        local.put(identity, sameFields ? published : own);
    }

    private static void overlayDefinition(final Map<String, Definition> definitions, final String identity,
                                          final String parent, final JsonObject declaration, final boolean consumed) {
        final Definition lower = definitions.get(identity);
        if (lower == null && definitions.size() >= MAX_DEFINITIONS) {
            throw new IllegalArgumentException("Too many UI definitions");
        }
        final JsonObject value = lower == null ? new JsonObject() : lower.value.deepCopy();
        if (consumed) {
            value.remove("modifications");
        }
        layer(value, declaration);
        definitions.put(identity, new Definition(value, parent != null ? parent : lower == null ? "" : lower.parent));
    }

    private List<String> definitionPaths(final String name) {
        final List<String> paths = new ArrayList<>();
        final Set<String> visited = new HashSet<>();
        String current = name;
        // Native inheritance stops at visited declarations, including self references.
        while (this.definitions.containsKey(current) && visited.add(current)) {
            paths.add(current);
            current = this.definitions.get(current).parent;
        }
        Collections.reverse(paths);
        return paths;
    }

    private Set<String> definitionPrefixes() {
        if (this.definitionPrefixes == null) {
            final Set<String> prefixes = new HashSet<>();
            for (final String path : this.definitions.keySet()) {
                for (int separator = path.indexOf('/'); separator >= 0; separator = path.indexOf('/', separator + 1)) {
                    prefixes.add(path.substring(0, separator));
                }
                prefixes.add(path);
            }
            this.definitionPrefixes = Set.copyOf(prefixes);
        }
        return this.definitionPrefixes;
    }

    private JsonObject template(final String name, final Set<String> required) {
        if (this.templates == null) {
            this.templates = inheritDefinitions(this.definitions);
        }
        if (required != null) {
            required.addAll(this.definitionPaths(name));
        }
        return templateCopy(this.templates.get(name));
    }

    private static Map<String, JsonObject> inheritDefinitions(final Map<String, Definition> definitions) {
        final Map<String, JsonObject> resolved = new LinkedHashMap<>();
        for (final var entry : definitions.entrySet()) {
            final JsonObject value = entry.getValue().value.deepCopy();
            final Set<String> visited = new HashSet<>();
            visited.add(entry.getKey());
            String parent = entry.getValue().parent;
            while (definitions.containsKey(parent) && visited.add(parent)) {
                final Definition ancestor = definitions.get(parent);
                final JsonObject inherited = resolved.getOrDefault(parent, ancestor.value);
                for (final var member : inherited.entrySet()) {
                    if (!member.getValue().isJsonNull() && !value.has(member.getKey())) {
                        value.add(member.getKey(), member.getValue().deepCopy());
                    }
                }
                // Native finalization reuses earlier completed declarations, including their nulls.
                if (resolved.containsKey(parent)) {
                    break;
                }
                parent = ancestor.parent;
            }
            resolved.put(entry.getKey(), value);
        }
        return Map.copyOf(resolved);
    }

    private static JsonObject templateCopy(final JsonObject definition) {
        if (definition == null) {
            return null;
        }
        final JsonObject result = definition.deepCopy();
        applyModifications(result);
        return result;
    }

    /**
     * A pack's declaration layers over the same control from lower packs object by object. BonfireMC redeclares
     * server_form.generated_contents with a factory that omits header and divider, and native 1.26.60.5 still
     * builds those rows from the vanilla control_ids. Arrays and other values replace the lower value.
     */
    static void layer(final JsonObject target, final JsonObject source) {
        for (final Map.Entry<String, JsonElement> entry : source.entrySet()) {
            final JsonElement lower = target.get(entry.getKey());
            if (lower != null && lower.isJsonObject() && entry.getValue().isJsonObject()) {
                final JsonObject merged = lower.getAsJsonObject().deepCopy();
                layer(merged, entry.getValue().getAsJsonObject());
                target.add(entry.getKey(), merged);
            } else {
                target.add(entry.getKey(), entry.getValue().deepCopy());
            }
        }
    }

    private static void merge(final JsonObject target, final JsonObject source) {
        for (final Map.Entry<String, JsonElement> entry : source.entrySet()) {
            // Native controls arrays replace their inherited array. They are not concatenated.
            target.add(entry.getKey(), entry.getValue().deepCopy());
        }
    }

    private static void applyModifications(final JsonObject control) {
        final JsonArray modifications = control.getAsJsonArray("modifications");
        if (modifications == null) {
            return;
        }
        for (final JsonElement entry : modifications) {
            final JsonObject modification = entry.getAsJsonObject();
            // A modification that names only its target control edits the controls array.
            final String declaredName = string(modification, "array_name");
            final String name = declaredName.isEmpty() ? "controls" : declaredName;
            final String operation = string(modification, "operation");
            if (operation.equals("remove")) {
                removeModificationTarget(control, name, modification);
                continue;
            }
            final boolean relative = Set.of("insert_after", "insert_before", "replace").contains(operation);
            if (!relative && !operation.equals("insert_back") && !operation.equals("insert_front")) {
                throw new IllegalArgumentException("Unsupported UI array modification: " + operation);
            }
            final JsonArray inherited = control.has(name) ? control.getAsJsonArray(name) : new JsonArray();
            final JsonElement value = modification.get("value");
            final List<JsonElement> inserted = value.isJsonArray() ? value.getAsJsonArray().asList() : List.of(value);
            if (inherited.size() + inserted.size() > MAX_NODES) {
                throw new IllegalArgumentException("UI array modification exceeds limits");
            }
            // Relative operations place the value at the first entry their control_name or where object selects.
            final int target = relative ? modificationTarget(inherited, modification) : -1;
            if (relative && target < 0) {
                continue;
            }
            final JsonArray result = new JsonArray();
            if (operation.equals("insert_front")) {
                inserted.forEach(item -> result.add(item.deepCopy()));
            }
            for (int index = 0; index < inherited.size(); index++) {
                if (index == target && operation.equals("insert_before")) {
                    inserted.forEach(item -> result.add(item.deepCopy()));
                }
                if (index == target && operation.equals("replace")) {
                    inserted.forEach(item -> result.add(item.deepCopy()));
                    continue;
                }
                result.add(inherited.get(index).deepCopy());
                if (index == target && operation.equals("insert_after")) {
                    inserted.forEach(item -> result.add(item.deepCopy()));
                }
            }
            if (operation.equals("insert_back")) {
                inserted.forEach(item -> result.add(item.deepCopy()));
            }
            control.add(name, result);
        }
        control.remove("modifications");
    }

    /**
     * Removes the first entry that a control name or where object selects. Remaining entries keep their
     * identities and order. A target absent from the inherited array leaves it unchanged.
     */
    private static void removeModificationTarget(final JsonObject control, final String name, final JsonObject modification) {
        final JsonElement array = control.get(name);
        if (array == null || !array.isJsonArray()) {
            modificationTarget(new JsonArray(), modification);
            return;
        }
        final int index = modificationTarget(array.getAsJsonArray(), modification);
        if (index >= 0) {
            array.getAsJsonArray().remove(index);
        }
    }

    /** The first entry a modification's control_name or where object selects, or -1. */
    private static int modificationTarget(final JsonArray entries, final JsonObject modification) {
        final String controlName = string(modification, "control_name");
        final JsonElement declaredWhere = modification.get("where");
        final JsonObject where = declaredWhere != null && declaredWhere.isJsonObject() && !declaredWhere.getAsJsonObject().isEmpty()
                ? declaredWhere.getAsJsonObject() : null;
        if (controlName.isEmpty() == (where == null)) {
            throw new IllegalArgumentException("UI array modification needs exactly one control_name or where target");
        }
        for (int index = 0; index < entries.size(); index++) {
            final JsonElement candidate = entries.get(index);
            if (!candidate.isJsonObject()) {
                continue;
            }
            final JsonObject object = candidate.getAsJsonObject();
            final boolean matches = controlName.isEmpty()
                    ? where.entrySet().stream()
                    .allMatch(field -> field.getValue().equals(object.get(field.getKey())))
                    : object.size() == 1 && controlName.equals(object.keySet().iterator().next().split("@", 2)[0]);
            if (matches) {
                return index;
            }
        }
        return -1;
    }

    private static void declarations(final JsonObject control, final Map<String, JsonElement> values) {
        for (final Map.Entry<String, JsonElement> entry : control.entrySet()) {
            if (entry.getKey().startsWith("$")) {
                final String key = entry.getKey();
                if (entry.getValue().isJsonPrimitive() && key.equals(entry.getValue().getAsString())) {
                    continue; // A self-forwarding declaration retains its enclosing exact value or default.
                }
                // Keep defaults separate: an exact value in any enclosing scope takes precedence.
                values.put(key, entry.getValue());
            }
        }
        if (control.has("variables")) {
            final JsonElement variableSets = control.get("variables");
            final List<JsonElement> sets = variableSets.isJsonArray() ? variableSets.getAsJsonArray().asList() : List.of(variableSets);
            for (final JsonElement set : sets) {
                final JsonObject variables = set.getAsJsonObject();
                if (!variables.has("requires") || UiExpression.truth(resolveValue(variables.get("requires"), values, 0))) {
                    variables.entrySet().stream().filter(entry -> entry.getKey().startsWith("$"))
                            .forEach(entry -> values.put(entry.getKey(), entry.getValue()));
                }
            }
        }
    }

    static JsonElement resolveValue(final JsonElement value, final Map<String, JsonElement> values, final int depth) {
        return resolveValue(value, values, depth, false);
    }

    /** Property data expands variables and expressions but retains binding names and aggregate values. */
    private static JsonElement resolveValue(final JsonElement value, final Map<String, JsonElement> values, final int depth, final boolean propertyData) {
        if (depth > 32) {
            throw new IllegalArgumentException("Recursive UI variable");
        }
        if (value == null || value.isJsonNull()) {
            return JsonNull.INSTANCE;
        }
        if (value.isJsonArray() && !propertyData) {
            final JsonArray result = new JsonArray();
            for (final JsonElement entry : value.getAsJsonArray()) {
                result.add(resolveValue(entry, values, depth + 1));
            }
            return result;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return value.deepCopy();
        }
        final String text = value.getAsString();
        if (text.startsWith("$") || !propertyData && text.startsWith("#")) {
            final JsonElement source = values.containsKey(text) ? values.get(text) : values.get(text + "|default");
            if (source == null) {
                return JsonNull.INSTANCE;
            }
            if (text.startsWith("#")) {
                return source; // Binding data is literal, even when a player label starts with an operator.
            }
            if (source == value) {
                throw new IllegalArgumentException("Recursive UI variable " + text);
            }
            return resolveValue(source, values, depth + 1, propertyData);
        }
        if (text.startsWith("(")) {
            return UiExpression.evaluate(text, key -> resolveValue(new JsonPrimitive(key), values, depth + 1));
        }
        return value;
    }

    static String bindingName(final JsonObject binding, final String key, final Map<String, JsonElement> values) {
        String name = string(binding, key);
        for (int depth = 0; name.startsWith("$") || name.startsWith("("); depth++) {
            if (depth >= 32) {
                throw new IllegalArgumentException("Recursive UI binding name");
            }
            if (name.startsWith("(")) {
                // Vanilla dropdowns name their source control as ($dropdown_name); variables are fixed at creation.
                final boolean[] runtime = {false};
                final JsonElement value = UiExpression.evaluate(name, reference -> {
                    if (reference.startsWith("$") && (values.containsKey(reference) || values.containsKey(reference + "|default"))) {
                        return values.containsKey(reference) ? values.get(reference) : values.get(reference + "|default");
                    }
                    runtime[0] = true;
                    return JsonNull.INSTANCE;
                });
                return runtime[0] || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() ? name : value.getAsString();
            }
            final JsonElement value = values.containsKey(name) ? values.get(name) : values.get(name + "|default");
            name = UiExpression.text(value);
        }
        return name;
    }

    /**
     * Reads a binding's source the way native reads {@code binding_name} and {@code source_property_name}. A source is a
     * {@code #} property or an expression that reads one. Native evaluates a constant expression once and reads a string
     * result again as the source. Any other constant result or plain name selects no source, so the binding never updates
     * its target and the authored default remains.
     */
    static String bindingSource(final JsonObject binding, final Map<String, JsonElement> values) {
        String source = string(binding, binding.has("source_property_name") ? "source_property_name" : "binding_name");
        for (int depth = 0; ; depth++) {
            if (depth >= 32) {
                throw new IllegalArgumentException("Recursive UI binding source");
            }
            if (source.startsWith("$")) {
                source = UiExpression.text(values.containsKey(source) ? values.get(source) : values.get(source + "|default"));
                continue;
            }
            if (!source.startsWith("(")) {
                return source.startsWith("#") ? source : "";
            }
            final boolean[] referenced = {false};
            final boolean[] variables = {false};
            final JsonElement value;
            try {
                value = UiExpression.evaluate(source, key -> {
                    // Variables are fixed when the control is created, as in vanilla's ('#' + $dropdown_name).
                    final JsonElement variable = key.startsWith("$")
                            ? values.containsKey(key) ? values.get(key) : values.get(key + "|default") : null;
                    // A variable naming a property, such as CubeCraft's $button_text = "#form_button_text", reads
                    // that property when the binding updates.
                    if (variable != null && !(variable.isJsonPrimitive() && variable.getAsJsonPrimitive().isString()
                            && (variable.getAsString().startsWith("#") || variable.getAsString().startsWith("$")))) {
                        variables[0] = true;
                        return variable;
                    }
                    referenced[0] = true;
                    return JsonNull.INSTANCE;
                });
            } catch (final IllegalArgumentException probeFailure) {
                // The probe reads every reference as null; (#value / $divisor) then divides zero by zero. The real
                // evaluation supplies those values, so a referencing source is never a constant.
                if (referenced[0]) {
                    return source;
                }
                throw probeFailure;
            }
            if (referenced[0]) {
                return source;
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                // A variable-only value such as ($count * 1) still binds through the expression itself.
                return variables[0] ? source : "";
            }
            source = value.getAsString();
        }
    }

    private static String substitute(final String reference, final Map<String, JsonElement> values) {
        String result = reference;
        int search = 0;
        for (int count = 0; count < 32; count++) {
            final int start = result.indexOf('$', search);
            if (start < 0) {
                break;
            }
            int end = start + 1;
            while (end < result.length() && (Character.isLetterOrDigit(result.charAt(end)) || result.charAt(end) == '_')) {
                end++;
            }
            final String replacement = UiExpression.text(resolveValue(new JsonPrimitive(result.substring(start, end)), values, 0));
            if (replacement.isEmpty()) {
                // Instance names are opaque identities. An unresolved instance name does not change its explicit template.
                if (result.indexOf('@') >= end) {
                    search = end;
                    continue;
                }
                throw new IllegalArgumentException("Missing UI control variable " + result.substring(start, end));
            }
            result = result.substring(0, start) + replacement + result.substring(end);
            search = start;
        }
        return result.startsWith("@") ? result.substring(1) : result;
    }

    /** Whether an accepted declaration, such as hud.root_panel/sidebar, sets its control ignored. */
    public boolean ignores(final String name) {
        final Definition definition = this.definitions.get(name);
        return definition != null && definition.value.has("ignored")
                && UiExpression.truth(resolveValue(definition.value.get("ignored"), this.globals, 0));
    }

    private void recordReplacements(final String identity, final JsonElement modifications) {
        if (!modifications.isJsonArray()) {
            return;
        }
        for (final JsonElement entry : modifications.getAsJsonArray()) {
            if (!entry.isJsonObject() || !"replace".equals(string(entry.getAsJsonObject(), "operation"))) {
                continue;
            }
            final String target = string(entry.getAsJsonObject(), "control_name");
            JsonElement value = entry.getAsJsonObject().get("value");
            if (value != null && value.isJsonArray() && value.getAsJsonArray().size() == 1) {
                value = value.getAsJsonArray().get(0);
            }
            if (!target.isEmpty() && value != null && value.isJsonObject() && value.getAsJsonObject().size() == 1) {
                this.replacedControls.put(identity + "/" + target, value.getAsJsonObject().keySet().iterator().next());
            }
        }
    }

    /**
     * The template the HUD hosts as its sidebar. Vanilla declares "sidebar@scoreboard.scoreboard_sidebar" in
     * hud.root_panel; an accepted pack can replace that control, as HugoSMP's does with its own icon sidebar.
     * Returns null when the replacement is an inline control without a template.
     */
    public String hudSidebarTemplate() {
        String name = "sidebar";
        String key = null;
        for (int depth = 0; depth < 16; depth++) {
            final String next = this.replacedControls.get("hud.root_panel/" + name);
            if (next == null) {
                break;
            }
            key = next;
            name = next.split("@", 2)[0];
        }
        if (key == null) {
            return HUD_SIDEBAR;
        }
        final String[] parts = key.split("@", 2);
        return parts.length != 2 ? null : parts[1].contains(".") ? parts[1] : "hud." + parts[1];
    }

    /** Whether the program declares a control with this namespaced name. */
    public boolean defines(final String name) {
        return this.definitions.containsKey(name);
    }

    public static String builtinIdentity() {
        // Include image, font and shared-image conversion revisions in the converted-pack cache identity.
        return "9:" + Builtins.IDENTITY;
    }

    public static String textureId(final String path) {
        if (!safePath(path)) {
            throw new IllegalArgumentException("Invalid UI texture");
        }
        try {
            // Native paths are case-sensitive and permit characters Java identifiers reject.
            // Hash the normalized source name, keeping references and converted bytes identical.
            return "viabedrock:textures/server_ui/" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(textureBasename(path).getBytes(StandardCharsets.UTF_8))) + (path.endsWith(".jpg") ? ".jpg" : ".png");
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private String resolvedTextureId(final String path) {
        final String basename = textureBasename(path);
        final boolean jpeg = this.textureFiles.containsKey(basename + ".jpg");
        return textureId(basename + (jpeg ? ".jpg" : ".png"));
    }

    private JsonObject textureMetadata(final String texture) {
        final byte[] metadata = this.textureFiles.get(textureBasename(texture) + ".json");
        if (metadata == null) {
            return null;
        }
        try {
            final JsonElement parsed = JsonParser.parseString(new String(metadata, StandardCharsets.UTF_8));
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (final JsonParseException malformed) {
            // Optional slicing metadata must not suppress a valid image or its entire screen.
            return null;
        }
    }

    private static String textureBasename(final String path) {
        return path.replaceAll("\\.(png|jpg|tga)$", "");
    }

    private static List<String> loadedPaths(final ResourcePack pack) {
        final Set<String> result = new LinkedHashSet<>(Builtins.PATHS);
        result.addAll(HOST_FILES);
        addDeclaredPaths(result, pack.content().get("ui/_ui_defs.json"));
        return List.copyOf(result);
    }

    private static void addDeclaredPaths(final Set<String> result, final byte[] definitions) {
        if (definitions == null || definitions.length > MAX_FILE_BYTES) {
            return;
        }
        try {
            final JsonArray paths = JsonParser.parseString(new String(definitions, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("ui_defs");
            if (paths == null || paths.size() > 512) {
                return;
            }
            for (final JsonElement path : paths) {
                if (path.isJsonPrimitive() && path.getAsJsonPrimitive().isString()
                        && safePath(path.getAsString()) && path.getAsString().startsWith("ui/")) {
                    result.add(path.getAsString());
                }
            }
        } catch (final RuntimeException malformed) {
            // Invalid declarations never activate files through a directory scan.
        }
    }

    /** The bundled UI layer below every accepted pack. Callers must not modify the returned arrays. */
    static Map<String, byte[]> builtinFiles() {
        return Builtins.FILES;
    }

    private static Map<String, byte[]> readBuiltinFiles() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        try (InputStream source = JsonUiProgram.class.getResourceAsStream("/assets/viabedrock/builtin_ui.zip")) {

            if (source == null) {
                return files;
            }
            try (ZipInputStream zip = new ZipInputStream(source)) {
                int total = 0;
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    if (entry.isDirectory() || !safePath(entry.getName()) || files.size() >= 4096) {
                        continue;
                    }
                    final byte[] bytes = zip.readNBytes(16 * MAX_FILE_BYTES + 1);
                    total += bytes.length;
                    if (bytes.length > 16 * MAX_FILE_BYTES || total > 64 * MAX_FILE_BYTES) {
                        throw new IOException("Bundled UI exceeds limits");
                    }
                    files.put(entry.getName(), bytes);
                }
            }
        } catch (final IOException malformed) {
            files.clear();
        }
        return files;
    }

    static boolean safePath(final String path) {
        if (path.isEmpty() || path.length() > 256 || path.contains("..") || path.startsWith("/")
                || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0) {
            return false;
        }
        // Native resource names are UTF-8. Converted identifiers hash the original name.
        return path.codePoints().noneMatch(value -> Character.isISOControl(value) || Character.getType(value) == Character.SURROGATE);
    }

    /** Native uses backup_font_type when the requested font family is not available. */
    String fontType(final String declared, final String backup) {
        if (this.usableFont(declared)) {
            return declared;
        }
        return backup.isEmpty() || !this.usableFont(backup) ? declared : backup;
    }

    private boolean usableFont(final String name) {
        return name.isEmpty() || name.equals("default") || name.equals("smooth") || name.equals("rune")
                || name.equals("unicode") || this.fonts.id(name) != null;
    }

    static String string(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private final class Session {

        private final UiBindings bindings;
        private final Set<String> requiredDefinitions = new LinkedHashSet<>();
        private final Set<String> missingTemplates = new LinkedHashSet<>();
        private final Map<String, JsonElement> initial = new HashMap<>(JsonUiProgram.this.globals);
        private Map<String, Map<String, JsonElement>> controls = new HashMap<>();
        private Map<String, JsonElement> factoryProperties = Map.of();
        private final Map<CollectionKey, UiBindings.Collection> collections = new HashMap<>();
        private final Map<UiBindings.Scope, UiBindings.Collection> generatedCollections = new IdentityHashMap<>();
        private final Map<UiBindings.Scope, Map<EngineKey, Map<String, JsonElement>>> engines = new IdentityHashMap<>();
        // Named controls under each expanding parent, in pre-order, for bindings that resolve their sibling scope.
        private final Deque<Map<String, Map<String, JsonElement>>> siblingScopes = new ArrayDeque<>();
        private final Deque<BindingControl> bindingControls = new ArrayDeque<>();
        private int nodes;

        private Session(final UiBindings bindings) {
            this.bindings = bindings;
            this.initial.putAll(bindings.globals());
        }

        private UiBindings.Collection collection(final String name, final UiBindings.Scope parent) {
            for (UiBindings.Scope candidate = parent; candidate != null; candidate = candidate.parent()) {
                if (name.equals(candidate.collection()) && this.generatedCollections.containsKey(candidate)) {
                    return this.generatedCollections.get(candidate);
                }
            }
            return this.controllerCollection(name, this.controllerScope(parent));
        }

        private UiBindings.Collection controllerCollection(final String name, final UiBindings.Scope parent) {
            return this.collections.computeIfAbsent(new CollectionKey(name, parent), key -> this.bindings.collection(key.name, key.parent));
        }

        private UiBindings.Scope controllerScope(final UiBindings.Scope scope) {
            if (scope == null) {
                return null;
            }
            final UiBindings.Scope parent = this.controllerScope(scope.parent());
            if (this.generatedCollections.containsKey(scope)) {
                return parent;
            }
            final UiBindings.Collection entries = this.controllerCollection(scope.collection(), parent);
            return scope.index() >= 0 && scope.index() < entries.entries().size()
                    ? new UiBindings.Scope(scope.collection(), scope.index(), parent) : null;
        }

        private UiBindings.Scope scope(final String collection, final int index, final UiBindings.Scope parent, final UiBindings.Scope context) {
            final String name = collection.isEmpty() ? this.bindings.defaultCollection() : collection;
            final UiBindings.Collection entries = this.collection(name, this.bindings.ownsCollection(name) ? parent : context);
            if (index < 0 || index >= entries.entries().size()) {
                return null;
            }
            final UiBindings.Scope selected = new UiBindings.Scope(name, index, parent);
            if (!this.bindings.ownsCollection(name)) {
                this.generatedCollections.put(selected, entries);
            }
            return selected;
        }

        /** Controller values are fixed for one resolve, so each scope and collection reads them once. */
        private Map<String, JsonElement> engine(final UiBindings.Scope scope, final String collection, final boolean details) {
            return this.engines.computeIfAbsent(scope, ignored -> new HashMap<>())
                    .computeIfAbsent(new EngineKey(collection, details), key -> this.resolveEngine(scope, key.collection(), key.details()));
        }

        private Map<String, JsonElement> resolveEngine(final UiBindings.Scope scope, final String collection, final boolean details) {
            if (collection.isEmpty()) {
                final Map<String, JsonElement> values = new HashMap<>(this.bindings.bindings(this.controllerScope(scope)));
                if (scope != null && this.generatedCollections.containsKey(scope)) {
                    values.put("#collection_index", new JsonPrimitive(scope.index()));
                }
                return values;
            }
            for (UiBindings.Scope candidate = scope; !details && candidate != null; candidate = candidate.parent()) {
                if (candidate.collection().equals(collection)) {
                    if (this.generatedCollections.containsKey(candidate)) {
                        final Map<String, JsonElement> values = new HashMap<>(this.bindings.globals());
                        values.putAll(this.generatedCollections.get(candidate).entries().get(candidate.index()));
                        return values;
                    }
                    return this.bindings.bindings(this.controllerScope(candidate));
                }
            }
            final UiBindings.Collection entries = this.collection(collection, scope);
            final Map<String, JsonElement> values = new HashMap<>(this.bindings.globals());
            values.putAll(entries.details());
            return values;
        }

        private JsonObject expand(final String reference, final JsonObject overrides,
                                  final Map<String, JsonElement> inherited, final UiBindings.Scope scope, final ManualGrid parentGrid, final int depth) {
            if (++this.nodes > MAX_SCENE_NODES || depth > 64) {
                throw new IllegalArgumentException("UI scene exceeds limits");
            }
            final String resolvedName = substitute(reference, inherited);
            final String[] parts = resolvedName.split("@", 2);
            final String name = parts[0];
            final String declaredBase = parts.length == 2 ? parts[1] : name;
            final String baseName = parts.length == 2 && !declaredBase.contains(".")
                    ? UiExpression.text(inherited.get("$__namespace")) + "." + declaredBase : declaredBase;
            final JsonObject base = JsonUiProgram.this.template(baseName, this.requiredDefinitions);
            if (base == null && parts.length == 2) {
                throw new MissingControlException(baseName);
            }
            JsonObject control = base == null ? new JsonObject() : base;
            merge(control, overrides);
            String namespace = base != null && baseName.contains(".") ? baseName.substring(0, baseName.indexOf('.')) : "";
            List<String> templatePaths = JsonUiProgram.this.definitionPaths(baseName);
            final Set<String> instancePaths = new LinkedHashSet<>();
            final JsonElement ancestors = inherited.get("$__definition_paths");
            if (!name.isEmpty() && ancestors != null && ancestors.isJsonArray()) {
                for (final JsonElement ancestor : ancestors.getAsJsonArray()) {
                    final String path = ancestor.getAsString() + "/" + name;
                    // Descendants only extend these paths, so one that leads to no declaration never matches.
                    if (!JsonUiProgram.this.definitionPrefixes().contains(path)) {
                        continue;
                    }
                    instancePaths.add(path);
                    final Definition definition = JsonUiProgram.this.definitions.get(path);
                    if (definition == null || overrides.has(PATHS_APPLIED)) {
                        continue;
                    }
                    this.requiredDefinitions.add(path);
                    if (definition.parent.isEmpty()) {
                        merge(control, definition.value);
                    } else {
                        control = JsonUiProgram.this.template(definition.parent, this.requiredDefinitions);
                        merge(control, overrides);
                        merge(control, definition.value);
                        templatePaths = JsonUiProgram.this.definitionPaths(definition.parent);
                        namespace = definition.parent.substring(0, definition.parent.indexOf('.'));
                    }
                }
            }
            applyModifications(control);
            final UiBindingValues values = new UiBindingValues(inherited);
            values.put("$__instance_path", new JsonPrimitive(UiExpression.text(inherited.get("$__instance_path")) + "/" + name));
            final Set<String> paths = new LinkedHashSet<>(templatePaths);
            paths.addAll(instancePaths);
            if (paths.size() > MAX_NODES) {
                throw new IllegalArgumentException("UI definition path scope exceeds limits");
            }
            final JsonArray pathScope = new JsonArray();
            paths.forEach(pathScope::add);
            values.put("$__definition_paths", pathScope);
            if (!namespace.isEmpty()) {
                values.put("$__namespace", new JsonPrimitive(namespace));
            }
            values.put("#visible", new JsonPrimitive(true));
            final boolean parentVisible = !inherited.containsKey("$__effective_visible")
                    || UiExpression.truth(inherited.get("$__effective_visible"));
            values.put("#enabled", new JsonPrimitive(true));
            declarations(control, values);
            if (control.has("collection_name")) {
                values.put("$__collection_name", resolveValue(control.get("collection_name"), values, 0));
            }
            final JsonElement collectionIndex = resolveValue(control.get("collection_index"), values, 0);
            final UiBindings.Scope selectedScope;
            if (parentGrid != null) {
                if (UiExpression.truth(resolveValue(control.get("ignored"), inherited, 0))) {
                    return null;
                }
                final int[] position = integerPair(resolveValue(control.get("grid_position"), values, 0), "grid position");
                final int index;
                try {
                    index = Math.addExact(Math.multiplyExact(parentGrid.columns, position[1]), position[0]);
                } catch (final ArithmeticException overflow) {
                    throw new IllegalArgumentException("UI grid index exceeds its range", overflow);
                }
                final UiBindings.Scope parent = scope != null && parentGrid.collection.equals(scope.collection()) ? scope.parent() : scope;
                selectedScope = this.scope(parentGrid.collection, index, parent, scope);
                if (selectedScope == null) {
                    throw new IllegalArgumentException("Manual UI grid index is outside its collection");
                }
            } else if (control.has("collection_index")) {
                if (!collectionIndex.isJsonPrimitive() || !collectionIndex.getAsJsonPrimitive().isNumber()
                        || collectionIndex.getAsDouble() != collectionIndex.getAsInt()) {
                    throw new IllegalArgumentException("Invalid UI collection index");
                }
                final String collection = control.has("collection_name")
                        ? UiExpression.text(resolveValue(control.get("collection_name"), values, 0))
                        : values.containsKey("$__collection_name") ? UiExpression.text(values.get("$__collection_name"))
                        : scope == null ? this.bindings.defaultCollection() : scope.collection();
                final UiBindings.Scope parent = scope != null && collection.equals(scope.collection()) ? scope.parent() : scope;
                selectedScope = this.scope(collection, collectionIndex.getAsInt(), parent, scope);
            } else {
                selectedScope = scope;
            }
            this.bindings.variables(this.controllerScope(scope)).keySet().forEach(values::remove);
            values.putAll(this.bindings.variables(this.controllerScope(selectedScope)));
            if (selectedScope != null && this.generatedCollections.containsKey(selectedScope)) {
                values.put("#collection_index", new JsonPrimitive(selectedScope.index()));
            }
            if (control.has("collection_length")) {
                values.put("#collection_length", resolveValue(control.get("collection_length"), values, 0));
            }
            values.put("#visible", control.has("visible") ? resolveValue(control.get("visible"), values, 0) : new JsonPrimitive(true));
            values.put("#enabled", control.has("enabled") ? resolveValue(control.get("enabled"), values, 0) : new JsonPrimitive(true));
            // Native render bindings belong to the current control, not the inherited binding scope.
            values.put("#alpha", control.has("alpha") ? resolveValue(control.get("alpha"), values, 0) : new JsonPrimitive(1));
            values.put("#propagateAlpha", control.has("propagate_alpha")
                    ? resolveValue(control.get("propagate_alpha"), values, 0) : new JsonPrimitive(false));
            final Set<String> bound = this.bind(control, name, values, selectedScope);
            final String componentAlias = UiExpression.text(resolveValue(control.get("toggle_view_binding_name"), values, 0));
            final var componentState = this.bindings.controlBindings(componentAlias.isEmpty() ? name : componentAlias);
            values.putAll(componentState);
            bound.addAll(componentState.keySet());
            final boolean visible = parentVisible && UiExpression.truth(values.get("#visible"));
            values.put("$__effective_visible", new JsonPrimitive(visible));
            final Map<String, JsonElement> registered = values.snapshot();
            this.controls.put(name, registered);
            for (final Map<String, Map<String, JsonElement>> siblings : this.siblingScopes) {
                siblings.putIfAbsent(name, registered);
            }
            final String toggleAlias = UiExpression.text(resolveValue(control.get("toggle_view_binding_name"), values, 0));
            if (!toggleAlias.isEmpty()) {
                this.controls.put(toggleAlias, registered);
            }
            // Native evaluates ignored before the control's own variables apply, including its own |default ones.
            if (UiExpression.truth(resolveValue(control.get("ignored"), inherited, 0))) {
                return null;
            }
            final boolean stateBranch = UiExpression.truth(inherited.get("$__state_branch"));
            final JsonObject node = new JsonObject();
            node.addProperty("name", name);
            for (final Map.Entry<String, JsonElement> entry : control.entrySet()) {
                if (entry.getKey().startsWith("$") || UNRESOLVED_CONTROL_KEYS.contains(entry.getKey())) {
                    continue;
                }
                node.add(entry.getKey(), resolveValue(entry.getValue(), values, 0, entry.getKey().equals("text_box_name")));
            }
            for (int index = 0; index < BOUND_PROPERTIES.size(); index++) {
                final String property = BOUND_PROPERTIES.get(index);
                final String key = BOUND_PROPERTY_KEYS.get(index);
                // Check the node-local conditions before searching the inherited binding layers.
                if ((bound.contains(key)
                        || property.equals("collection_length") && control.has(property)
                        || ALWAYS_BOUND_PROPERTIES.contains(property)) && values.containsKey(key)) {
                    final JsonElement authored = control.get(property);
                    if (property.equals("text") && authored != null && authored.isJsonPrimitive()
                            && authored.getAsJsonPrimitive().isString()
                            && Set.of('#', '$', '(').contains(authored.getAsString().isEmpty() ? ' ' : authored.getAsString().charAt(0))) {
                        // #text can be an intermediate event value; the declared expression owns the caption.
                        continue;
                    }
                    final JsonElement value = values.get(key);
                    node.add(property, property.equals("collection_length") && value.isJsonArray()
                            ? new JsonPrimitive(value.getAsJsonArray().size()) : value);
                }
            }
            node.add("propagate_alpha", values.get("#propagateAlpha"));
            if (!bound.isEmpty()) {
                final JsonObject eventProperties = new JsonObject();
                for (final String property : bound) {
                    eventProperties.add(property, values.get(property));
                }
                node.add("property_bag", eventProperties);
            }
            node.addProperty("visible", visible);
            if (stateBranch) {
                node.addProperty("visible_when_active", UiExpression.truth(values.get("#visible")));
            }
            if (!node.has("type")) {
                node.addProperty("type", "panel");
            }
            // A native dropdown control is a toggle whose checked state shows its dropdown content.
            // Vanilla settings_common.option_dropdown, used by CubeCraft's custom forms, declares this type.
            if ("dropdown".equals(string(node, "type"))) {
                node.addProperty("type", "toggle");
            }
            if (!Set.of("image", "button", "toggle").contains(string(node, "type"))) {
                node.remove("texture");
                node.remove("texture_file_system");
            }
            if ("grid".equals(string(node, "type")) && control.has("grid_dimension_binding")) {
                final JsonElement dimensions = resolveValue(control.get("grid_dimension_binding"), values, 0);
                if (!dimensions.isJsonArray()) {
                    throw new IllegalArgumentException("Missing UI grid dimension binding");
                }
                integerPair(dimensions, "bound grid dimensions");
                node.add("grid_dimensions", dimensions);
            }
            if (node.has("texture")) {
                final String texture = UiExpression.text(node.get("texture"));
                if (FormBindings.LOADING_TEXTURE.equals(texture) && "url".equals(string(node, "texture_file_system"))) {
                    // A pending URL image draws nothing; authored loading indicators bind to this value.
                    node.remove("texture");
                    node.remove("texture_file_system");
                } else if (!texture.isEmpty() && "url".equals(string(node, "texture_file_system"))) {
                    final URI source = URI.create(texture);
                    if (texture.length() > 8192 || !"https".equalsIgnoreCase(source.getScheme())
                            || source.getHost() == null || source.getUserInfo() != null || source.getFragment() != null) {
                        throw new IllegalArgumentException("Unsupported UI texture URL");
                    }
                } else if (!texture.isEmpty() && safePath(texture)) {
                    node.addProperty("texture", JsonUiProgram.this.resolvedTextureId(texture));
                    final JsonObject properties = JsonUiProgram.this.textureMetadata(texture);
                    if (properties != null) {
                        if (properties.has("meta") && !properties.get("meta").isJsonNull()) {
                            node.add("aseprite", UiAsepriteMetadata.resolve(properties));
                        } else {
                            for (final String property : List.of("nineslice_size", "base_size")) {
                                if (properties.has(property)) {
                                    node.add(property, properties.get(property));
                                }
                            }
                        }
                    }
                } else if (!texture.isEmpty()) {
                    throw new IllegalArgumentException("Unsupported UI texture path");
                }
            }
            final JsonArray animationRoots = new JsonArray();
            final JsonArray animationTracks = new JsonArray();
            final Map<String, Integer> animationIndices = new LinkedHashMap<>();
            for (final String property : List.of("alpha", "offset", "size", "color", "uv")) {
                final JsonElement animationReference = node.get(property);
                if (animationReference != null && animationReference.isJsonPrimitive() && animationReference.getAsJsonPrimitive().isString()
                        && animationReference.getAsString().startsWith("@")) {
                    final int root = this.animation(animationReference.getAsString(), values, animationTracks, animationIndices);
                    if (!animationRoots.asList().contains(new JsonPrimitive(root))) {
                        animationRoots.add(root);
                    }
                    // The runtime owns the animated value. Retain normal defaults before its first sample.
                    node.remove(property);
                }
            }
            if (node.has("anims") && node.get("anims").isJsonArray()) {
                for (final JsonElement animationReference : node.getAsJsonArray("anims")) {
                    if (!animationReference.isJsonPrimitive() || !animationReference.getAsJsonPrimitive().isString()) {
                        // Vanilla anims arrays contain only "@namespace.name" references. An authored inline object
                        // has no verified native meaning, so this control stays static instead of rejecting the scene.
                        continue;
                    }
                    final int trackCount = animationTracks.size();
                    try {
                        final int root = this.animation(animationReference.getAsString(), values, animationTracks, animationIndices);
                        if (!animationRoots.asList().contains(new JsonPrimitive(root))) {
                            animationRoots.add(root);
                        }
                    } catch (final MissingControlException missing) {
                        while (animationTracks.size() > trackCount) {
                            animationTracks.remove(animationTracks.size() - 1);
                        }
                        animationIndices.values().removeIf(index -> index >= trackCount);
                        this.missingTemplates.add(missing.getMessage());
                    }
                }
            }
            if (!animationRoots.isEmpty()) {
                final JsonObject program = new JsonObject();
                program.add("roots", animationRoots);
                program.add("tracks", animationTracks);
                node.add("animation_program", program);
            }
            final String textProperty = "label".equals(string(node, "type")) ? "text"
                    : "custom".equals(string(node, "type")) && "hover_text_renderer".equals(string(node, "renderer")) ? "hover_text" : "";
            if (!textProperty.isEmpty() && node.has(textProperty) && !node.get(textProperty).isJsonNull()) {
                String text = UiExpression.text(node.get(textProperty));
                if (!node.has("localize") || UiExpression.truth(node.get("localize"))) {
                    text = JsonUiProgram.this.translator.apply(text);
                }
                final int terminator = text.indexOf(0);
                if (terminator >= 0) {
                    text = text.substring(0, terminator);
                }
                node.addProperty(textProperty, text);
                node.addProperty("localize", false);
                node.add(textProperty + "_component", TextUtil.textComponentToGson(TextUtil.stringToTextComponent(text, JsonUiProgram.this.formattingColors)));
            }
            node.remove("font_origin_scale");
            final String fontType = JsonUiProgram.this.fontType(string(node, "font_type"), string(node, "backup_font_type"));
            final String font = JsonUiProgram.this.fonts.id(fontType, string(node, textProperty));
            if (font != null) {
                node.addProperty("font", font);
                if (font.equals(JsonUiProgram.this.fonts.id(fontType))) {
                    node.addProperty("font_origin_scale", UiFonts.TTF_DISPLAY_SCALE);
                }
                final Double lineHeight = JsonUiProgram.this.fonts.lineHeight(fontType);
                if (lineHeight != null && font.equals(JsonUiProgram.this.fonts.id(fontType))) {
                    node.addProperty("font_line_height", lineHeight);
                }
            }
            this.bindings.decorate(node, control, values, this.controllerScope(selectedScope));
            final JsonArray children = new JsonArray();
            if (!visible && !stateBranch) {
                // Ordinary hidden controls do not activate their descendants.
                node.add("children", children);
                return node;
            }
            this.siblingScopes.push(new HashMap<>());
            try {
                this.expandChildren(control, node, children, values, selectedScope, depth);
            } finally {
                this.siblingScopes.pop();
            }
            node.add("children", children);
            return node;
        }

        private void expandChildren(final JsonObject control, final JsonObject node, final JsonArray children,
                                    final Map<String, JsonElement> values, final UiBindings.Scope selectedScope, final int depth) {
            final JsonElement childControls = resolveValue(control.get("controls"), values, 0);
            if (childControls.isJsonArray()) {
                this.children(childControls.getAsJsonArray(), children, values, selectedScope, depth, stateControls(node), manualGrid(node));
            } else if (!childControls.isJsonNull()) {
                throw new IllegalArgumentException("Invalid UI controls collection");
            }
            final boolean templateGrid = "grid".equals(string(control, "type")) && control.has("grid_item_template");
            // Templates such as settings_common.option_radio_group_control name their factory through a variable.
            final JsonElement factoryValue = control.has("factory") ? resolveValue(control.get("factory"), values, 0) : JsonNull.INSTANCE;
            final JsonObject factory = factoryValue.isJsonObject() ? factoryValue.getAsJsonObject() : null;
            final JsonElement factoryIds = factory == null ? JsonNull.INSTANCE : resolveValue(factory.get("control_ids"), values, 0);
            final boolean factoryOwnsCells = factory != null && (factory.has("control_name")
                    || factoryIds.isJsonObject() && !factoryIds.getAsJsonObject().isEmpty());
            if (factory != null) {
                if (templateGrid && factory.has("control_name")) {
                    node.addProperty("factory_name", UiExpression.text(resolveValue(factory.get("name"), values, 0)));
                    this.gridCollection(UiExpression.text(resolveValue(factory.get("control_name"), values, 0)), node, children, values, selectedScope, depth);
                } else if ("slider".equals(string(node, "type")) && factoryIds.isJsonObject()) {
                    this.sliderSteps(factoryIds.getAsJsonObject(), node, children, values, selectedScope, depth);
                } else {
                    this.factory(control, factory, node, children, values, selectedScope, depth);
                }
            }
            if ("factory".equals(string(control, "type")) && (control.has("control_ids") || control.has("control_name"))) {
                this.factory(control, control, node, children, values, selectedScope, depth);
            }
            if (templateGrid && !factoryOwnsCells) {
                this.gridCollection(UiExpression.text(resolveValue(control.get("grid_item_template"), values, 0)), node, children, values, selectedScope, depth);
            }
        }

        private int animation(final String reference, final Map<String, JsonElement> values,
                              final JsonArray tracks, final Map<String, Integer> indices) {
            String next = animationName(reference, UiExpression.text(values.get("$__namespace")));
            final int root = indices.getOrDefault(next, tracks.size());
            JsonObject previous = null;
            while (!next.isEmpty()) {
                final Integer existing = indices.get(next);
                if (existing != null) {
                    if (previous != null) {
                        previous.addProperty("next_index", existing);
                    }
                    break;
                }
                if (tracks.size() >= 256) {
                    throw new IllegalArgumentException("UI animation graph exceeds track limit");
                }
                final JsonObject definition = JsonUiProgram.this.template(next, this.requiredDefinitions);
                if (definition == null) {
                    throw new MissingControlException(next);
                }
                final Map<String, JsonElement> animated = new HashMap<>(values);
                declarations(definition, animated);
                final JsonObject track = new JsonObject();
                for (final var entry : definition.entrySet()) {
                    if (!entry.getKey().startsWith("$")) {
                        track.add(entry.getKey(), resolveValue(entry.getValue(), animated, 0));
                    }
                }
                final int index = tracks.size();
                indices.put(next, index);
                if (previous != null) {
                    previous.addProperty("next_index", index);
                }
                tracks.add(track);
                final String successor = string(track, "next");
                next = successor.isEmpty() ? "" : animationName(successor, next.substring(0, next.indexOf('.')));
                previous = track;
            }
            return root;
        }

        private static String animationName(final String reference, final String namespace) {
            final String name = reference.startsWith("@") ? reference.substring(1) : reference;
            return name.contains(".") ? name : namespace + "." + name;
        }

        private JsonObject expandChild(final String reference, final JsonObject overrides,
                                       final Map<String, JsonElement> inherited, final UiBindings.Scope scope, final ManualGrid parentGrid, final int depth) {
            try {
                return this.expand(reference, overrides, inherited, scope, parentGrid, depth);
            } catch (final MissingControlException missing) {
                // The native factory logs a missing base and returns an empty child, retaining its siblings.
                this.missingTemplates.add(missing.getMessage());
                return null;
            }
        }

        private void children(final JsonArray input, final JsonArray output, final Map<String, JsonElement> values,
                              final UiBindings.Scope scope, final int depth, final Set<String> stateControls, final ManualGrid grid) {
            for (final JsonElement element : input) {
                if (!element.isJsonObject()) {
                    throw new IllegalArgumentException("Invalid UI child");
                }
                for (final Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                    if (!entry.getValue().isJsonObject()) {
                        throw new IllegalArgumentException("Invalid UI control");
                    }
                    final String name = substitute(entry.getKey(), values).split("@", 2)[0];
                    final Map<String, JsonElement> context;
                    if (stateControls.contains(name)) {
                        context = new UiBindingValues(values);
                        context.put("$__state_branch", new JsonPrimitive(true));
                    } else {
                        context = values;
                    }
                    final JsonObject child = this.expandChild(entry.getKey(), entry.getValue().getAsJsonObject(), context, scope, grid, depth + 1);
                    if (child != null) {
                        output.add(child);
                    }
                }
            }
        }

        private static ManualGrid manualGrid(final JsonObject node) {
            if (!"grid".equals(string(node, "type")) || !string(node, "grid_item_template").isEmpty()
                    || string(node, "collection_name").isEmpty()) {
                return null;
            }
            return new ManualGrid(string(node, "collection_name"), integerPair(node.get("grid_dimensions"), "grid dimensions")[0]);
        }

        private static int[] integerPair(final JsonElement value, final String property) {
            if (value == null || value.isJsonNull()) {
                return new int[] {0, 0};
            }
            if (!value.isJsonArray() || value.getAsJsonArray().size() != 2) {
                throw new IllegalArgumentException("Invalid UI " + property);
            }
            final int[] pair = new int[2];
            for (int axis = 0; axis < 2; axis++) {
                final JsonElement number = value.getAsJsonArray().get(axis);
                if (!number.isJsonPrimitive() || !number.getAsJsonPrimitive().isNumber()) {
                    throw new IllegalArgumentException("Invalid UI " + property);
                }
                try {
                    pair[axis] = number.getAsBigDecimal().intValueExact();
                } catch (final ArithmeticException malformed) {
                    throw new IllegalArgumentException("Invalid UI " + property, malformed);
                }
                if (pair[axis] < 0) {
                    throw new IllegalArgumentException("Invalid UI " + property);
                }
            }
            return pair;
        }

        private static Set<String> stateControls(final JsonObject node) {
            final List<String> properties = switch (string(node, "type")) {
                case "slider" -> List.of("default_control", "hover_control");
                case "slider_box" -> List.of("default_control", "hover_control", "locked_control", "indent_control");
                case "toggle" -> List.of("checked_control", "unchecked_control", "checked_hover_control", "unchecked_hover_control",
                        "checked_locked_control", "unchecked_locked_control", "checked_locked_hover_control", "unchecked_locked_hover_control");
                default -> List.of();
            };
            final Set<String> names = new HashSet<>();
            for (final String property : properties) {
                final String name = string(node, property);
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
            return names;
        }

        /**
         * Variables of the factory's ancestors do not reach the controls it creates. Native 1.26.60.5 shows a created
         * control at its own $|default value while a directly nested control reads the ancestor's value. The created
         * control does see the variables its owning control declares, with their values in the owner's scope. Global
         * variables keep their global values, and binding values and resolution state stay available.
         */
        private Map<String, JsonElement> created(final Map<String, JsonElement> values, final JsonObject owner) {
            final Map<String, JsonElement> result = new HashMap<>();
            values.forEach((key, value) -> {
                if (!key.startsWith("$") || key.startsWith("$__")) {
                    result.put(key, value);
                }
            });
            final Set<String> declared = new HashSet<>();
            owner.keySet().stream().filter(key -> key.startsWith("$")).forEach(declared::add);
            if (owner.has("variables")) {
                final JsonElement sets = owner.get("variables");
                for (final JsonElement set : sets.isJsonArray() ? sets.getAsJsonArray().asList() : List.of(sets)) {
                    if (set.isJsonObject()) {
                        set.getAsJsonObject().keySet().stream().filter(key -> key.startsWith("$")).forEach(declared::add);
                    }
                }
            }
            for (final String key : declared) {
                final String variable = key.split("\\|", 2)[0];
                for (final String scoped : List.of(variable, variable + "|default")) {
                    final JsonElement value = values.get(scoped);
                    if (value != null) {
                        result.put(scoped, value);
                    }
                }
            }
            JsonUiProgram.this.globals.forEach((key, value) -> {
                if (key.startsWith("$")) {
                    result.put(key, value);
                }
            });
            this.bindings.globals().forEach((key, value) -> {
                if (key.startsWith("$")) {
                    result.put(key, value);
                }
            });
            return result;
        }

        /**
         * Native slider_step_factory creates one control per interior step once the slider has its size and value.
         * Each step id expands once here with a zero $step_offset; the frontend places a copy at every interior step
         * and selects the progress and hover variants.
         */
        private void sliderSteps(final JsonObject ids, final JsonObject node, final JsonArray children,
                                 final Map<String, JsonElement> values, final UiBindings.Scope scope, final int depth) {
            node.addProperty("factory_name", "slider_step_factory");
            final Map<String, JsonElement> stepValues = new HashMap<>(values);
            final JsonArray origin = new JsonArray();
            origin.add(0);
            origin.add(0);
            stepValues.put("$step_offset", origin);
            for (final String variant : List.of("slider_step", "slider_step_hover", "slider_step_progress", "slider_step_progress_hover")) {
                final JsonElement reference = ids.get(variant);
                if (reference == null) {
                    continue;
                }
                final JsonObject child = this.expandChild(UiExpression.text(resolveValue(reference, values, 0)), new JsonObject(),
                        stepValues, scope, null, depth + 1);
                if (child != null) {
                    child.addProperty("slider_step_variant", variant);
                    children.add(child);
                }
            }
        }

        private void factory(final JsonObject owner, final JsonObject factory, final JsonObject node, final JsonArray children,
                             final Map<String, JsonElement> values, final UiBindings.Scope scope, final int depth) {
            final JsonElement controlIds = resolveValue(factory.get("control_ids"), values, 0);
            node.addProperty("factory_name", UiExpression.text(resolveValue(factory.get("name"), values, 0)));
            final String name = string(node, "factory_name").isEmpty() ? string(node, "name") : string(node, "factory_name");
            final List<UiFactoryInstances.Instance> instances = this.bindings.factoryInstances(name, this.controllerScope(scope));
            if (instances != null) {
                node.addProperty("factory_name", name);
                final Set<Long> identities = new HashSet<>();
                final JsonElement maximum = resolveValue(factory.get("max_children_size"), values, 0);
                int start = 0;
                if (!maximum.isJsonNull()) {
                    if (!maximum.isJsonPrimitive() || !maximum.getAsJsonPrimitive().isNumber()
                            || maximum.getAsDouble() != maximum.getAsInt() || maximum.getAsInt() < 0 || maximum.getAsInt() > MAX_NODES) {
                        throw new IllegalArgumentException("Invalid UI factory child limit");
                    }
                    start = Math.max(0, instances.size() - maximum.getAsInt());
                }
                for (final var instance : instances.subList(start, instances.size())) {
                    if (!identities.add(instance.id())) {
                        throw new IllegalArgumentException("Duplicate UI factory creation identity");
                    }
                    this.factoryInstance(owner, factory, children, values, scope, depth, instance);
                }
                return;
            }
            if (factory.has("control_name")) {
                final String reference = UiExpression.text(resolveValue(factory.get("control_name"), values, 0));
                if ("factory".equals(string(node, "type"))) {
                    final JsonObject child = this.expandChild(reference, new JsonObject(), this.created(values, owner), scope, null, depth + 1);
                    if (child != null) {
                        children.add(child);
                    }
                } else {
                    final JsonElement length = node.has("collection_length") ? values.get("#collection_length")
                            : this.bindings.globals().get("#collection_length");
                    this.collection(reference, children, this.created(values, owner), scope, string(node, "collection_name"), depth,
                            length == null ? null : collectionCount(length));
                }
            } else if (controlIds.isJsonObject()) {
                final JsonObject ids = controlIds.getAsJsonObject();
                if ("factory".equals(string(node, "type"))) {
                    final JsonElement selected = ids.get(this.bindings.factoryKey());
                    if (selected != null) {
                        final JsonObject child = this.expandChild(UiExpression.text(resolveValue(selected, values, 0)), new JsonObject(), this.created(values, owner), scope, null, depth + 1);
                        if (child != null) {
                            children.add(child);
                        }
                    }
                } else {
                    final JsonElement collection = node.has("collection_length") ? values.get("#collection_length")
                            : this.bindings.globals().get("#collection_length");
                    final JsonElement entries = collection != null && collection.isJsonArray() ? collection
                            : values.get(UiExpression.text(collection));
                    if (entries != null && entries.isJsonArray()) {
                        final List<UiBindings.Scope> rows = this.collectionScopes(string(node, "collection_name"), scope, entries.getAsJsonArray().size());
                        int index = 0;
                        for (final JsonElement entry : entries.getAsJsonArray()) {
                            final int elementIndex = index++;
                            final JsonElement selected = ids.get(UiExpression.text(entry));
                            if (selected != null) {
                                final Map<String, JsonElement> context = this.created(values, owner);
                                context.put("#collection_index", new JsonPrimitive(elementIndex));
                                final JsonObject child = this.expandChild(UiExpression.text(resolveValue(selected, values, 0)), new JsonObject(), context, rows.get(elementIndex), null, depth + 1);
                                if (child != null) {
                                    children.add(child);
                                }
                            }
                        }
                    }
                }
            }
        }

        private void factoryInstance(final JsonObject owner, final JsonObject factory, final JsonArray children, final Map<String, JsonElement> values,
                                     final UiBindings.Scope scope, final int depth, final UiFactoryInstances.Instance instance) {
            final JsonObject properties = instance.properties();
            final JsonElement controlIds = resolveValue(factory.get("control_ids"), values, 0);
            final JsonElement template;
            if (factory.has("control_name")) {
                template = factory.get("control_name");
            } else if (controlIds.isJsonObject() && properties.has("control_id")) {
                template = controlIds.getAsJsonObject().get(properties.get("control_id").getAsString());
            } else {
                return;
            }
            if (template == null) {
                return;
            }
            final String[] reference = substitute(UiExpression.text(resolveValue(template, values, 0)), values).split("@", 2);
            final String declared = reference[reference.length - 1];
            if (!this.bindings.createsFactoryControl(declared.contains(".") ? declared
                    : UiExpression.text(values.get("$__namespace")) + "." + declared)) {
                return;
            }
            final Map<String, JsonElement> context = this.created(values, owner);
            properties.entrySet().stream().filter(entry -> entry.getKey().startsWith("$"))
                    .forEach(entry -> context.put(entry.getKey(), entry.getValue()));
            // Retained binding state is keyed before the child receives its final name and identity.
            context.put("$__factory_instance", new JsonPrimitive(instance.id()));
            final var previousProperties = this.factoryProperties;
            final var previousControls = this.controls;
            this.factoryProperties = new HashMap<>();
            properties.entrySet().forEach(entry -> this.factoryProperties.put(entry.getKey(), entry.getValue()));
            this.controls = new HashMap<>(previousControls);
            try {
                final JsonObject child = this.expandChild(UiExpression.text(resolveValue(template, context, 0)), new JsonObject(), context, scope, null, depth + 1);
                if (child != null) {
                    child.addProperty("factory_instance_id", instance.id());
                    if (!instance.name().isEmpty()) {
                        child.addProperty("name", instance.name());
                    }
                    children.add(child);
                }
            } finally {
                this.factoryProperties = previousProperties;
                this.controls = previousControls;
            }
        }

        private void collection(final String template, final JsonArray children, final Map<String, JsonElement> values,
                                final UiBindings.Scope scope, final String collection, final int depth) {
            this.collection(template, children, values, scope, collection, depth, null);
        }

        private void gridCollection(final String reference, final JsonObject node, final JsonArray children,
                                    final Map<String, JsonElement> values, final UiBindings.Scope scope, final int depth) {
            final String namespace = UiExpression.text(values.get("$__namespace"));
            final String template = reference.contains(".") || namespace.isEmpty() ? reference : namespace + "." + reference;
            final String declaredCollection = string(node, "collection_name");
            final String collection = declaredCollection.isEmpty() ? this.bindings.defaultCollection() : declaredCollection;
            final int[] declaredDimensions = node.has("grid_dimensions") && Set.of("", "none").contains(string(node, "grid_rescaling_type"))
                    ? integerPair(node.get("grid_dimensions"), "grid dimensions") : null;
            final boolean fixedDimensions = declaredDimensions != null && declaredDimensions[0] > 0 && declaredDimensions[1] > 0;
            Integer limit = node.has("collection_length") && !node.get("collection_length").isJsonNull()
                    ? collectionCount(node.get("collection_length")) : null;
            // Native fixed grids populate their declared cells; the maximum is an input to rescaling.
            if (!fixedDimensions && node.has("maximum_grid_items") && !node.get("maximum_grid_items").isJsonNull()) {
                limit = Math.min(limit == null ? this.collection(collection, scope).entries().size() : limit,
                        collectionCount(node.get("maximum_grid_items")));
            } else if (!fixedDimensions && Set.of("horizontal", "vertical").contains(string(node, "grid_rescaling_type"))) {
                // The native grid field defaults to 0. A property-bag #maximum_grid_items or a binding that never
                // updates it leaves a rescaling grid empty.
                limit = 0;
            }
            if (fixedDimensions) {
                final int capacity = (int) Math.min(MAX_NODES, (long) declaredDimensions[0] * declaredDimensions[1]);
                limit = Math.min(limit == null ? this.collection(collection, scope).entries().size() : limit, capacity);
            }
            final String key = UiExpression.text(values.get("$__instance_path"));
            final UiBindings.Window window = this.bindings.window(key, collection, this.controllerScope(scope));
            final List<UiBindings.Scope> rows = this.collectionScopes(collection, scope, limit);
            final UiRetainedBindings retainedBindings = this.bindings.retainedBindings();
            if (retainedBindings != null) {
                final JsonElement instance = values.get("$__factory_instance");
                retainedBindings.resizeCollection(key, collection, scope, instance == null ? "" : "|" + UiExpression.text(instance), rows.size());
            }
            if (window == null) {
                this.collection(template, children, values, rows, depth);
                return;
            }
            if (rows.isEmpty()) {
                return;
            }
            if (!"horizontal".equals(string(node, "grid_rescaling_type")) || node.has("grid_dimensions")
                    || "vertical".equals(string(node, "grid_fill_direction")) || !children.isEmpty()) {
                throw new IllegalArgumentException("Unsupported windowed UI grid geometry");
            }
            final Set<String> rowBindings = new HashSet<>();
            for (final var entry : this.collection(collection, scope).entries()) {
                rowBindings.addAll(entry.keySet());
            }
            rowBindings.add("#collection_index");
            final JsonObject cell = JsonUiProgram.this.template(template, this.requiredDefinitions);
            if (cell == null) {
                throw new MissingControlException(template);
            }
            final Map<String, JsonElement> dimensions = new HashMap<>(values);
            declarations(cell, dimensions);
            for (final String property : List.of("size", "min_size", "max_size", "offset")) {
                if (this.rowDependent(cell.get(property), cell, values, rowBindings, new HashSet<>())) {
                    throw new IllegalArgumentException("Windowed UI grid has row-dependent cell geometry");
                }
            }
            final JsonElement size = resolveValue(cell.get("size"), dimensions, 0);
            if (!fixedPair(size, true) || cell.has("min_size") || cell.has("max_size")
                    || cell.has("offset") && !zeroPair(resolveValue(cell.get("offset"), dimensions, 0))) {
                throw new IllegalArgumentException("Windowed UI grid requires fixed cell dimensions");
            }
            final int start = Math.min(window.start(), Math.max(0, rows.size() - 1));
            final int end = Math.min(rows.size(), start + window.count());
            node.addProperty("collection_window_key", key);
            node.addProperty("collection_size", rows.size());
            node.addProperty("collection_start", start);
            node.addProperty("collection_count", end - start);
            if (window.retainedCount() > 0) {
                final int retained = Math.min(window.retainedStart(), rows.size() - 1);
                node.addProperty("collection_retained_start", retained);
                node.addProperty("collection_retained_count", Math.min(window.retainedCount(), rows.size() - retained));
            }
            node.add("collection_cell_size", size);
            for (final int index : window.indices(rows.size())) {
                final var childScope = rows.get(index);
                final Map<String, JsonElement> context = new UiBindingValues(values);
                context.put("#collection_index", new JsonPrimitive(childScope.index()));
                final JsonObject child = this.expandChild(template, new JsonObject(), context, childScope, null, depth + 1);
                if (child == null || !child.get("size").equals(size)) {
                    throw new IllegalArgumentException("Windowed UI grid cell geometry changed");
                }
                if (child.has("collection_index") && child.get("collection_index").getAsInt() != childScope.index()) {
                    throw new IllegalArgumentException("Windowed UI grid redirects its cell collection index");
                }
                child.addProperty("collection_index", childScope.index());
                children.add(child);
            }
        }

        private static boolean fixedPair(final JsonElement value, final boolean positive) {
            if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() != 2) {
                return false;
            }
            for (final var axis : value.getAsJsonArray()) {
                if (!axis.isJsonPrimitive() || !axis.getAsJsonPrimitive().isNumber()) {
                    return false;
                }
                final double number = axis.getAsDouble();
                if (!Double.isFinite(number) || (positive ? (float) number <= 0 : number < 0) || number > 16384) {
                    return false;
                }
            }
            return true;
        }

        private static boolean zeroPair(final JsonElement value) {
            return fixedPair(value, false) && value.getAsJsonArray().asList().stream().allMatch(axis -> axis.getAsDouble() == 0);
        }

        private boolean rowDependent(final JsonElement value, final JsonObject control, final Map<String, JsonElement> inherited,
                                     final Set<String> rowBindings, final Set<String> visited) {
            if (value == null || value.isJsonNull()) {
                return false;
            }
            if (value.isJsonArray()) {
                for (final var child : value.getAsJsonArray()) {
                    if (this.rowDependent(child, control, inherited, rowBindings, visited)) {
                        return true;
                    }
                }
                return false;
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                return false;
            }
            final String expression = value.getAsString();
            final var names = BINDING_REFERENCE.matcher(expression);
            while (names.find()) {
                final String name = names.group();
                if (rowBindings.contains(name)) {
                    return true;
                }
                if (!name.startsWith("$") || !visited.add(name)) {
                    continue;
                }
                final JsonElement declaration = control.has(name) ? control.get(name)
                        : control.has(name + "|default") ? control.get(name + "|default") : inherited.get(name);
                if (this.rowDependent(declaration, control, inherited, rowBindings, visited)) {
                    return true;
                }
                if (control.has("variables")) {
                    final JsonElement variants = control.get("variables");
                    final List<JsonElement> sets = variants.isJsonArray() ? variants.getAsJsonArray().asList() : List.of(variants);
                    for (final var variant : sets) {
                        if (!variant.isJsonObject()) {
                            continue;
                        }
                        final JsonObject variables = variant.getAsJsonObject();
                        if ((variables.has(name) || variables.has(name + "|default"))
                                && (this.rowDependent(variables.has(name) ? variables.get(name) : variables.get(name + "|default"), control, inherited, rowBindings, visited)
                                    || this.rowDependent(variables.get("requires"), control, inherited, rowBindings, visited))) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private static int collectionCount(final JsonElement value) {
            if (value.isJsonArray()) {
                return value.getAsJsonArray().size();
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                    || !value.getAsString().matches("-?(0|[1-9][0-9]*)")) {
                return 0;
            }
            try {
                return Math.max(0, value.getAsBigDecimal().intValueExact());
            } catch (final ArithmeticException overflow) {
                throw new IllegalArgumentException("UI collection count exceeds its range", overflow);
            }
        }

        private void collection(final String template, final JsonArray children, final Map<String, JsonElement> values,
                                final UiBindings.Scope scope, final String collection, final int depth, final Integer count) {
            this.collection(template, children, values, this.collectionScopes(collection, scope, count), depth);
        }

        private void collection(final String template, final JsonArray children, final Map<String, JsonElement> values,
                                final List<UiBindings.Scope> rows, final int depth) {
            if (template.isEmpty()) {
                throw new IllegalArgumentException("Empty UI collection template");
            }
            for (final UiBindings.Scope childScope : rows) {
                final Map<String, JsonElement> context = new UiBindingValues(values);
                context.put("#collection_index", new JsonPrimitive(childScope.index()));
                final JsonObject child = this.expandChild(template, new JsonObject(), context, childScope, null, depth + 1);
                if (child != null) {
                    children.add(child);
                }
            }
        }

        private List<UiBindings.Scope> collectionScopes(final String collection, final UiBindings.Scope scope, final Integer count) {
            final String name = collection.isEmpty() ? this.bindings.defaultCollection() : collection;
            final boolean generated = count != null && !this.bindings.ownsCollection(name);
            final UiBindings.Collection entries;
            if (generated) {
                if (count > MAX_NODES) {
                    throw new IllegalArgumentException("UI collection exceeds limits");
                }
                entries = new UiBindings.Collection(IntStream.range(0, count)
                        .mapToObj(index -> Map.<String, JsonElement>of("#collection_index", new JsonPrimitive(index))).toList(), Map.of());
            } else {
                entries = this.collection(name, scope);
            }
            if (entries.entries().size() > MAX_NODES) {
                throw new IllegalArgumentException("UI collection exceeds limits");
            }
            final int size = count == null ? entries.entries().size() : count;
            if (size > MAX_NODES) {
                throw new IllegalArgumentException("UI collection exceeds limits");
            }
            final List<UiBindings.Scope> rows = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                final UiBindings.Scope childScope = new UiBindings.Scope(name, index, scope);
                if (generated) {
                    this.generatedCollections.put(childScope, entries);
                }
                rows.add(childScope);
            }
            return rows;
        }

        /**
         * A sibling-scoped source is the first control with that name under the same parent, in tree order: an earlier
         * sibling or its descendant, then the binding control itself, then its own children. Galaxite's form image
         * panel shares the name "image" with its child and reads its own bound texture. Vanilla
         * server_form.dynamic_button's icon panel reads the texture of its child "image", which this pass has not
         * expanded yet. A stale control from another button must not answer.
         */
        private Map<String, JsonElement> siblingSource(final String sourceControl, final String name, final Map<String, JsonElement> values) {
            final Map<String, Map<String, JsonElement>> siblings = this.siblingScopes.peek();
            if (siblings != null && siblings.containsKey(sourceControl)) {
                return siblings.get(sourceControl);
            }
            if (sourceControl.equals(name)) {
                return values;
            }
            final Map<String, JsonElement> child = this.childSource(sourceControl, values);
            return child != null ? child : this.controls.getOrDefault(sourceControl, values);
        }

        /**
         * Evaluates the non-view bindings of the binding control's direct child with this name. View bindings are left
         * out, so a child that reads its parent cannot recurse; native icon sources bind collection or global values.
         */
        private Map<String, JsonElement> childSource(final String sourceControl, final Map<String, JsonElement> values) {
            final BindingControl owner = this.bindingControls.peek();
            if (owner == null) {
                return null;
            }
            final JsonElement declared = resolveValue(owner.control().get("controls"), values, 0);
            if (!declared.isJsonArray()) {
                return null;
            }
            for (final JsonElement element : declared.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                for (final Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                    final String[] parts = substitute(entry.getKey(), values).split("@", 2);
                    if (!parts[0].equals(sourceControl) || !entry.getValue().isJsonObject()) {
                        continue;
                    }
                    final JsonObject child;
                    if (parts.length == 2) {
                        final String base = parts[1].contains(".") ? parts[1] : UiExpression.text(values.get("$__namespace")) + "." + parts[1];
                        final JsonObject template = JsonUiProgram.this.template(base, this.requiredDefinitions);
                        if (template == null) {
                            return null;
                        }
                        child = template;
                        merge(child, entry.getValue().getAsJsonObject());
                    } else {
                        child = entry.getValue().getAsJsonObject();
                    }
                    final UiBindingValues childValues = new UiBindingValues(values);
                    declarations(child, childValues);
                    final JsonElement bindings = resolveValue(child.get("bindings"), childValues, 0);
                    if (bindings.isJsonArray()) {
                        for (final JsonElement binding : bindings.getAsJsonArray()) {
                            if (binding.isJsonObject() && !"view".equals(bindingName(binding.getAsJsonObject(), "binding_type", childValues))) {
                                this.applyBinding(binding.getAsJsonObject(), sourceControl, childValues, owner.scope(), JsonNull.INSTANCE, new HashSet<>());
                            }
                        }
                    }
                    return childValues;
                }
            }
            return null;
        }

        private Set<String> bind(final JsonObject control, final String name, final Map<String, JsonElement> values, final UiBindings.Scope scope) {
            this.bindingControls.push(new BindingControl(control, scope));
            try {
                return this.bindControl(control, name, values, scope);
            } finally {
                this.bindingControls.pop();
            }
        }

        private Set<String> bindControl(final JsonObject control, final String name, final Map<String, JsonElement> values, final UiBindings.Scope scope) {
            final Set<String> bound = new HashSet<>();
            final JsonElement propertyBag = resolveValue(control.get("property_bag"), values, 0, true);
            if (propertyBag.isJsonObject()) {
                for (final Map.Entry<String, JsonElement> entry : propertyBag.getAsJsonObject().entrySet()) {
                    values.put(entry.getKey(), resolveValue(entry.getValue(), values, 0, true));
                    // Native grids read the maximum from their field or a binding update, never from the bag.
                    if (!entry.getKey().equals("#maximum_grid_items")) {
                        bound.add(entry.getKey());
                    }
                }
            }
            values.putAll(this.factoryProperties);
            bound.addAll(this.factoryProperties.keySet());
            final JsonElement bindings = control.has("bindings") && control.get("bindings").isJsonArray()
                    ? control.get("bindings") : resolveValue(control.get("bindings"), values, 0);
            if (!bindings.isJsonArray()) {
                return bound;
            }
            // Collection details initialize the control's event bag before binding updates.
            for (final JsonElement element : bindings.getAsJsonArray()) {
                final JsonObject binding = element.getAsJsonObject();
                if (!"collection_details".equals(bindingName(binding, "binding_type", values))
                        || UiExpression.truth(resolveValue(binding.get("ignored"), values, 0))) {
                    continue;
                }
                final String collection = bindingName(binding, "binding_collection_name", values);
                final String declaredPrefix = bindingName(binding, "binding_collection_prefix", values);
                final String prefix = declaredPrefix.isEmpty() ? "" : declaredPrefix + "_";
                if (collection.isEmpty()) {
                    final JsonObject collections = new JsonObject();
                    for (UiBindings.Scope candidate = scope; candidate != null; candidate = candidate.parent()) {
                        if (!candidate.collection().isEmpty()) {
                            collections.addProperty(prefix + candidate.collection(), candidate.index());
                        }
                    }
                    final String property = "#" + prefix + "collections";
                    values.put(property, collections.isEmpty() ? JsonNull.INSTANCE : collections);
                    bound.add(property);
                } else {
                    int index = 0;
                    for (UiBindings.Scope candidate = scope; candidate != null; candidate = candidate.parent()) {
                        if (collection.equals(candidate.collection())) {
                            index = candidate.index();
                            break;
                        }
                    }
                    values.put("#" + prefix + "collection_name", new JsonPrimitive(collection));
                    values.put("#" + prefix + "collection_index", new JsonPrimitive(index));
                    bound.add("#" + prefix + "collection_name");
                    bound.add("#" + prefix + "collection_index");
                }
            }
            final UiRetainedBindings retained = this.bindings.retainedBindings();
            final List<JsonObject> ordered = new ArrayList<>();
            final Set<JsonObject> conditioned = Collections.newSetFromMap(new IdentityHashMap<>());
            final Set<JsonObject> once = Collections.newSetFromMap(new IdentityHashMap<>());
            for (final JsonElement element : bindings.getAsJsonArray()) {
                final JsonObject binding = element.getAsJsonObject();
                ordered.add(binding);
                final String condition = retained == null ? "" : bindingName(binding, "binding_condition", values);
                if ("visibility_changed".equals(condition)) {
                    conditioned.add(binding);
                } else if ("once".equals(condition)) {
                    once.add(binding);
                }
            }
            if (conditioned.isEmpty() && once.isEmpty()) {
                for (final JsonObject binding : ordered) {
                    this.applyBinding(binding, name, values, scope, propertyBag, bound);
                }
                return bound;
            }
            // Re-resolving a retained view replays native visibility events: conditioned bindings keep their last
            // values until the control's visibility changes, and each change can make the control change again.
            // A factory instance has its own lifetime, so its creation identity separates its state.
            final JsonElement instance = values.get("$__factory_instance");
            final String key = UiExpression.text(values.get("$__instance_path")) + "|" + scope
                    + (instance == null ? "" : "|" + UiExpression.text(instance));
            final UiRetainedBindings.Control previous = retained.get(key);
            final UiRetainedBindings.Control state = previous == null ? UiRetainedBindings.Control.created() : previous;
            final Map<String, JsonElement> kept = new HashMap<>(state.values());
            final Map<String, JsonElement> evaluated = new HashMap<>(state.once());
            for (final JsonObject binding : conditioned) {
                final String target = bindingTarget(binding, values);
                if (!kept.containsKey(target)) {
                    kept.put(target, propertyBag.isJsonObject() && propertyBag.getAsJsonObject().has(target)
                            ? values.get(target) : new JsonPrimitive(""));
                }
            }
            values.putAll(kept);
            bound.addAll(kept.keySet());
            boolean visible = state.visible();
            for (int change = 0; change <= MAX_VISIBILITY_CHANGES; change++) {
                for (final JsonObject binding : ordered) {
                    if (once.contains(binding)) {
                        this.applyOnce(binding, name, values, scope, propertyBag, bound, evaluated);
                    } else if (!conditioned.contains(binding)) {
                        this.applyBinding(binding, name, values, scope, propertyBag, bound);
                    }
                }
                final boolean now = UiExpression.truth(values.get("#visible"));
                if (now == visible || change == MAX_VISIBILITY_CHANGES) {
                    visible = now;
                    break;
                }
                visible = now;
                for (final JsonObject binding : ordered) {
                    final String target = conditioned.contains(binding) ? this.applyBinding(binding, name, values, scope, propertyBag, bound) : null;
                    if (target != null) {
                        kept.put(target, values.get(target));
                    }
                }
            }
            retained.put(key, new UiRetainedBindings.Control(visible, kept, evaluated));
            return bound;
        }

        /**
         * Native binding records clear their once flag at construction and set it on the first evaluation that
         * updates the control, including a valid empty value. The control keeps that value for its lifetime.
         */
        private void applyOnce(final JsonObject binding, final String name, final Map<String, JsonElement> values,
                               final UiBindings.Scope scope, final JsonElement propertyBag, final Set<String> bound,
                               final Map<String, JsonElement> evaluated) {
            final String target = bindingTarget(binding, values);
            if (evaluated.containsKey(target)) {
                values.put(target, evaluated.get(target));
                bound.add(target);
                return;
            }
            // A source the controller does not supply yet leaves the evaluation pending.
            final String updated = this.applyBinding(binding, name, values, scope, propertyBag, bound);
            if (updated != null && evaluated.size() < UiRetainedBindings.MAX_VALUES) {
                evaluated.put(updated, values.get(updated));
            }
        }

        /** Applies one binding and returns its updated property, or null when the binding did not update one. */
        private String applyBinding(final JsonObject binding, final String name, final Map<String, JsonElement> values,
                                    final UiBindings.Scope scope, final JsonElement propertyBag, final Set<String> bound) {
            final String bindingType = bindingName(binding, "binding_type", values);
            if (bindingType.equals("none") || UiExpression.truth(resolveValue(binding.get("ignored"), values, 0))) {
                return null;
            }
            final String sourceControl = bindingName(binding, "source_control_name", values);
            Map<String, JsonElement> source = sourceControl.isEmpty() ? values
                    : UiExpression.truth(resolveValue(binding.get("resolve_sibling_scope"), values, 0))
                    ? this.siblingSource(sourceControl, name, values) : this.controls.getOrDefault(sourceControl, values);
            final var componentState = this.bindings.controlBindings(sourceControl);
            if (!sourceControl.isEmpty() && !componentState.isEmpty()) {
                source = new HashMap<>(source);
                source.putAll(componentState);
            }
            final String expression = bindingSource(binding, values);
            if (expression.isEmpty()) {
                return null;
            }
            final String collection = bindingName(binding, "binding_collection_name", values);
            final Map<String, JsonElement> engine = this.engine(scope, collection, "collection_details".equals(bindingType));
            final String target = binding.has("target_property_name") ? bindingName(binding, "target_property_name", values)
                    : binding.has("binding_name_override") ? bindingName(binding, "binding_name_override", values) : expression;
            // A controller that supplies no value has not updated this control's authored default.
            if (!"view".equals(bindingType) && sourceControl.isEmpty() && expression.startsWith("#")
                    && !engine.containsKey(expression) && !source.containsKey(expression)
                    && propertyBag.isJsonObject() && propertyBag.getAsJsonObject().has(target)) {
                return null;
            }
            final JsonElement value;
            if (!"view".equals(bindingType) && sourceControl.isEmpty() && engine.containsKey(expression)) {
                value = engine.get(expression);
            } else {
                try {
                    value = resolveValue(new JsonPrimitive(expression), source, 0);
                } catch (final IllegalArgumentException unsupported) {
                    if (!"view".equals(bindingType)) {
                        throw unsupported;
                    }
                    // A view the evaluator cannot compute keeps its target's current value. Native still draws the rest
                    // of Mineville's HUD while its idle tutorial computes ("" * 100 / #t_total).
                    return null;
                }
            }
            if (target.startsWith("#") && value != null) {
                values.put(target, value);
                bound.add(target);
                return target;
            }
            return null;
        }

        private static String bindingTarget(final JsonObject binding, final Map<String, JsonElement> values) {
            final String expression = bindingSource(binding, values);
            return binding.has("target_property_name") ? bindingName(binding, "target_property_name", values)
                    : binding.has("binding_name_override") ? bindingName(binding, "binding_name_override", values) : expression;
        }

        private record BindingControl(JsonObject control, UiBindings.Scope scope) {
        }
    }

    private record PendingLayer(Map<String, byte[]> files, Map<String, byte[]> textures, Map<String, byte[]> fonts,
                                boolean server, CompletableFuture<UiPreparedLayer.Prepared> prepared) {
    }

    private static final class Builtins {

        private static final Map<String, byte[]> FILES = Collections.unmodifiableMap(readBuiltinFiles());
        private static final List<String> PATHS = declaredPaths();
        private static final String IDENTITY = identity();

        private static List<String> declaredPaths() {
            final Set<String> paths = new LinkedHashSet<>();
            addDeclaredPaths(paths, FILES.get("ui/_ui_defs.json"));
            return List.copyOf(paths);
        }

        private static String identity() {
            try {
                final var digest = MessageDigest.getInstance("SHA-256");
                FILES.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                    digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
                    digest.update((byte) 0);
                    digest.update(ByteBuffer.allocate(4).putInt(entry.getValue().length).array());
                    digest.update(entry.getValue());
                });
                return HexFormat.of().formatHex(digest.digest());
            } catch (final NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private static final class MissingControlException extends IllegalArgumentException {

        private MissingControlException(final String control) {
            super(control);
        }

    }

    private record CollectionKey(String name, UiBindings.Scope parent) { }

    private record EngineKey(String collection, boolean details) { }

    public record Resolution(JsonObject root, Set<String> requiredDefinitions, Set<String> missingTemplates, boolean forceRenderBelow) {

        public Resolution(final JsonObject root, final Set<String> requiredDefinitions, final Set<String> missingTemplates) {
            this(root, requiredDefinitions, missingTemplates, false);
        }

    }

    private record Definition(JsonObject value, String parent) { }

    private record ManualGrid(String collection, int columns) { }

    private record HudFactoryKey(String factory, Map<String, JsonElement> globals) { }

    private record HudFactoryHost(JsonArray controls, Map<String, JsonElement> values, Set<String> required) { }

}
