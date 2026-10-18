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
import net.raphimc.viabedrock.api.resourcepack.ui.HudActionbarUi;
import net.raphimc.viabedrock.api.resourcepack.ui.HudChatUi;
import net.raphimc.viabedrock.api.resourcepack.ui.HudRecipeToastUi;
import net.raphimc.viabedrock.api.resourcepack.ui.HudRootUi;
import net.raphimc.viabedrock.api.resourcepack.ui.HudTitleUi;
import net.raphimc.viabedrock.api.resourcepack.ui.HudToastUi;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.api.resourcepack.ui.ScoreboardUi;
import net.raphimc.viabedrock.api.resourcepack.ui.ServerFormUi;
import net.raphimc.viabedrock.api.resourcepack.ui.UiFactoryInstances;
import net.raphimc.viabedrock.api.resourcepack.ui.UiRetainedBindings;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The inputs of one native HUD scene for a frontend that confirmed the backend's UI program. The frontend resolves them
 * with the same HUD views the backend used to choose native presentation. Empty inputs clear the kind's scene.
 */
public record NativeHudInputs(int context, Kind kind, String inputs, boolean restart, int ticks) {

    public static final String CHANNEL = "viabedrock:native_hud_inputs_v1";
    public static final int MAX_BYTES = 1 << 20;
    private static final int FORMAT = 1;

    public static final Type<NativeHudInputs> TYPE = new Type<>(NativeHudInputs.class) {
        @Override
        public NativeHudInputs read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_BYTES + 64 || Types.VAR_INT.readPrimitive(buffer) != FORMAT
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported native HUD inputs");
            }
            final int context = Types.VAR_INT.readPrimitive(buffer);
            final int kind = buffer.readUnsignedByte();
            if (kind >= Kind.values().length) {
                throw new IllegalArgumentException("Unknown native HUD kind");
            }
            final boolean restart = buffer.readBoolean();
            final int ticks = Types.VAR_INT.readPrimitive(buffer);
            final int length = Types.VAR_INT.readPrimitive(buffer);
            if (length < 0 || length > MAX_BYTES || length != buffer.readableBytes()) {
                throw new IllegalArgumentException("Invalid native HUD inputs length");
            }
            return new NativeHudInputs(context, Kind.values()[kind], buffer.readCharSequence(length, StandardCharsets.UTF_8).toString(), restart, ticks);
        }

        @Override
        public void write(final ByteBuf buffer, final NativeHudInputs value) {
            final byte[] bytes = value.inputs.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) {
                throw new IllegalArgumentException("Native HUD inputs exceed the payload limit");
            }
            Types.VAR_INT.writePrimitive(buffer, FORMAT);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_INT.writePrimitive(buffer, value.context);
            buffer.writeByte(value.kind.ordinal());
            buffer.writeBoolean(value.restart);
            Types.VAR_INT.writePrimitive(buffer, value.ticks);
            Types.VAR_INT.writePrimitive(buffer, bytes.length);
            buffer.writeBytes(bytes);
        }
    };

    public NativeHudInputs {
        if (context < 1 || kind == null || inputs == null || inputs.length() > MAX_BYTES
                || ticks < NativeHudMessage.ANIMATION_LIFETIME || ticks > 216000) {
            throw new IllegalArgumentException("Invalid native HUD inputs");
        }
    }

    public static NativeHudInputs clear(final int context, final Kind kind) {
        return new NativeHudInputs(context, kind, "", false, 0);
    }

    public static JsonObject title(final String title, final String subtitle, final int fadeIn, final int stay, final int fadeOut) {
        return title(title, subtitle, fadeIn, stay, fadeOut, null);
    }

    /** Title inputs carry the created factory's retained binding state that the backend's resolution started from. */
    public static JsonObject title(final String title, final String subtitle, final int fadeIn, final int stay, final int fadeOut,
                                   final UiRetainedBindings retained) {
        final JsonObject inputs = new JsonObject();
        if (retained != null) {
            inputs.add("retained", retained.toJson());
        }
        inputs.addProperty("title", title);
        inputs.addProperty("subtitle", subtitle);
        inputs.addProperty("fade_in", fadeIn);
        inputs.addProperty("stay", stay);
        inputs.addProperty("fade_out", fadeOut);
        return inputs;
    }

    public static JsonObject toast(final String title, final String content, final HudToastUi.Phase phase) {
        final JsonObject inputs = new JsonObject();
        inputs.addProperty("title", title);
        inputs.addProperty("content", content);
        inputs.addProperty("phase", phase.name());
        return inputs;
    }

    public static JsonObject recipeToast(final String title, final String longestText, final String item, final HudToastUi.Phase phase) {
        final JsonObject inputs = new JsonObject();
        inputs.addProperty("title", title);
        inputs.addProperty("longest_text", longestText);
        inputs.addProperty("item", item);
        inputs.addProperty("phase", phase.name());
        return inputs;
    }

    public static JsonObject actionbar(final String text) {
        final JsonObject inputs = new JsonObject();
        inputs.addProperty("text", text);
        return inputs;
    }

    public static JsonObject chat(final String text, final List<UiFactoryInstances.Instance> instances) {
        final JsonObject inputs = new JsonObject();
        inputs.addProperty("text", text);
        final JsonArray entries = new JsonArray();
        for (final UiFactoryInstances.Instance instance : instances) {
            final JsonObject entry = new JsonObject();
            entry.addProperty("id", instance.id());
            entry.add("properties", instance.properties());
            entries.add(entry);
        }
        inputs.add("instances", entries);
        return inputs;
    }

    public static JsonObject scoreboard(final String title, final List<ScoreboardUi.Row> rows) {
        final JsonObject inputs = new JsonObject();
        inputs.addProperty("title", title);
        final JsonArray entries = new JsonArray();
        for (final ScoreboardUi.Row row : rows) {
            final JsonObject entry = new JsonObject();
            entry.addProperty("name", row.name());
            entry.addProperty("score", row.score());
            entries.add(entry);
        }
        inputs.add("rows", entries);
        return inputs;
    }

    /** Root inputs carry the retained binding state that the backend's resolution started from. */
    public static JsonObject root(final List<String> bossNames, final List<Float> progress, final String title, final String subtitle,
                                  final UiRetainedBindings retained) {
        return root(bossNames, progress, title, subtitle, retained, null);
    }

    public static JsonObject root(final List<String> bossNames, final List<Float> progress, final String title, final String subtitle,
                                  final UiRetainedBindings retained, final HudRootUi.Sidebar sidebar) {
        final JsonObject inputs = new JsonObject();
        final JsonArray names = new JsonArray();
        bossNames.forEach(names::add);
        inputs.add("boss_names", names);
        final JsonArray values = new JsonArray();
        progress.forEach(values::add);
        inputs.add("boss_progress", values);
        inputs.addProperty("title", title);
        inputs.addProperty("subtitle", subtitle);
        if (retained != null) {
            inputs.add("retained", retained.toJson());
        }
        if (sidebar != null) {
            inputs.add("sidebar", scoreboard(sidebar.title(), sidebar.rows()));
        }
        return inputs;
    }

    /** Resolves these inputs with a frontend program; the result has the empty scene when nothing is presented. */
    public NativeHudMessage resolve(final JsonUiProgram program) {
        if (this.inputs.isEmpty()) {
            return new NativeHudMessage("", false, 0);
        }
        final JsonObject inputs = JsonParser.parseString(this.inputs).getAsJsonObject();
        final JsonObject scene = switch (this.kind) {
            case TITLE -> new HudTitleUi(string(inputs, "title"), string(inputs, "subtitle"), inputs.get("fade_in").getAsInt(),
                    inputs.get("stay").getAsInt(), inputs.get("fade_out").getAsInt(),
                    inputs.has("retained") ? UiRetainedBindings.fromJson(inputs.getAsJsonObject("retained")) : null).resolve(program);
            case ACTIONBAR -> new HudActionbarUi(string(inputs, "text")).resolve(program);
            case CHAT -> {
                final List<UiFactoryInstances.Instance> instances = new ArrayList<>();
                for (final JsonElement entry : array(inputs, "instances", 64)) {
                    instances.add(new UiFactoryInstances.Instance(entry.getAsJsonObject().get("id").getAsLong(),
                            entry.getAsJsonObject().getAsJsonObject("properties")));
                }
                yield new HudChatUi(string(inputs, "text"), instances).resolve(program);
            }
            case SCOREBOARD -> new ScoreboardUi(string(inputs, "title"), rows(inputs)).resolve(program);
            case TOAST -> inputs.has("item")
                    ? new HudRecipeToastUi(string(inputs, "title"), string(inputs, "longest_text"), string(inputs, "item"),
                    HudToastUi.Phase.valueOf(string(inputs, "phase"))).resolve(program)
                    : new HudToastUi(string(inputs, "title"), string(inputs, "content"),
                    HudToastUi.Phase.valueOf(string(inputs, "phase"))).resolve(program);
            case ROOT -> {
                final List<String> names = new ArrayList<>();
                array(inputs, "boss_names", 256).forEach(name -> names.add(name.getAsString()));
                final List<Float> progress = new ArrayList<>();
                array(inputs, "boss_progress", 256).forEach(value -> progress.add(value.getAsFloat()));
                final UiRetainedBindings retained = inputs.has("retained") ? UiRetainedBindings.fromJson(inputs.getAsJsonObject("retained")) : null;
                final HudRootUi.Sidebar sidebar = inputs.has("sidebar") && inputs.get("sidebar").isJsonObject()
                        ? new HudRootUi.Sidebar(string(inputs.getAsJsonObject("sidebar"), "title"), rows(inputs.getAsJsonObject("sidebar"))) : null;
                yield new HudRootUi(names, progress, string(inputs, "title"), string(inputs, "subtitle"), retained, sidebar).resolve(program);
            }
        };
        return new NativeHudMessage(scene == null ? "" : scene.toString(), this.restart, this.ticks);
    }

    private static List<ScoreboardUi.Row> rows(final JsonObject inputs) {
        final List<ScoreboardUi.Row> rows = new ArrayList<>();
        for (final JsonElement entry : array(inputs, "rows", ServerFormUi.MAX_BUTTONS)) {
            rows.add(new ScoreboardUi.Row(string(entry.getAsJsonObject(), "name"), entry.getAsJsonObject().get("score").getAsInt()));
        }
        return rows;
    }

    private static String string(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Invalid native HUD input " + key);
        }
        return value.getAsString();
    }

    private static JsonArray array(final JsonObject object, final String key, final int limit) {
        final JsonElement value = object.get(key);
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() > limit) {
            throw new IllegalArgumentException("Invalid native HUD input " + key);
        }
        return value.getAsJsonArray();
    }

    public enum Kind {
        ROOT, SCOREBOARD, CHAT, TITLE, ACTIONBAR, TOAST
    }

}
