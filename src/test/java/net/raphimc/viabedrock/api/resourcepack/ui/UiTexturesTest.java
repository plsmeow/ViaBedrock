/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class UiTexturesTest {

    @Test
    void resourceLayerPreparationPreservesOverridesAndMalformedImageFallback() throws Exception {
        final var pixels = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        pixels.setRGB(0, 0, 0xFF1256AB);
        final byte[] lower = encode(pixels, "png");
        pixels.setRGB(0, 0, 0xFFAB5612);
        final byte[] upper = encode(pixels, "png");
        final var packs = new ArrayList<ResourcePack>();
        for (int index = 0; index < 5; index++) {
            final var content = new InMemoryContent();
            content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                    + "\",\"version\":[1,0,0],\"name\":\"test\"}}");
            content.put("textures/ui/shared.png", index % 2 == 0 ? lower : upper);
            content.put("textures/ui/fallback.png", index == 2 ? new byte[]{1} : lower);
            content.putString("textures/ui/shared.json", "{\"nineslice_size\":" + index + "}");
            packs.add(new ResourcePack(content));
        }
        final var storage = new ResourcePackStorage(packs);
        final var layers = new ArrayList<Map<String, byte[]>>();
        for (final ResourcePack pack : storage.getPackStackBottomToTop()) {
            final Map<String, byte[]> files = new LinkedHashMap<>();
            pack.content().getFilesDeep("", "").forEach(path -> files.put(path, pack.content().get(path)));
            layers.add(files);
        }
        final var expected = new JsonUiProgram(layers).textures();
        final var actual = new JsonUiProgram(storage).textures();
        expected.forEach((path, bytes) -> assertArrayEquals(bytes, actual.get(path), path));
        assertArrayEquals(lower, actual.get("textures/ui/fallback.png"));
    }

    @Test
    void clientSourceResolutionMatchesEveryImageTheBackendProgramSelects() throws Exception {
        final var pixels = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        pixels.setRGB(0, 0, 0xFF1256AB);
        final byte[] lower = encode(pixels, "png");
        pixels.setRGB(1, 1, 0xFFAB5612);
        final byte[] upper = encode(pixels, "png");
        final var opaque = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        opaque.setRGB(0, 1, 0xE59732);
        final byte[] jpeg = encode(opaque, "jpg");
        final var packs = new ArrayList<ResourcePack>();
        // The storage takes packs from top to bottom.
        for (int index = 0; index < 3; index++) {
            final var content = new InMemoryContent();
            content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                    + "\",\"version\":[1,0,0],\"name\":\"test\"}}");
            content.put("textures/ui/shared.png", index == 0 ? upper : lower);
            // An unusable top image leaves the lower layer's image in place.
            content.put("textures/ui/fallback.png", index == 0 ? new byte[]{1} : lower);
            if (index == 1) {
                content.put("textures/ui/photo.jpg", jpeg);
                content.put("textures/ui/only_lower.png", lower);
            }
            packs.add(new ResourcePack(content));
        }
        final var storage = new ResourcePackStorage(packs);
        final var layers = new ArrayList<Map<String, byte[]>>();
        for (final ResourcePack pack : storage.getPackStackBottomToTop()) {
            final Map<String, byte[]> files = new LinkedHashMap<>();
            pack.content().getFilesDeep("", "").forEach(path -> files.put(path, pack.content().get(path)));
            layers.add(files);
        }
        final var sources = UiTextureSources.of(layers);
        final var program = new JsonUiProgram(storage).textures();
        int images = 0;
        for (final var entry : program.entrySet()) {
            if (entry.getKey().endsWith(".png") || entry.getKey().endsWith(".jpg")) {
                images++;
                assertArrayEquals(entry.getValue(), sources.resolve(JsonUiProgram.textureId(entry.getKey()).substring(11)), entry.getKey());
            }
        }
        assertTrue(images >= 4, "The fixture must cover every accepted image");
        assertArrayEquals(upper, sources.resolve(JsonUiProgram.textureId("textures/ui/shared.png").substring(11)));
        assertArrayEquals(lower, sources.resolve(JsonUiProgram.textureId("textures/ui/fallback.png").substring(11)));
        // The program names a JPEG image only with .jpg, and unknown names stay absent.
        assertNull(sources.resolve(JsonUiProgram.textureId("textures/ui/photo.png").substring(11)));
        assertNull(sources.resolve(JsonUiProgram.textureId("textures/ui/absent.png").substring(11)));
    }

    @Test
    void texturesBeyondTheFormerFileLimitStayAvailableWhateverThePackOrder() throws Exception {
        final var pixels = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        pixels.setRGB(0, 0, 0xFF1256AB);
        final byte[] root = encode(pixels, "png");
        pixels.setRGB(0, 0, 0xFFAB5612);
        final byte[] selected = encode(pixels, "png");
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                + "\",\"version\":[1,0,0],\"name\":\"test\"},\"subpacks\":[{\"folder_name\":\"high\"}]}");
        content.put("textures/0/first.png", root);
        content.put("subpacks/high/textures/0/first.png", selected);
        // Mineville's selector art came after more than 16,384 earlier textures and fell outside the former limit.
        for (int index = 0; index < 16384; index++) {
            content.putString(String.format("textures/a/%05d.json", index), "{}");
        }
        content.put("textures/z/late.png", root);
        final var storage = new ResourcePackStorage(List.of(new ResourcePack(content).selectSubpack("high")));
        final var program = new JsonUiProgram(storage).textures();

        final var view = storage.getPackStackBottomToTop().iterator().next().content();
        final List<String> paths = new ArrayList<>(view.getFilesDeep("", ""));
        paths.sort(java.util.Comparator.reverseOrder());
        final Map<String, byte[]> reversed = new LinkedHashMap<>();
        paths.forEach(path -> reversed.put(path, view.get(path)));
        final var sources = UiTextureSources.of(List.of(reversed));

        assertArrayEquals(selected, program.get("textures/0/first.png"));
        assertTrue(program.containsKey("textures/z/late.png"));
        for (final String image : List.of("textures/0/first.png", "textures/z/late.png")) {
            assertArrayEquals(program.get(image), sources.resolve(JsonUiProgram.textureId(image).substring(11)), image);
        }
        program.forEach((path, bytes) -> {
            if (path.endsWith(".png") || path.endsWith(".jpg")) {
                assertArrayEquals(bytes, sources.resolve(JsonUiProgram.textureId(path).substring(11)), path);
            }
        });
    }

    @Test
    void caseSensitiveNativeNamesResolveToDistinctUsableConvertedResources() throws Exception {
        final var upper = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        upper.setRGB(0, 0, 0xFF1256AB);
        final var lower = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        lower.setRGB(0, 0, 0xFFAB5612);
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                + "\",\"version\":[1,0,0],\"name\":\"test\"}}");
        content.put("textures/ui/Banners.png", encode(upper, "png"));
        content.put("textures/ui/banners.png", encode(lower, "png"));
        final var pack = new ResourcePack(content);
        final Map<String, byte[]> files = new LinkedHashMap<>();
        pack.content().getFilesDeep("", "").forEach(path -> files.put(path, pack.content().get(path)));
        final var sources = UiTextureSources.of(List.of(files));
        final String upperId = JsonUiProgram.textureId("textures/ui/Banners");
        final String lowerId = JsonUiProgram.textureId("textures/ui/banners");
        assertTrue(upperId.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"));
        assertNotEquals(upperId, lowerId);
        for (final String extension : List.of("png", "tga")) {
            assertEquals(upperId, JsonUiProgram.textureId("textures/ui/Banners." + extension));
        }
        assertEquals(upper.getRGB(0, 0), ImageIO.read(new ByteArrayInputStream(sources.resolve(upperId.substring(11)))).getRGB(0, 0));
        assertEquals(lower.getRGB(0, 0), ImageIO.read(new ByteArrayInputStream(sources.resolve(lowerId.substring(11)))).getRGB(0, 0));
        for (final String invalid : List.of("textures/ui/../Banners", "/textures/ui/Banners", "C:\\textures\\Banners",
                "textures/ui/line\nfeed", "textures/ui/nul" + '\0' + "name")) {
            assertThrows(IllegalArgumentException.class, () -> JsonUiProgram.textureId(invalid));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"textures/profile/backgrounds/default", "textures/ui/icons/§lCHECK OUT"})
    void boundNativeTextureNamesRetainLayerPixelsAndMetadata(final String path) throws Exception {
        final var lowerImage = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        lowerImage.setRGB(0, 0, 0xFF1256AB);
        final byte[] lower = encode(lowerImage, "png");
        final var upperImage = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        upperImage.setRGB(1, 0, 0xE59732);
        final byte[] upper = encode(upperImage, "jpg");
        final var ui = new JsonUiProgram(List.of(
                Map.of(path + ".png", lower),
                Map.of(path + ".jpg", upper,
                        path + ".json", "{\"nineslice_size\":1}".getBytes(StandardCharsets.UTF_8),
                        "ui/server_form.json", """
                                {"namespace":"server_form","main_screen_content":{
                                  "type":"button","collection_index":0,
                                  "$pressed_button_name":"button.form_button_click",
                                  "texture":"#title_text",
                                  "bindings":[{"binding_name":"#title_text"}]}}
                                """.getBytes(StandardCharsets.UTF_8))));
        final var form = JsonParser.parseString("{\"type\":\"form\",\"title\":\"" + path
                + "\",\"elements\":[{\"type\":\"button\",\"text\":\"\"}]}").getAsJsonObject();
        final var root = new ServerFormUi(ui).resolve(form).getAsJsonObject("root");
        assertEquals(JsonUiProgram.textureId(path + ".jpg"), root.get("texture").getAsString());
        assertEquals(1, root.get("nineslice_size").getAsInt());
        final var expected = ImageIO.read(new ByteArrayInputStream(upper));
        final var actual = ImageIO.read(new ByteArrayInputStream(ui.textures().get(path + ".jpg")));
        assertArrayEquals(expected.getRGB(0, 0, 2, 1, null, 0, 2),
                actual.getRGB(0, 0, 2, 1, null, 0, 2));
        final var rejected = new HashMap<String, byte[]>();
        UiTextures.load(Map.of("textures/profile/../outside.png", lower,
                "foreign/default.png", lower), rejected);
        assertTrue(rejected.isEmpty());
    }

    @Test
    void aMissingPrintableTextureDoesNotDiscardTheFormsValidAction() {
        final var ui = new ServerFormUi(List.of(Map.of("ui/server_form.json", """
                {"namespace":"server_form","main_screen_content":{"type":"button","collection_index":0,
                 "$pressed_button_name":"button.form_button_click","controls":[{"tag":{"type":"image",
                  "texture":"#title_text","allow_debug_missing_texture":false,"bindings":[{"binding_name":"#title_text"}]}}]}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var form = JsonParser.parseString("""
                {"type":"form","title":"textures/ui/icons/§lCHECK OUT","elements":[{"type":"button","text":"Continue"}]}
                """).getAsJsonObject();
        final var scene = ui.resolve(form);
        assertNotNull(scene);
        final var root = scene.getAsJsonObject("root");
        assertEquals(0, root.get("action").getAsInt());
        final var tag = root.getAsJsonArray("children").get(0).getAsJsonObject();
        assertEquals(JsonUiProgram.textureId(form.get("title").getAsString()), tag.get("texture").getAsString());
    }

    @Test
    void tallAnimationStripsRetainTheirDimensionsAndEndPixels() throws Exception {
        final var strip = new BufferedImage(1, 6000, BufferedImage.TYPE_INT_ARGB);
        strip.setRGB(0, 0, 0xFF1256AB);
        strip.setRGB(0, 5999, 0xFFAB5612);
        final Map<String, byte[]> textures = new HashMap<>();
        UiTextures.load(Map.of("textures/ui/strip.png", encode(strip, "png")), textures);
        final var decoded = ImageIO.read(new ByteArrayInputStream(textures.get("textures/ui/strip.png")));
        assertEquals(1, decoded.getWidth());
        assertEquals(6000, decoded.getHeight());
        assertEquals(strip.getRGB(0, 0), decoded.getRGB(0, 0));
        assertEquals(strip.getRGB(0, 5999), decoded.getRGB(0, 5999));
    }

    @Test
    void jpegBytesAndLayerSelectionSurviveProgramTransport() throws Exception {
        final var image = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(1, 0, 0xBD3716);
        final byte[] jpeg = encode(image, "jpg");
        final byte[] png = encode(image, "png");
        final var lower = new JsonUiProgram(List.of(Map.of("textures/ui/item.png", png,
                "textures/ui/item.jpg", jpeg)));
        assertArrayEquals(png, lower.textures().get("textures/ui/item.png"));
        final String definition = """
                {"namespace":"server_form","main_screen_content":{"type":"button","collection_index":0,
                 "$pressed_button_name":"button.form_button_click","texture":"textures/ui/item.jpg"}}
                """;
        final var upper = new JsonUiProgram(List.of(lower.textures(), Map.of("textures/ui/item.jpg", jpeg,
                "textures/ui/item.json", "{\"nineslice_size\":2}".getBytes(StandardCharsets.UTF_8),
                "ui/server_form.json", definition.getBytes(StandardCharsets.UTF_8))));
        final var form = JsonParser.parseString("{\"type\":\"form\",\"title\":\"\",\"elements\":[{\"type\":\"button\",\"text\":\"\"}]}").getAsJsonObject();
        final var root = new ServerFormUi(upper).resolve(form).getAsJsonObject("root");
        assertEquals(JsonUiProgram.textureId("textures/ui/item.jpg"), root.get("texture").getAsString());
        assertArrayEquals(jpeg, upper.textures().get("textures/ui/item.jpg"));
        assertFalse(upper.textures().containsKey("textures/ui/item.png"));
        assertEquals(2, root.get("nineslice_size").getAsInt());
        final var decoded = ImageIO.read(new ByteArrayInputStream(jpeg));
        final var normalized = ImageIO.read(new ByteArrayInputStream(upper.textures().get("textures/ui/item.jpg")));
        assertEquals(decoded.getWidth(), normalized.getWidth());
        assertEquals(decoded.getHeight(), normalized.getHeight());
        assertArrayEquals(decoded.getRGB(0, 0, 3, 2, null, 0, 3), normalized.getRGB(0, 0, 3, 2, null, 0, 3));
        assertEquals(2, upper.textures().size());
        final var pngOverride = new JsonUiProgram(List.of(upper.textures(), Map.of("textures/ui/item.png", png,
                "ui/server_form.json", definition.getBytes(StandardCharsets.UTF_8))));
        assertArrayEquals(png, pngOverride.textures().get("textures/ui/item.png"));
        assertFalse(pngOverride.textures().containsKey("textures/ui/item.jpg"));
        assertEquals(JsonUiProgram.textureId("textures/ui/item.png"),
                new ServerFormUi(pngOverride).resolve(form).getAsJsonObject("root").get("texture").getAsString());
        final String identifier = JsonUiProgram.textureId("textures/ui/item.jpg");
        assertArrayEquals(jpeg, UiTextureSources.of(List.of(Map.of("textures/ui/item.jpg", jpeg))).resolve(identifier.substring(11)));
    }

    @Test
    void tgaConversionRetainsOrientationAndAlpha() throws Exception {
        final byte[] tga = new byte[26];
        tga[2] = 2;
        tga[12] = 2;
        tga[14] = 1;
        tga[16] = 32;
        tga[17] = 0x30;
        tga[18] = 0x11;
        tga[19] = 0x22;
        tga[20] = 0x33;
        tga[21] = 0x44;
        tga[22] = 0x55;
        tga[23] = 0x66;
        tga[24] = 0x77;
        tga[25] = (byte) 0x88;
        final var ui = new JsonUiProgram(List.of(Map.of("textures/ui/item.tga", tga)));
        final var image = ImageIO.read(new ByteArrayInputStream(ui.textures().get("textures/ui/item.png")));
        assertEquals(0x88776655, image.getRGB(0, 0));
        assertEquals(0x44332211, image.getRGB(1, 0));
    }

    @Test
    void malformedAndOversizedImagesLeaveUnrelatedTexturesUsable() throws Exception {
        final byte[] png = encode(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png");
        final byte[] oversized = encode(new BufferedImage(16385, 1, BufferedImage.TYPE_INT_RGB), "jpg");
        final var result = new HashMap<String, byte[]>();
        UiTextures.load(Map.of("textures/ui/retained.png", png, "textures/ui/broken.jpg", new byte[]{1, 2},
                "textures/ui/oversized.jpg", oversized, "textures/ui/../../foreign.jpg", oversized), result);
        assertEquals(1, result.size());
        assertArrayEquals(png, result.get("textures/ui/retained.png"));
        UiTextures.load(Map.of("textures/ui/retained.jpg", new byte[]{1, 2}), result);
        assertArrayEquals(png, result.get("textures/ui/retained.png"));
        UiTextures.load(Map.of("textures/ui/retained.png", new byte[]{1, 2},
                "textures/ui/oversized.png", encode(new BufferedImage(16385, 1, BufferedImage.TYPE_INT_RGB), "png")), result);
        assertEquals(1, result.size());
        assertArrayEquals(png, result.get("textures/ui/retained.png"));
    }

    private static byte[] encode(final BufferedImage image, final String format) throws Exception {
        final var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, output));
        return output.toByteArray();
    }

}
