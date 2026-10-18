/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.SetTitlePacket_TitleType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Stages from the paired installed native/add-on title fixtures, Bedrock 1.26.60.5 protocol 2225. */
final class NativeHudTitleStateTest {

    private static final JsonUiProgram PROGRAM = new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
            {"namespace":"hud","hud_screen":{"type":"screen","$screen_content":"hud.root_panel"},
             "root_panel":{"type":"panel","controls":[
               {"titles":{"type":"panel","factory":{"name":"hud_title_text_factory","control_ids":{"hud_title_text":"hud.title"}}}}]},
             "title":{"type":"panel","controls":[
               {"once":{"type":"label","text":"#once","bindings":[
                 {"binding_name":"#hud_subtitle_text_string","binding_name_override":"#once","binding_condition":"once"}]}},
               {"always":{"type":"label","text":"#always","bindings":[
                 {"binding_name":"#hud_subtitle_text_string","binding_name_override":"#always","binding_condition":"always"}]}}]}}
            """.getBytes(StandardCharsets.UTF_8))));

    private final long[] now = {0L};
    private final NativeHudTitleState state = new NativeHudTitleState(() -> this.now[0]);
    private final ResourcePackStorage resources = new ResourcePackStorage(List.of()) {
        @Override
        public JsonUiProgram getJsonUiProgram() {
            return PROGRAM;
        }
    };
    private List<String> factory = List.of();

    private void send(final SetTitlePacket_TitleType type, final String text) {
        this.send(type, text, -1, -1, -1);
    }

    private void send(final SetTitlePacket_TitleType type, final String text, final int in, final int stay, final int out) {
        final NativeHudInputs message = this.state.update(type, text, in, stay, out, this.resources, 1);
        if (message == null) {
            return;
        }
        if (message.inputs().isEmpty()) {
            this.factory = List.of();
            return;
        }
        final List<String> labels = new ArrayList<>();
        collect(JsonParser.parseString(message.resolve(PROGRAM).scene()).getAsJsonObject().getAsJsonObject("root"), labels);
        this.factory = labels;
    }

    private void expire(final int ticks) {
        this.now[0] += ticks * 50_000_000L;
        // The frontend retires the expired factory itself.
        this.factory = List.of();
    }

    private void assertStage(final List<String> factory, final String title, final String subtitle) {
        assertEquals(factory, this.factory);
        assertEquals(title, this.state.title());
        assertEquals(subtitle, this.state.subtitle());
    }

    @Test
    void replacementAndClearSeparatePublishedTextFromTheFactory() {
        this.send(SetTitlePacket_TitleType.Times, "", 0, 1200, 0);
        this.send(SetTitlePacket_TitleType.Subtitle, "A");
        this.send(SetTitlePacket_TitleType.Title, "ONE");
        this.assertStage(List.of("A", "A"), "ONE", "A");
        this.send(SetTitlePacket_TitleType.Subtitle, "BBBBBBBB");
        this.assertStage(List.of("A", "BBBBBBBB"), "ONE", "BBBBBBBB");
        this.send(SetTitlePacket_TitleType.Title, "TWO");
        this.assertStage(List.of("", ""), "TWO", "");
        this.send(SetTitlePacket_TitleType.Subtitle, "CC");
        this.assertStage(List.of("", "CC"), "TWO", "CC");
        this.send(SetTitlePacket_TitleType.Clear, "");
        this.assertStage(List.of(), "TWO", "CC");
        this.send(SetTitlePacket_TitleType.Subtitle, "DDDD");
        this.assertStage(List.of(), "TWO", "DDDD");
        this.send(SetTitlePacket_TitleType.Title, "THREE");
        this.assertStage(List.of("", ""), "THREE", "");
        this.send(SetTitlePacket_TitleType.Subtitle, "EEEEEEEE");
        this.assertStage(List.of("", "EEEEEEEE"), "THREE", "EEEEEEEE");
        this.send(SetTitlePacket_TitleType.Title, "FOUR");
        this.assertStage(List.of("", ""), "FOUR", "");
    }

    @Test
    void naturalExpiryStagesSubtitlesAndResetKeepsTheVisibleFactory() {
        this.send(SetTitlePacket_TitleType.Times, "", 0, 100, 0);
        this.send(SetTitlePacket_TitleType.Subtitle, "A");
        this.send(SetTitlePacket_TitleType.Title, "ONE");
        this.assertStage(List.of("A", "A"), "ONE", "A");
        this.send(SetTitlePacket_TitleType.Subtitle, "BBBBBBBB");
        this.assertStage(List.of("A", "BBBBBBBB"), "ONE", "BBBBBBBB");
        this.expire(140);
        this.assertStage(List.of(), "ONE", "BBBBBBBB");
        this.send(SetTitlePacket_TitleType.Subtitle, "CC");
        this.assertStage(List.of(), "ONE", "BBBBBBBB");
        this.send(SetTitlePacket_TitleType.Times, "", 0, 400, 0);
        this.send(SetTitlePacket_TitleType.Title, "TWO");
        this.assertStage(List.of("CC", "CC"), "TWO", "CC");
        this.send(SetTitlePacket_TitleType.Reset, "");
        this.assertStage(List.of("CC", "CC"), "TWO", "CC");
        this.send(SetTitlePacket_TitleType.Subtitle, "DDDD");
        this.assertStage(List.of("CC", "DDDD"), "TWO", "DDDD");
        this.send(SetTitlePacket_TitleType.Title, "THREE");
        this.assertStage(List.of("", ""), "THREE", "");
        this.expire(140);
        this.assertStage(List.of(), "THREE", "");
    }

    private static void collect(final JsonObject node, final List<String> labels) {
        if ("label".equals(node.get("type").getAsString())) {
            labels.add(node.get("text").getAsString());
        }
        for (final var child : node.getAsJsonArray("children")) {
            collect(child.getAsJsonObject(), labels);
        }
    }

}
