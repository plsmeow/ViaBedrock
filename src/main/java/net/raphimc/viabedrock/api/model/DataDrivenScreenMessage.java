/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.raphimc.viabedrock.api.resourcepack.ui.DataDrivenScreenUi;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

/**
 * A data-driven UI screen for a frontend that draws it natively. {@code screen} is the open screen's sequence number, and a
 * null {@code form} closes that screen. {@code acknowledged} is the last frontend edit that the backend applied before it
 * evaluated this form, so the frontend can keep newer local input. The frontend answers on
 * {@code viabedrock:ddui/<screen>} with an {@link #EDIT} payload for each edit.
 */
public record DataDrivenScreenMessage(int screen, long acknowledged, DataDrivenScreenUi.Form form) {

    public static final String CHANNEL = "viabedrock:data_driven_ui_v1";
    /** Payload key holding the frontend's increasing edit number. */
    public static final String EDIT = "edit";
    public static final String OPERATION = "op";
    public static final String SET = "set";
    public static final String PRESS = "press";
    public static final String CLOSE = "close";
    private static final int FORMAT = 1;
    private static final int MAX_BYTES = 1024 * 1024;
    public static final Type<DataDrivenScreenMessage> TYPE = new Type<>(DataDrivenScreenMessage.class) {
        @Override
        public DataDrivenScreenMessage read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_BYTES + 32 || Types.VAR_INT.readPrimitive(buffer) != FORMAT
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported data-driven screen message");
            }
            final int screen = Types.VAR_INT.readPrimitive(buffer);
            final long acknowledged = Types.VAR_LONG.readPrimitive(buffer);
            if (!buffer.readBoolean()) {
                return new DataDrivenScreenMessage(screen, acknowledged, null);
            }
            final int length = Types.VAR_INT.readPrimitive(buffer);
            if (length < 0 || length > MAX_BYTES || length != buffer.readableBytes()) {
                throw new IllegalArgumentException("Invalid data-driven screen length");
            }
            return new DataDrivenScreenMessage(screen, acknowledged,
                    form(JsonParser.parseString(buffer.readCharSequence(length, StandardCharsets.UTF_8).toString()).getAsJsonObject()));
        }

        @Override
        public void write(final ByteBuf buffer, final DataDrivenScreenMessage value) {
            Types.VAR_INT.writePrimitive(buffer, FORMAT);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_INT.writePrimitive(buffer, value.screen);
            Types.VAR_LONG.writePrimitive(buffer, value.acknowledged);
            buffer.writeBoolean(value.form != null);
            if (value.form != null) {
                final byte[] bytes = json(value.form).toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > MAX_BYTES) {
                    throw new IllegalArgumentException("Data-driven screen exceeds the payload limit");
                }
                Types.VAR_INT.writePrimitive(buffer, bytes.length);
                buffer.writeBytes(bytes);
            }
        }
    };

    public DataDrivenScreenMessage {
        if (screen < 0 || acknowledged < 0) {
            throw new IllegalArgumentException("Invalid data-driven screen message");
        }
    }

    static JsonObject json(final DataDrivenScreenUi.Form form) {
        final JsonObject object = new JsonObject();
        object.addProperty("title", form.title());
        object.addProperty("color_mode", form.colorMode());
        object.add("close", binding(form.close()));
        object.add("elements", elements(form.elements()));
        return object;
    }

    static DataDrivenScreenUi.Form form(final JsonObject object) {
        return new DataDrivenScreenUi.Form(string(object, "title"), elements(object.getAsJsonArray("elements"), 0),
                binding(object.get("close")), string(object, "color_mode"));
    }

    private static JsonArray elements(final List<DataDrivenScreenUi.Element> elements) {
        final JsonArray array = new JsonArray();
        for (final DataDrivenScreenUi.Element element : elements) {
            final JsonObject object = new JsonObject();
            switch (element) {
                case DataDrivenScreenUi.Text text -> {
                    object.addProperty("type", "text");
                    object.addProperty("text", text.text());
                    object.addProperty("header", text.header());
                    object.addProperty("style_id", text.styleId());
                }
                case DataDrivenScreenUi.Divider _ -> object.addProperty("type", "divider");
                case DataDrivenScreenUi.Spacing _ -> object.addProperty("type", "spacing");
                case DataDrivenScreenUi.Button button -> {
                    object.addProperty("type", "button");
                    object.addProperty("label", button.label());
                    object.addProperty("tooltip", button.tooltip());
                    object.add("action", binding(button.action()));
                    object.addProperty("closes", button.closes());
                    object.addProperty("disabled", button.disabled());
                    object.addProperty("image_src", button.imageSrc());
                    object.addProperty("image_pack", button.imagePack());
                    object.addProperty("horizontal", button.horizontal());
                }
                case DataDrivenScreenUi.Toggle toggle -> {
                    object.addProperty("type", "toggle");
                    object.addProperty("label", toggle.label());
                    object.addProperty("description", toggle.description());
                    object.add("binding", binding(toggle.binding()));
                    object.addProperty("value", toggle.value());
                    object.addProperty("disabled", toggle.disabled());
                }
                case DataDrivenScreenUi.Slider slider -> {
                    object.addProperty("type", "slider");
                    object.addProperty("label", slider.label());
                    object.addProperty("description", slider.description());
                    object.add("binding", binding(slider.binding()));
                    object.addProperty("value", slider.value());
                    object.addProperty("min", slider.min());
                    object.addProperty("max", slider.max());
                    object.addProperty("step", slider.step());
                    object.addProperty("disabled", slider.disabled());
                    object.addProperty("fixed_format_digits", slider.fixedFormatDigits());
                }
                case DataDrivenScreenUi.Dropdown dropdown -> {
                    object.addProperty("type", "dropdown");
                    object.addProperty("label", dropdown.label());
                    object.addProperty("description", dropdown.description());
                    object.add("binding", binding(dropdown.binding()));
                    object.addProperty("value", dropdown.value());
                    final JsonArray options = new JsonArray();
                    for (final DataDrivenScreenUi.Option option : dropdown.options()) {
                        final JsonObject entry = new JsonObject();
                        entry.addProperty("label", option.label());
                        entry.addProperty("value", option.value());
                        options.add(entry);
                    }
                    object.add("options", options);
                    object.addProperty("disabled", dropdown.disabled());
                }
                case DataDrivenScreenUi.TextField field -> {
                    object.addProperty("type", "text_field");
                    object.addProperty("label", field.label());
                    object.addProperty("description", field.description());
                    object.add("binding", binding(field.binding()));
                    object.addProperty("value", field.value());
                    object.addProperty("disabled", field.disabled());
                }
                case DataDrivenScreenUi.Image image -> {
                    object.addProperty("type", "image");
                    object.addProperty("src", image.src());
                    object.addProperty("pack", image.pack());
                    object.addProperty("width", image.width());
                    object.addProperty("tooltip", image.tooltip());
                    object.add("action", binding(image.action()));
                    object.addProperty("clickable", image.clickable());
                }
                case DataDrivenScreenUi.Row row -> {
                    object.addProperty("type", "row");
                    object.add("children", elements(row.children()));
                }
                case DataDrivenScreenUi.Scroll scroll -> {
                    object.addProperty("type", "scroll");
                    object.add("children", elements(scroll.children()));
                }
            }
            array.add(object);
        }
        return array;
    }

    private static List<DataDrivenScreenUi.Element> elements(final JsonArray array, final int depth) {
        if (array == null) {
            return List.of();
        }
        if (depth > 16 || array.size() > 512) {
            throw new IllegalArgumentException("Data-driven screen is too large");
        }
        final List<DataDrivenScreenUi.Element> elements = new ArrayList<>(array.size());
        for (final JsonElement entry : array) {
            final JsonObject object = entry.getAsJsonObject();
            elements.add(switch (string(object, "type")) {
                case "text" -> new DataDrivenScreenUi.Text(string(object, "text"), bool(object, "header"), string(object, "style_id"));
                case "divider" -> new DataDrivenScreenUi.Divider();
                case "spacing" -> new DataDrivenScreenUi.Spacing();
                case "button" -> new DataDrivenScreenUi.Button(string(object, "label"), string(object, "tooltip"),
                        binding(object.get("action")), bool(object, "closes"), bool(object, "disabled"), string(object, "image_src"),
                        string(object, "image_pack"), bool(object, "horizontal"));
                case "toggle" -> new DataDrivenScreenUi.Toggle(string(object, "label"), string(object, "description"),
                        binding(object.get("binding")), bool(object, "value"), bool(object, "disabled"));
                case "slider" -> new DataDrivenScreenUi.Slider(string(object, "label"), string(object, "description"),
                        binding(object.get("binding")), number(object, "value"), number(object, "min"), number(object, "max"),
                        number(object, "step"), bool(object, "disabled"), (int) number(object, "fixed_format_digits"));
                case "dropdown" -> {
                    final List<DataDrivenScreenUi.Option> options = new ArrayList<>();
                    final JsonArray entries = object.getAsJsonArray("options");
                    if (entries != null) {
                        if (entries.size() > 1024) {
                            throw new IllegalArgumentException("Too many dropdown options");
                        }
                        for (final JsonElement option : entries) {
                            options.add(new DataDrivenScreenUi.Option(string(option.getAsJsonObject(), "label"),
                                    number(option.getAsJsonObject(), "value")));
                        }
                    }
                    yield new DataDrivenScreenUi.Dropdown(string(object, "label"), string(object, "description"),
                            binding(object.get("binding")), number(object, "value"), List.copyOf(options), bool(object, "disabled"));
                }
                case "text_field" -> new DataDrivenScreenUi.TextField(string(object, "label"), string(object, "description"),
                        binding(object.get("binding")), string(object, "value"), bool(object, "disabled"));
                case "image" -> new DataDrivenScreenUi.Image(string(object, "src"), string(object, "pack"), number(object, "width"),
                        string(object, "tooltip"), binding(object.get("action")), bool(object, "clickable"));
                case "row" -> new DataDrivenScreenUi.Row(elements(object.getAsJsonArray("children"), depth + 1));
                case "scroll" -> new DataDrivenScreenUi.Scroll(elements(object.getAsJsonArray("children"), depth + 1));
                default -> throw new IllegalArgumentException("Unknown data-driven screen element");
            });
        }
        return List.copyOf(elements);
    }

    private static JsonElement binding(final DataDrivenScreenUi.Binding binding) {
        if (binding == null) {
            return null;
        }
        final JsonObject object = new JsonObject();
        object.addProperty("store", binding.dataStore());
        object.addProperty("property", binding.property());
        object.addProperty("path", binding.path());
        return object;
    }

    private static DataDrivenScreenUi.Binding binding(final JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        final JsonObject object = element.getAsJsonObject();
        return new DataDrivenScreenUi.Binding(string(object, "store"), string(object, "property"), string(object, "path"));
    }

    private static String string(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString();
    }

    private static boolean bool(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    private static double number(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : 0;
    }

}
