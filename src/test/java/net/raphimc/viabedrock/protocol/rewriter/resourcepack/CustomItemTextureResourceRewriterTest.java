/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class CustomItemTextureResourceRewriterTest {

    private static final String ICON = "example:icon";
    private static final String ROOT = "assets/viabedrock/models/item_textures/example/icon/";

    @Test
    void retainsSparseVariantIndicesAndReportsUnresolvedDependencies() {
        final var pack = pack("textures/missing", "textures/present", "textures/missing", "textures/other");
        image(pack, "textures/present.png", 0xFF123456);
        image(pack, "textures/other.png", 0xFFABCDEF);
        final var storage = new ResourcePackStorage(List.of(pack));
        final var converted = convert(storage);
        assertNull(converted.getJson(ROOT + "0.json"));
        assertNull(converted.getJson(ROOT + "2.json"));
        final var model = converted.getJson("assets/viabedrock/items/item_textures/example/icon.json").getAsJsonObject("model");
        final var cases = model.getAsJsonArray("cases");
        assertEquals(2, cases.size());
        assertEquals(Set.of("1", "3"), java.util.stream.StreamSupport.stream(cases.spliterator(), false)
                .map(value -> value.getAsJsonObject().get("when").getAsString()).collect(java.util.stream.Collectors.toSet()));
        for (final String index : List.of("0", "2")) {
            assertNotNull(ItemModelResourceRewriter.unresolvedModelAssets(storage, "item_textures", ICON, index));
            assertThrows(IllegalStateException.class, () -> ItemModelResourceRewriter.requireModelAssets(storage, "item_textures", ICON, index));
        }
        assertNull(ItemModelResourceRewriter.unresolvedModelAssets(storage, "item_textures", ICON, "1"));
        assertPixel(converted, "1", 0xFF123456);
        assertPixel(converted, "3", 0xFFABCDEF);
    }

    @Test
    void reportsAnActivelySelectedMissingIconAndClearsItAfterResolution() {
        final var pack = pack("textures/recovered");
        final var storage = new ResourcePackStorage(List.of(pack));
        final var absent = convert(storage);
        assertTrue(absent.getFilesDeep(ROOT, ".json").isEmpty());
        assertFalse(absent.getJson("assets/viabedrock/items/item_textures/example/icon.json")
                .getAsJsonObject("model").has("cases"));
        final var logger = org.mockito.Mockito.mock(java.util.logging.Logger.class);
        final var platform = org.mockito.Mockito.mock(net.raphimc.viabedrock.platform.ViaBedrockPlatform.class);
        org.mockito.Mockito.when(platform.getLogger()).thenReturn(logger);
        try (var via = org.mockito.Mockito.mockStatic(net.raphimc.viabedrock.ViaBedrock.class)) {
            via.when(net.raphimc.viabedrock.ViaBedrock::getPlatform).thenReturn(platform);
            assertNotNull(CustomItemTextureResourceRewriter.getItemModel(storage, ICON));
            org.mockito.Mockito.verify(logger).warning(org.mockito.ArgumentMatchers.anyString());
            org.mockito.Mockito.clearInvocations(logger);
            image(pack, "textures/recovered.png", 0xFFAB12EF);
            final var resolved = convert(storage);
            assertPixel(resolved, "0", 0xFFAB12EF);
            assertNull(ItemModelResourceRewriter.unresolvedModelAssets(storage, "item_textures", ICON, "0"));
            assertNotNull(CustomItemTextureResourceRewriter.getItemModel(storage, ICON));
            org.mockito.Mockito.verifyNoInteractions(logger);
        }
    }

    private static void assertPixel(final Content converted, final String index, final int expected) {
        final var textures = converted.getJson(ROOT + index + ".json").getAsJsonObject("textures");
        final String sprite = textures.get("layer0").getAsString();
        assertEquals("#layer0", textures.get("particle").getAsString());
        assertEquals(expected, converted.getImage("assets/viabedrock/textures/" + sprite.substring("viabedrock:".length()) + ".png").getImage().getRGB(0, 0));
    }

    private static ResourcePack pack(final String... paths) {
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"test\"}}");
        final var textures = new JsonArray();
        for (final var path : paths) {
            textures.add(path);
        }
        final var icon = new JsonObject();
        icon.add("textures", textures);
        final var data = new JsonObject();
        data.add(ICON, icon);
        final var atlas = new JsonObject();
        atlas.add("texture_data", data);
        content.putJson("textures/item_texture.json", atlas);
        return new ResourcePack(content);
    }

    private static void image(final ResourcePack pack, final String path, final int pixel) {
        final var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, pixel);
        pack.content().putPngImage(path, image);
    }

    private static Content convert(final ResourcePackStorage storage) {
        final var result = new InMemoryContent();
        new CustomItemTextureResourceRewriter().submitTasks(storage, task -> result.putAll(task.get()));
        return result;
    }

}
