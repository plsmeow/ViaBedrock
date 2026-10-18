/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.provider;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomAttachableResourceRewriter;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomItemTextureResourceRewriter;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class BundledImagePacksTest {

    @Test
    void retainsNativeLayerOrderWhileServerImagesAndAtlasAliasesKeepPriority() throws Exception {
        final var files = new LinkedHashMap<String, byte[]>();
        files.put("library/vanilla/textures/items/Test.png", image(0xFFFF0000));
        files.put("library/vanilla/textures/item_texture.json", "{\"texture_data\":{\"probe\":{\"textures\":\"textures/items/Test\"}}}".getBytes(StandardCharsets.UTF_8));
        files.put("library/vanilla_1.16/textures/items/Test.png", image(0xFF00FF00));
        files.put("library/vanilla_1.16.100/textures/items/Test.png", image(0xFF0000FF));
        final var layers = BundledImagePacks.read(new ByteArrayInputStream(bundle(files, List.of("vanilla", "vanilla_1.16", "vanilla_1.16.100"), _ -> { })), "1.26.51");
        final var nativeOnly = new ResourcePackStorage(List.of(), layers);
        assertEquals(0xFF0000FF, nativeOnly.getPackStackTopToBottom().stream().map(pack -> pack.content().getShortnameImage("textures/items/Test")).filter(java.util.Objects::nonNull).findFirst().orElseThrow().getImage().getRGB(0, 0));
        final var server = new InMemoryContent();
        server.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"test\"}}");
        server.put("textures/items/Server.png", image(0xFFFFFF00));
        server.putString("textures/item_texture.json", "{\"texture_data\":{\"probe\":{\"textures\":\"textures/items/Server\"}}}");
        final var pack = new ResourcePack(server);
        final var accepted = new ResourcePackStorage(List.of(pack), layers);
        assertEquals("textures/items/Server", accepted.getTextures().itemTextures().get("probe").getFirst().texturePath());
        assertSame(pack, accepted.getPackStackTopToBottom().iterator().next());
        assertTrue(accepted.isServerPack(pack));
        layers.forEach(layer -> assertFalse(accepted.isServerPack(layer)));
        assertThrows(UnsupportedOperationException.class, () -> layers.clear());
    }

    @Test
    void rejectsCorruptUnindexedWrongVersionAndReorderedBundles() throws Exception {
        final var files = Map.of("library/vanilla/textures/items/test.png", image(0xFF123456));
        for (final Consumer<JsonObject> mutation : List.<Consumer<JsonObject>>of(
                m -> m.addProperty("version", "1.26.60.1"),
                m -> m.getAsJsonArray("files").get(0).getAsJsonObject().addProperty("sha256", "wrong"),
                m -> m.add("files", new JsonArray()),
                m -> {
                    final JsonArray packs = new JsonArray();
                    packs.add("vanilla_1.16.100");
                    packs.add("vanilla_1.16");
                    m.add("packs", packs);
                })) {
            assertThrows(IOException.class, () -> BundledImagePacks.read(new ByteArrayInputStream(bundle(files, List.of("vanilla"), mutation)), "1.26.51"));
        }
        assertThrows(IOException.class, () -> BundledImagePacks.read(new ByteArrayInputStream(bundle(
                Map.of("library/vanilla/models/actor.json", new byte[]{1}), List.of("vanilla"), _ -> { })), "1.26.51"));
    }

    @Test
    void validatesBaseLayerAndNumericOverlayOrderRatherThanLexicalOrder() throws Exception {
        final var files = new LinkedHashMap<String, byte[]>();
        for (final String layer : List.of("vanilla", "vanilla_base", "vanilla_1.21.20", "vanilla_1.21.100")) {
            files.put("library/" + layer + "/textures/items/test.png", image(0xFF112200 | files.size()));
        }
        final var packs = BundledImagePacks.read(new ByteArrayInputStream(bundle(files,
                List.of("vanilla", "vanilla_base", "vanilla_1.21.20", "vanilla_1.21.100"), _ -> { })), "1.26.51");
        assertEquals(4, packs.size());
        for (int index = 0; index < packs.size(); index++) {
            assertEquals(0xFF112200 | index, packs.get(index).content().getShortnameImage("textures/items/test").getImage().getRGB(0, 0));
        }
    }

    @Test
    void suppliesRealBundledItemImagesThroughTheDefaultProvider() throws Exception {
        assumeTrue(BundledImagePacks.class.getResource("/assets/viabedrock/builtin_images.zip") != null);
        final var layers = new BuiltinResourcePackProvider().load(null, net.raphimc.viabedrock.api.resourcepack.BaseGameVersion.CURRENT);
        final var server = new InMemoryContent();
        server.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"fixture\"}}");
        server.put("textures/probe.png", image(0xFFFF0000));
        server.putString("models/entity/probe.json", "{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":{\"identifier\":\"geometry.probe\",\"texture_width\":16,\"texture_height\":16},\"bones\":[{\"name\":\"root\",\"pivot\":[4,20,12],\"cubes\":[{\"origin\":[4,20,12],\"size\":[3,3,3],\"uv\":[0,0]}]}]}]}");
        for (final String icon : List.of("stick", "blaze_rod", "bone", "feather", "paper")) {
            server.putString("attachables/" + icon + ".json", "{\"format_version\":\"1.10.0\",\"minecraft:attachable\":{\"description\":{\"identifier\":\"minecraft:" + icon
                    + "\",\"geometry\":{\"default\":\"geometry.probe\"},\"textures\":{\"default\":\"textures/probe\"}}}}");
        }
        final var storage = new ResourcePackStorage(List.of(new ResourcePack(server)), layers);
        final var output = new InMemoryContent();
        new CustomAttachableResourceRewriter()
                .submitTasks(storage, task -> output.putAll(task.get()));
        new CustomItemTextureResourceRewriter()
                .submitTasks(storage, task -> output.putAll(task.get()));
        for (final String icon : List.of("stick", "blaze_rod", "bone", "feather", "paper")) {
            final String path = storage.getTextures().itemTextures().get(icon).getFirst().texturePath();
            assertTrue(storage.getPackStackTopToBottom().stream().anyMatch(pack -> pack.content().getShortnameImage(path) != null));
            final var selection = output.getJson("assets/viabedrock/items/attachables/minecraft/" + icon + ".json").getAsJsonObject("model");
            assertEquals("minecraft:display_context", selection.get("property").getAsString());
            assertFalse(selection.getAsJsonObject("fallback").getAsJsonArray("cases").isEmpty());
            final String model = selection.getAsJsonArray("cases").get(0).getAsJsonObject().getAsJsonObject("model").get("model").getAsString();
            final var converted = output.getJson("assets/viabedrock/models/" + model.substring("viabedrock:".length()) + ".json");
            final String texture = converted.getAsJsonObject("textures").get("layer0").getAsString();
            assertNotNull(output.getImage("assets/viabedrock/textures/" + texture.substring("viabedrock:".length()) + ".png"));
        }
    }

    private static byte[] image(final int color) {
        final var content = new InMemoryContent();
        final var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, color);
        content.putPngImage("image.png", image);
        return content.get("image.png");
    }

    private static byte[] bundle(final Map<String, byte[]> files, final List<String> layers,
                                 final Consumer<JsonObject> mutation) throws Exception {
        final JsonObject manifest = new JsonObject();
        manifest.addProperty("format", 1);
        manifest.addProperty("version", "1.26.51.1");
        final JsonArray packs = new JsonArray();
        final JsonArray records = new JsonArray();
        layers.forEach(packs::add);
        for (final var file : files.entrySet()) {
            final JsonObject record = new JsonObject();
            record.addProperty("path", file.getKey());
            record.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.getValue())));
            records.add(record);
        }
        manifest.add("packs", packs);
        manifest.add("files", records);
        mutation.accept(manifest);
        final var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (final var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

}
