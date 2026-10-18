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
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

/** Form response identities and presentation over the shared JSON UI program. */
public final class ServerFormUi {

    public static final int MAX_BUTTONS = 1024;
    private static final int MAX_EXPANDED_BYTES = 16 << 20;
    private static final Set<String> CUSTOM_TYPES = Set.of("label", "header", "divider", "toggle", "input", "slider", "step_slider", "dropdown");
    private final JsonUiProgram program;
    private final boolean customized;

    public ServerFormUi(final ResourcePackStorage storage) {
        this(storage.getJsonUiProgram());
    }

    public ServerFormUi(final JsonUiProgram program) {
        this(program, program.customizes("ui/server_form.json"));
    }

    public ServerFormUi(final List<Map<String, byte[]>> layers) {
        this(new JsonUiProgram(layers));
    }

    public ServerFormUi(final List<Map<String, byte[]>> layers, final UnaryOperator<String> translator) {
        this(new JsonUiProgram(layers, translator));
    }

    private ServerFormUi(final JsonUiProgram program, final boolean customized) {
        this.program = program;
        this.customized = customized;
    }

    public JsonObject resolve(final JsonObject form, final JsonArray values, final Set<Integer> expanded) {
        try {
            return this.resolveScene(form, values, expanded);
        } catch (final IllegalArgumentException | IllegalStateException | JsonParseException unsupported) {
            return null;
        }
    }

    public JsonObject resolve(final JsonObject form) {
        return this.resolve(form, url -> true);
    }

    /**
     * Resolves an action form whose URL button images are still loading where {@code loaded} rejects them. Native
     * forms publish {@code 'loading'} as the button texture until the download succeeds, and keep it after a failure.
     */
    public JsonObject resolve(final JsonObject form, final Predicate<String> loaded) {
        try {
            return this.resolveScene(form, null, Set.of(), loaded);
        } catch (final IllegalArgumentException | IllegalStateException | JsonParseException unsupported) {
            return null;
        }
    }

    JsonObject resolveScene(final JsonObject form) {
        return this.resolveScene(form, null, Set.of(), url -> true);
    }

    private JsonObject resolveScene(final JsonObject form, final JsonArray values, final Set<Integer> expanded) {
        return this.resolveScene(form, values, expanded, url -> true);
    }

    private JsonObject resolveScene(final JsonObject form, final JsonArray values, final Set<Integer> expanded,
                                    final Predicate<String> loaded) {
        final boolean custom = "custom_form".equals(string(form, "type"));
        final String collection = custom ? "content" : "elements";
        if (!this.customized || (!custom && !"form".equals(string(form, "type"))) || !form.has(collection)
                || !form.get(collection).isJsonArray() || form.getAsJsonArray(collection).size() > MAX_BUTTONS) {
            return null;
        }
        for (final JsonElement element : form.getAsJsonArray(collection)) {
            if (!element.isJsonObject() || !(custom ? CUSTOM_TYPES : Set.of("button", "header", "label", "divider"))
                    .contains(string(element.getAsJsonObject(), "type"))) {
                return null;
            }
        }
        if (custom && expanded.stream().anyMatch(index -> index < 0 || index >= form.getAsJsonArray(collection).size()
                || !"dropdown".equals(string(form.getAsJsonArray(collection).get(index).getAsJsonObject(), "type")))) {
            throw new IllegalArgumentException("Invalid expanded custom form input");
        }
        final FormBindings bindings = new FormBindings(form, custom ? responseValues(form, values) : null, expanded, this.program::translate, loaded);
        final JsonUiProgram.Resolution resolution = this.program.resolveScreen("server_form.third_party_server_screen", "server_form.main_screen_content", bindings);
        final JsonObject root = resolution.root();
        if (root == null || (!custom && bindings.actions.isEmpty())) {
            return null;
        }
        final JsonObject scene = new JsonObject();
        scene.addProperty("format", custom ? 2 : 1);
        scene.addProperty("force_render_below", resolution.forceRenderBelow());
        scene.add("root", root);
        if (!custom) {
            final JsonArray textInputs = bindings.actionTextInputs();
            if (textInputs.isEmpty()) {
                removeActionTextControls(root);
            } else {
                for (final JsonElement input : textInputs) {
                    final JsonObject entry = input.getAsJsonObject();
                    final String placeholder = actionTextPlaceholder(root, entry.get("index").getAsInt());
                    entry.addProperty("placeholder", placeholder == null ? "" : placeholder);
                }
                scene.add("text_inputs", textInputs);
            }
        }
        if (custom) {
            scene.add("inputs", bindings.inputs());
            scene.add("values", bindings.state.deepCopy());
            final JsonArray opened = new JsonArray();
            expanded.stream().sorted().forEach(opened::add);
            scene.add("expanded", opened);
        }
        final JsonObject fallback = new JsonObject();
        fallback.add("title", form.get("title"));
        final List<String> content = new ArrayList<>();
        content.add(string(form, "content"));
        final JsonArray fallbackButtons = new JsonArray();
        for (final JsonElement entry : form.getAsJsonArray(collection)) {
            final JsonObject element = entry.getAsJsonObject();
            if ("button".equals(string(element, "type"))) {
                final JsonObject button = element.deepCopy();
                button.addProperty("text", this.program.translate(string(element, "text")));
                fallbackButtons.add(button);
            } else if (!string(element, "text").isBlank()) {
                content.add(string(element, "text"));
            }
        }
        fallback.addProperty("content", String.join("\n", content));
        fallback.add("buttons", fallbackButtons);
        scene.add("fallback", fallback);
        final JsonArray missing = new JsonArray();
        resolution.missingTemplates().forEach(missing::add);
        scene.add("missing_templates", missing);
        final int expandedBytes = scene.toString().getBytes(StandardCharsets.UTF_8).length;
        if (expandedBytes > MAX_EXPANDED_BYTES) {
            throw new IllegalArgumentException("UI scene exceeds the local expansion limit");
        }
        return scene;
    }

    /** Without one unambiguous submitted value, action-form edit boxes and submit controls stay inert. */
    private static void removeActionTextControls(final JsonObject node) {
        if ("edit_box".equals(string(node, "type"))) {
            node.remove("input");
        }
        if ("submit".equals(string(node, "command"))) {
            node.remove("command");
        }
        if (node.has("children")) {
            for (final JsonElement child : node.getAsJsonArray("children")) {
                removeActionTextControls(child.getAsJsonObject());
            }
        }
    }

    /** The authored placeholder label text of the edit box that holds an action-form text value. */
    private static String actionTextPlaceholder(final JsonObject node, final int index) {
        if ("edit_box".equals(string(node, "type")) && node.has("input")
                && node.getAsJsonObject("input").get("index").getAsInt() == index) {
            final JsonObject label = descendant(node, string(node, "place_holder_control"));
            return label == null ? "" : string(label, "text");
        }
        if (node.has("children")) {
            for (final JsonElement child : node.getAsJsonArray("children")) {
                final String placeholder = actionTextPlaceholder(child.getAsJsonObject(), index);
                if (placeholder != null) {
                    return placeholder;
                }
            }
        }
        return null;
    }

    private static JsonObject descendant(final JsonObject node, final String name) {
        if (name.isEmpty() || !node.has("children")) {
            return null;
        }
        for (final JsonElement entry : node.getAsJsonArray("children")) {
            final JsonObject child = entry.getAsJsonObject();
            if (name.equals(string(child, "name"))) {
                return child;
            }
            final JsonObject found = descendant(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * The length limit of each submitted action-form text value, in response order. An empty list means that the
     * action form responds only with button ordinals.
     */
    public static List<Integer> actionTextLimits(final JsonObject scene) {
        if (scene == null || !scene.has("text_inputs")) {
            return List.of();
        }
        final JsonArray inputs = scene.getAsJsonArray("text_inputs");
        final List<Integer> limits = new ArrayList<>();
        for (int index = 0; index < inputs.size(); index++) {
            final JsonObject input = inputs.get(index).getAsJsonObject();
            final int maxLength = input.get("max_length").getAsInt();
            if (input.get("index").getAsInt() != index || maxLength < 0 || maxLength > FormBindings.MAX_ACTION_TEXT_LENGTH) {
                throw new IllegalArgumentException("Invalid action form text inputs");
            }
            limits.add(maxLength);
        }
        return List.copyOf(limits);
    }

    public static JsonArray responseValues(final JsonObject form, final JsonArray values) {
        if (!"custom_form".equals(string(form, "type")) || !form.has("content") || !form.get("content").isJsonArray()
                || form.getAsJsonArray("content").size() > MAX_BUTTONS) {
            throw new IllegalArgumentException("Invalid custom form content");
        }
        final JsonArray content = form.getAsJsonArray("content");
        if (values != null && values.size() != content.size()) {
            throw new IllegalArgumentException("Custom form response length differs from its content");
        }
        final JsonArray result = new JsonArray();
        for (int index = 0; index < content.size(); index++) {
            final JsonObject element = content.get(index).getAsJsonObject();
            final String type = string(element, "type");
            if (!CUSTOM_TYPES.contains(type)) {
                throw new IllegalArgumentException("Unsupported custom form element");
            }
            final JsonElement value = values == null ? initialValue(element) : values.get(index);
            final boolean valid = switch (type) {
                case "label", "header", "divider" -> value.isJsonNull();
                case "toggle" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
                case "input" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().length() <= 100;
                case "slider" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() && Float.isFinite(value.getAsFloat());
                case "dropdown", "step_slider" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                        && value.getAsDouble() == value.getAsInt() && value.getAsInt() >= 0
                        && value.getAsInt() < Math.max(1, options(element).size());
                default -> false;
            };
            if (!valid) {
                throw new IllegalArgumentException("Invalid custom form response value at " + index);
            }
            result.add(value.deepCopy());
        }
        return result;
    }

    private static JsonElement initialValue(final JsonObject element) {
        if (Set.of("label", "header", "divider").contains(string(element, "type"))) {
            return JsonNull.INSTANCE;
        }
        if (element.has("default")) {
            return element.get("default");
        }
        return switch (string(element, "type")) {
            case "toggle" -> new JsonPrimitive(false);
            case "input" -> new JsonPrimitive("");
            case "slider" -> element.get("min");
            default -> new JsonPrimitive(0);
        };
    }

    private static JsonArray options(final JsonObject element) {
        final String name = "step_slider".equals(string(element, "type")) ? "steps" : "options";
        return element.has(name) && element.get(name).isJsonArray() ? element.getAsJsonArray(name) : new JsonArray();
    }

    public static Presentation presentation(final JsonObject scene) {
        final Map<Integer, String> labels = new LinkedHashMap<>();
        final List<String> prose = new ArrayList<>();
        final JsonObject root = scene.getAsJsonObject("root");
        validateProjection(root, 0, new int[1]);
        project(root, labels, prose);
        final JsonArray buttons = scene.getAsJsonObject("fallback").getAsJsonArray("buttons");
        labels.replaceAll((index, caption) -> caption.isBlank() && index < buttons.size()
                ? string(buttons.get(index).getAsJsonObject(), "text") : caption);
        final String title = prose.isEmpty() ? string(scene.getAsJsonObject("fallback"), "title") : prose.removeFirst();
        return new Presentation(title, String.join("\n\n", prose), Collections.unmodifiableMap(labels));
    }

    private static void validateProjection(final JsonObject node, final int depth, final int[] count) {
        if (depth > 64 || ++count[0] > JsonUiProgram.MAX_NODES) {
            throw new IllegalArgumentException("Form projection exceeds scene limits");
        }
        if (node.has("children")) {
            for (final JsonElement child : node.getAsJsonArray("children")) {
                validateProjection(child.getAsJsonObject(), depth + 1, count);
            }
        }
    }

    private static void project(final JsonObject node, final Map<Integer, String> labels, final List<String> prose) {
        if (node.has("visible") && !UiExpression.truth(node.get("visible"))) {
            return;
        }
        if (node.has("action")) {
            final int index = node.get("action").getAsInt();
            if (index >= 0) {
                final List<String> text = new ArrayList<>();
                captions(node, text);
                final String caption = String.join("\n", text);
                labels.merge(index, caption, (earlier, later) -> earlier.isBlank() ? later : earlier);
            }
            return;
        }
        if ("label".equals(string(node, "type")) && !string(node, "text").isBlank()) {
            prose.add(string(node, "text"));
        }
        if (node.has("children")) {
            for (final JsonElement child : node.getAsJsonArray("children")) {
                project(child.getAsJsonObject(), labels, prose);
            }
        }
    }

    private static void captions(final JsonObject node, final List<String> text) {
        if (node.has("visible") && !UiExpression.truth(node.get("visible"))) {
            return;
        }
        if ("label".equals(string(node, "type")) && !string(node, "text").isBlank()) {
            final String caption = string(node, "text");
            if (!text.contains(caption)) {
                text.add(caption);
            }
        }
        if (node.has("children")) {
            for (final JsonElement child : node.getAsJsonArray("children")) {
                captions(child.getAsJsonObject(), text);
            }
        }
    }

    private static String string(final JsonObject object, final String key) {
        return JsonUiProgram.string(object, key);
    }

    public record Presentation(String title, String content, Map<Integer, String> buttons) { }

}
