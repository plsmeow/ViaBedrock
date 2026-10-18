/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.List;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UiFontsTest {

    @Test
    void runeLabelsUseTheConvertedAsciiSgaAtlas() throws Exception {
        // Mystrick Games' selector buttons use font_type "rune"; native draws them with the pack's ascii_sga.png.
        final var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(8, 32, 0xFFFFFFFF);
        final var png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        final var fonts = new UiFonts();
        fonts.load(Map.of("font/ascii_sga.png", png.toByteArray()));
        assertEquals("minecraft:alt", fonts.id("rune", "BEDWARS"));
        assertNull(new UiFonts().id("rune", "BEDWARS"));
    }

    @Test
    void cyclicAliasesDoNotExposeAnUnresolvableFont() {
        final var fonts = new UiFonts();
        final JsonObject declarations = JsonParser.parseString(new String(metadata("Title", "ttf", "font/title"), StandardCharsets.UTF_8)).getAsJsonObject();
        declarations.add("font_aliases", JsonParser.parseString("""
                [{"alias":"First","fonts":[{"font_reference":"Second"}]},
                 {"alias":"Second","fonts":[{"font_reference":"First"}]}]
                """));
        fonts.load(Map.of("font/font_metadata.json", declarations.toString().getBytes(StandardCharsets.UTF_8),
                "font/title.ttf", face(1000, 990, -250)));
        assertNull(fonts.id("First", "WWW"));
        assertEquals(Set.of("Title"), fonts.ids().keySet());
    }

    @Test
    void normalizesEmAndBaselineAgainstNativeHeightAndRejectsInvalidTables() {
        final byte[] face = face(1000, 990, -250);
        final var metrics = UiFonts.metrics(face);
        assertEquals(12D * 1000 / 1240, metrics.size(), 0.000001);
        assertEquals(9.75, metrics.baseline());
        assertEquals(11.8125, metrics.lineHeight());
        assertEquals(11.625, UiFonts.metrics(face, 32).lineHeight());
        assertEquals(11.90625, UiFonts.metrics(face, 128).lineHeight());
        assertNull(UiFonts.metrics(face, 0));
        assertNull(UiFonts.metrics(face, 256));
        assertEquals(metrics.size(), UiFonts.metrics(face(2000, 1980, -500)).size());
        assertEquals(metrics.baseline(), UiFonts.metrics(face(2000, 1980, -500)).baseline());
        assertEquals(metrics.lineHeight(), UiFonts.metrics(face(2000, 1980, -500)).lineHeight());
        final var nonIntegralDescent = UiFonts.metrics(face(2048, 1900, -500));
        assertEquals(10.24, nonIntegralDescent.size(), 0.000001);
        // Native truncates descent in cache pixels before the display transform.
        assertEquals(9.5625, nonIntegralDescent.baseline());
        final byte[] withGap = java.util.Arrays.copyOf(face, 74);
        ByteBuffer.wrap(withGap).putInt(40, 10).putShort(72, (short) 100);
        assertEquals(12.75, UiFonts.metrics(withGap).lineHeight());
        assertNull(UiFonts.metrics(face(0, 990, -250)));
        assertNull(UiFonts.metrics(face(1000, -250, 990)));
        ByteBuffer.wrap(face).putInt(20, Integer.MAX_VALUE);
        assertNull(UiFonts.metrics(face));
        assertNull(UiFonts.metrics(new byte[12]));
    }

    @Test
    void honorsPackPrecedenceCaseAndUnavailableFacesWithoutLosingGlyphFallbacks() {
        final UiFonts fonts = new UiFonts();
        final byte[] original = face(1000, 990, -250);
        fonts.load(Map.of("font/font_metadata.json", metadata("Title", "ttf", "font/title"), "font/title.ttf", original));
        final String id = fonts.id("Title");
        assertNotNull(id);
        assertNull(fonts.id("title"));
        final Map<String, byte[]> resources = fonts.resources();
        final String path = "assets/viabedrock/font/" + id.substring("viabedrock:".length());
        assertArrayEquals(original, resources.get(path + ".ttf"));
        assertEquals(64, JsonParser.parseString(new String(resources.get(path + ".ttf.mcmeta"), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("viabedrock:truetype").get("render_height").getAsInt());
        final var providers = JsonParser.parseString(new String(resources.get(path + ".json"), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("providers");
        assertEquals(12D * 1000 / 1240, providers.get(0).getAsJsonObject().get("size").getAsDouble(), 0.000001);
        assertEquals(2.75, providers.get(0).getAsJsonObject().getAsJsonArray("shift").get(1).getAsDouble());
        assertEquals("minecraft:default", providers.get(1).getAsJsonObject().get("id").getAsString());
        fonts.load(Map.of("font/title.ttf", face(1000, 800, -200)));
        assertEquals(id, fonts.id("Title"));
        assertEquals(12, JsonParser.parseString(new String(fonts.resources().get(path + ".json"), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("providers").get(0).getAsJsonObject().get("size").getAsDouble());
        fonts.load(Map.of("font/font_metadata.json", metadata("Title", "msdf", "font/title")));
        assertNull(fonts.id("Title"));
        assertTrue(fonts.resources().isEmpty());
        fonts.load(Map.of("font/font_metadata.json", metadata("Missing", "ttf", "font/missing")));
        assertNull(fonts.id("Missing"));
        fonts.load(Map.of("font/font_metadata.json", metadata("Unsafe", "ttf", "font/../escape")));
        assertNull(fonts.id("Unsafe"));
    }

    @Test
    void resolvesAuthoredFontTypesAfterControllerProgramRoundTrip() {
        final JsonUiProgram server = new JsonUiProgram(java.util.List.of(Map.of(
                "font/font_metadata.json", metadata("Title", "ttf", "font/title"),
                "font/title.ttf", faceWithCmap(bitmapCmap()),
                "ui/example.json", "{\"namespace\":\"example\",\"title\":{\"type\":\"label\",\"text\":\"$label\",\"font_type\":\"Title\"}}"
                        .getBytes(StandardCharsets.UTF_8))));
        final Map<String, JsonElement> values = new HashMap<>();
        values.put("$label", new JsonPrimitive("WWW"));
        final UiBindings bindings = new UiBindings() {
            @Override
            public Map<String, JsonElement> globals() {
                return values;
            }

            @Override
            public String defaultCollection() {
                return "";
            }

            @Override
            public boolean ownsCollection(final String name) {
                return false;
            }

            @Override
            public Collection collection(final String name, final Scope parent) {
                return new Collection(java.util.List.of(), Map.of());
            }

            @Override
            public Map<String, JsonElement> variables(final Scope scope) {
                return Map.of();
            }

            @Override
            public Map<String, JsonElement> bindings(final Scope scope) {
                return Map.of();
            }

            @Override
            public String factoryKey() {
                return "";
            }

            @Override
            public void decorate(final JsonObject node, final JsonObject control,
                                 final Map<String, JsonElement> resolved, final Scope scope) {
            }
        };
        final var before = server.resolve("example.title", bindings);
        assertTrue(before.root().has("font"));
        assertEquals(11.8125, before.root().get("font_line_height").getAsDouble());
        final JsonUiProgram client = server;
        final String titleFont = before.root().get("font").getAsString();
        for (final String text : List.of("WWW", "W\nW", "W\tW", "W\rW", "W\r\nW", "§cWWW", "W一W", "W☃W", "WéW", "W😀W", "W" + (char) 0 + "一", "W" + (char) 0 + "\nW",
                "一W" + (char) 0 + "W", "§cW" + (char) 0 + "§aW", "WWW")) {
            values.put("$label", new JsonPrimitive(text));
            final var expected = server.resolve("example.title", bindings).root();
            final var actual = client.resolve("example.title", bindings).root();
            assertEquals(expected, actual, text);
            final int terminator = text.indexOf(0);
            final String display = terminator < 0 ? text : text.substring(0, terminator);
            assertEquals(display, actual.get("text").getAsString());
            assertEquals(text, values.get("$label").getAsString());
            if (Set.of("WWW", "W\rW", "§cWWW", "WéW", "W", "§cW").contains(display)) {
                assertEquals(titleFont, actual.get("font").getAsString(), text);
                assertEquals(11.8125, actual.get("font_line_height").getAsDouble(), text);
                assertEquals(1.5, actual.get("font_origin_scale").getAsDouble(), text);
            } else {
                assertTrue(!actual.has("font") || !titleFont.equals(actual.get("font").getAsString()), text);
                assertFalse(actual.has("font_line_height"), text);
                assertFalse(actual.has("font_origin_scale"), text);
            }
        }
        assertEquals(3, server.fontResources().size());
    }

    @Test
    void fallsBackForWholeStringsAndInvalidatesCoverageWhenTheWinningFileChanges() {
        final UiFonts fonts = new UiFonts();
        fonts.load(Map.of("font/font_metadata.json", metadata("Title", "ttf", "font/title"),
                "font/title.ttf", faceWithCmap(bitmapCmap())));
        final String title = fonts.id("Title");
        assertEquals(title, fonts.id("Title", "W\rW"));
        assertEquals(title, fonts.id("Title", "§cWWW"));
        assertNull(fonts.id("Title", "W\nW"));
        assertNull(fonts.id("Title", "W\tW"));
        fonts.load(Map.of("font/title.ttf", faceWithCmap(supplementaryCmap())));
        assertEquals(title, fonts.id("Title", "W😀W"));
    }

    static byte[] bitmapCmap() {
        final ByteBuffer table = ByteBuffer.allocate(48);
        table.putShort(0, (short) 4).putShort(2, (short) 48).putShort(6, (short) 8);
        table.putShort(8, (short) 8).putShort(10, (short) 2);
        final int[] starts = {13, 32, 233, 65535};
        final int[] ends = {13, 126, 233, 65535};
        for (int i = 0; i < 4; i++) {
            table.putShort(14 + i * 2, (short) ends[i]);
            table.putShort(24 + i * 2, (short) starts[i]);
            table.putShort(32 + i * 2, (short) 1);
        }
        return cmap(table.array(), 1);
    }

    static byte[] supplementaryCmap() {
        final ByteBuffer table = ByteBuffer.allocate(52);
        table.putShort(0, (short) 12).putInt(4, 52).putInt(12, 3);
        table.putInt(16, 13).putInt(20, 13).putInt(24, 2);
        table.putInt(28, 32).putInt(32, 126).putInt(36, 3);
        table.putInt(40, 0x1F600).putInt(44, 0x1F601).putInt(48, 100);
        return cmap(table.array(), 10);
    }

    static byte[] cmap(final byte[] subtable, final int encoding) {
        final ByteBuffer bytes = ByteBuffer.allocate(12 + subtable.length);
        bytes.putShort(2, (short) 1).putShort(4, (short) 3).putShort(6, (short) encoding).putInt(8, 12);
        bytes.position(12);
        bytes.put(subtable);
        return bytes.array();
    }

    static byte[] faceWithCmap(final byte[] cmap) {
        final byte[] original = face(1000, 990, -250);
        final ByteBuffer bytes = ByteBuffer.allocate(88 + cmap.length);
        bytes.put(original, 0, 44);
        bytes.putShort(4, (short) 3).putInt(20, 60).putInt(36, 80);
        bytes.putInt(44, 0x636D6170).putInt(52, 88).putInt(56, cmap.length);
        bytes.position(60);
        bytes.put(original, 44, 28).put(cmap);
        return bytes.array();
    }

    private static byte[] metadata(final String name, final String format, final String file) {
        final JsonObject root = new JsonObject();
        final JsonObject font = new JsonObject();
        root.addProperty("version", 1);
        font.addProperty("font_name", name);
        font.addProperty("font_format", format);
        font.addProperty("font_file", file);
        final var fonts = new JsonArray();
        fonts.add(font);
        root.add("fonts", fonts);
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] face(final int units, final int ascent, final int descent) {
        final ByteBuffer bytes = ByteBuffer.allocate(72);
        bytes.putInt(0, 0x00010000);
        bytes.putShort(4, (short) 2);
        bytes.putInt(12, 0x68656164);
        bytes.putInt(20, 44);
        bytes.putInt(24, 20);
        bytes.putShort(62, (short) units);
        bytes.putInt(28, 0x68686561);
        bytes.putInt(36, 64);
        bytes.putInt(40, 8);
        bytes.putShort(68, (short) ascent);
        bytes.putShort(70, (short) descent);
        return bytes.array();
    }

}
