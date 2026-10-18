/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeHudChatStateTest {

    @Test
    void notificationRefreshRetainsCreationIdsAndBoundsHistoryWithoutTakingOrdinaryChat() {
        final var state = new NativeHudChatState();
        NativeHudChatState.Presentation presentation = null;
        for (int index = 1; index <= 16; index++) {
            presentation = state.update("event:" + index, program(), 1);
            assertFalse(presentation.javaVisible());
            assertNotNull(presentation.notification());
            assertFalse(presentation.notification().restart());
        }
        final var ids = new ArrayList<Long>();
        // The frontend resolves the bounded notification history from the sent inputs.
        ids(JsonParser.parseString(presentation.notification().resolve(program()).scene()).getAsJsonObject().getAsJsonObject("root"), ids);
        assertEquals(LongStream.rangeClosed(2, 16).boxed().toList(), ids);
        final var ordinary = state.update("Ordinary chat", program(), 1);
        assertTrue(ordinary.javaVisible());
        assertNull(ordinary.notification());
        assertTrue(state.update("event:unknown", new JsonUiProgram(List.of()), 1).javaVisible());
    }

    private static JsonUiProgram program() {
        return new JsonUiProgram(List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root_panel":{"type":"panel","factory":{
                  "name":"chat_item_factory","control_ids":{"chat_item":"hud.event"}}},
                 "chat_grid_item":{"type":"label","text":"#text","bindings":[
                   {"binding_name":"#chat_text","binding_name_override":"#text"},
                   {"binding_type":"view","source_property_name":"((#text - 'event:') = #text)","target_property_name":"#visible"}]},
                 "event":{"type":"label","text":"$chat_text","bindings":[
                   {"binding_type":"view","source_property_name":"(not ((#chat_text - 'event:') = #chat_text))","target_property_name":"#visible"}]}}
                """.getBytes(StandardCharsets.UTF_8))));
    }

    private static void ids(final JsonObject node, final List<Long> ids) {
        if (node.has("factory_instance_id")) {
            ids.add(node.get("factory_instance_id").getAsLong());
        }
        for (final var child : node.getAsJsonArray("children")) {
            ids(child.getAsJsonObject(), ids);
        }
    }

}
