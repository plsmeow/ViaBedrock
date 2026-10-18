/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.resourcepack.BedrockResourcePackPayloads;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NativeUiContextTest {

    @Test
    void frontendProgramFromNestedPacksResolvesTheBackendFormWithSubpackAndTranslations() throws Exception {
        final var storage = new ResourcePackStorage(List.of(pack("Greeting from the selected subpack").selectSubpack("high")));
        final Content exported = BedrockResourcePackPayloads.export(storage.getBaseGameVersion().toString(),
                storage.getPackStackBottomToTop(), storage::isServerPack);
        final JsonObject index = exported.getJson("pack.mcmeta").getAsJsonObject(BedrockResourcePackPayloads.METADATA_SECTION);
        final var accepted = BedrockResourcePackPayloads.prepare(index,
                sha -> new ByteArrayInputStream(exported.get(BedrockResourcePackPayloads.PAYLOAD_DIRECTORY + sha + ".mcpack")));
        final var frontend = NativeUiContext.program(BedrockResourcePackPayloads.decode(accepted));
        final JsonObject form = JsonParser.parseString("""
                {"type":"form","title":"Title","content":"","elements":[{"type":"button","text":"Join"}]}
                """).getAsJsonObject();
        final JsonObject backendScene = storage.getServerFormUi().resolve(form);
        assertNotNull(backendScene);
        assertEquals(backendScene, new ServerFormUi(frontend).resolve(form));
        // The authored label comes from the selected subpack and the pack's own English table.
        assertEquals("Greeting from the selected subpack", backendScene.getAsJsonObject("root").getAsJsonArray("children")
                .get(0).getAsJsonObject().get("text").getAsString());
        // Both sides derive the same token from the same pack.mcmeta index; other sources produce another token.
        final String token = NativeUiContext.token(BedrockResourcePackPayloads.sourcesKey(index));
        assertEquals(token, NativeUiContext.token(accepted.cacheKey()));
        final var other = new ResourcePackStorage(List.of(pack("Other text").selectSubpack("high")));
        final var otherIndex = BedrockResourcePackPayloads.export(other.getBaseGameVersion().toString(), other.getPackStackBottomToTop(),
                other::isServerPack).getJson("pack.mcmeta").getAsJsonObject(BedrockResourcePackPayloads.METADATA_SECTION);
        assertNotEquals(token, NativeUiContext.token(BedrockResourcePackPayloads.sourcesKey(otherIndex)));
    }

    @Test
    void storageConfirmsOnlyTheAdvertisedPacksProgram() {
        final var storage = new ResourcePackStorage(List.of());
        final String token = "e".repeat(64);
        storage.setUiContextToken(token);
        storage.setLoadedOnJavaClient();
        assertEquals(0, storage.getUiContextGeneration());
        storage.confirmUiContext(new NativeUiContext.Confirmation(3, "f".repeat(64)));
        assertEquals(0, storage.getUiContextGeneration());
        storage.confirmUiContext(new NativeUiContext.Confirmation(4, token));
        assertEquals(4, storage.getUiContextGeneration());
        assertEquals(false, storage.confirmUiContext(NativeUiContext.Confirmation.withdrawal()));
        assertEquals(0, storage.getUiContextGeneration());
        storage.confirmUiContext(new NativeUiContext.Confirmation(4, token));
        // A later mismatching confirmation withdraws native inputs instead of keeping the older generation.
        storage.confirmUiContext(new NativeUiContext.Confirmation(5, "f".repeat(64)));
        assertEquals(0, storage.getUiContextGeneration());
    }

    @Test
    void confirmationsRoundTripAndRejectMalformedTokens() {
        final var confirmation = new NativeUiContext.Confirmation(9, "0123456789abcdef".repeat(4));
        final var buffer = Unpooled.buffer();
        try {
            NativeUiContext.Confirmation.TYPE.write(buffer, confirmation);
            assertEquals(confirmation, NativeUiContext.Confirmation.TYPE.read(buffer));
            NativeUiContext.Confirmation.TYPE.write(buffer, NativeUiContext.Confirmation.withdrawal());
            assertEquals(NativeUiContext.Confirmation.withdrawal(), NativeUiContext.Confirmation.TYPE.read(buffer));
            NativeUiContext.Confirmation.TYPE.write(buffer, confirmation);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeUiContext.Confirmation.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new NativeUiContext.Confirmation(0, "0".repeat(64)));
        assertThrows(IllegalArgumentException.class, () -> new NativeUiContext.Confirmation(1, "G".repeat(64)));
    }

    private static ResourcePack pack(final String greeting) {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"22222222-2222-2222-2222-222222222222","version":[1,0,0],"name":"Forms"},
                 "subpacks":[{"folder_name":"high"}]}
                """);
        content.putString("ui/server_form.json", """
                {"namespace":"server_form","main_screen_content":{"type":"panel","controls":[
                  {"greeting":{"type":"label","text":"form.greeting"}},
                  {"button":{"type":"button","collection_name":"form_buttons","collection_index":0,"$pressed_button_name":"button.form_button_click"}}]}}
                """);
        content.putString("texts/en_US.lang", "form.greeting=Greeting from the base pack\n");
        content.putString("subpacks/high/texts/en_US.lang", "form.greeting=" + greeting + "\n");
        return new ResourcePack(content);
    }

}
