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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Acquired native fonts retain case-sensitive families and pack-local bitmap metadata. */
final class UiFonts {

    // The native TrueTypeFont display transform scales both glyph axes after cache normalization.
    static final double TTF_DISPLAY_SCALE = 1.5D;
    private static final int MAX_FONTS = 256;
    private static final int MAX_FONT_BYTES = 16 << 20;
    private static final String RUNE_FONT_DEFINITION = "assets/minecraft/font/alt.json";
    private final UiBitmapFonts bitmaps = new UiBitmapFonts();
    private final Map<String, byte[]> files = new LinkedHashMap<>();
    private final Map<String, String> families = new LinkedHashMap<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();
    private final Map<String, Integer> renderHeights = new LinkedHashMap<>();
    private final Map<String, UiFontGlyphs> fileGlyphs = new LinkedHashMap<>();

    void load(final Map<String, byte[]> layer) {
        this.load(layer, true);
    }

    /** Downloaded packs retain file precedence without replacing native font registrations. */
    void load(final Map<String, byte[]> layer, final boolean registerDefinitions) {
        this.bitmaps.load(layer);
        layer.forEach((path, bytes) -> {
            if (path.startsWith("font/") && JsonUiProgram.safePath(path)
                    && path.endsWith(".ttf") && bytes.length <= MAX_FONT_BYTES && (this.files.containsKey(path) || this.files.size() < MAX_FONTS)) {
                this.files.put(path, bytes);
                this.fileGlyphs.remove(path);
            }
        });
        final byte[] metadata = layer.get("font/font_metadata.json");
        if (!registerDefinitions || metadata == null || metadata.length > JsonUiProgram.MAX_PAYLOAD_BYTES) {
            return;
        }
        try {
            final JsonObject root = JsonParser.parseString(new String(metadata, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!root.has("version") || root.get("version").getAsInt() != 1 || !root.has("fonts")) {
                return;
            }
            for (final JsonElement entry : root.getAsJsonArray("fonts")) {
                if (!entry.isJsonObject()) {
                    continue;
                }
                final JsonObject font = entry.getAsJsonObject();
                if (!font.has("font_name") || !font.has("font_format") || !font.has("font_file")) {
                    continue;
                }
                final String name = font.get("font_name").getAsString();
                if (name.isEmpty() || name.length() > 256 || !this.families.containsKey(name) && this.families.size() >= MAX_FONTS) {
                    continue;
                }
                // A newer declaration also overrides a previously supported family with an unsupported format.
                this.families.remove(name);
                this.renderHeights.remove(name);
                if (!"ttf".equals(font.get("font_format").getAsString())) {
                    continue;
                }
                final String source = font.get("font_file").getAsString();
                final String path = source.endsWith(".ttf") ? source : source + ".ttf";
                if (path.startsWith("font/") && JsonUiProgram.safePath(path)) {
                    final int height = font.has("target_font_render_size") ? font.get("target_font_render_size").getAsInt() : 64;
                    if (height > 0 && height < 256) {
                        this.families.put(name, path);
                        this.renderHeights.put(name, height);
                    }
                }
            }
            if (root.has("font_aliases") && root.get("font_aliases").isJsonArray()) {
                for (final JsonElement entry : root.getAsJsonArray("font_aliases")) {
                    if (!entry.isJsonObject()) {
                        continue;
                    }
                    final JsonObject alias = entry.getAsJsonObject();
                    final String name = JsonUiProgram.string(alias, "alias");
                    if (name.isEmpty() || name.length() > 256 || !this.aliases.containsKey(name)
                            && this.aliases.size() + this.families.size() >= MAX_FONTS) {
                        continue;
                    }
                    this.aliases.remove(name);
                    if (alias.has("font_scale_factor_override") || !alias.has("fonts") || !alias.get("fonts").isJsonArray()
                            || alias.getAsJsonArray("fonts").isEmpty()) {
                        continue;
                    }
                    // A whole-string face is available only for an unrestricted, unscaled primary.
                    final JsonElement first = alias.getAsJsonArray("fonts").get(0);
                    if (!first.isJsonObject()) {
                        continue;
                    }
                    final JsonObject reference = first.getAsJsonObject();
                    if (reference.has("font_ranges") || reference.has("font_scale") && reference.get("font_scale").getAsDouble() != 1) {
                        continue;
                    }
                    final String family = JsonUiProgram.string(reference, "font_reference");
                    if (!family.isEmpty() && family.length() <= 256) {
                        this.aliases.put(name, family);
                    }
                }
            }
        } catch (final RuntimeException ignored) {
            // An unusable optional font does not disable the server's entire UI program.
        }
    }

    String id(final String name) {
        final String family = this.family(name);
        if (family == null) {
            return null;
        }
        final String path = this.families.get(family);
        return path != null && metrics(this.files.get(path), this.renderHeights.getOrDefault(family, 64)) != null ? identifier(family) : null;
    }

    String id(final String name, final String text) {
        final String declared = this.id(name);
        if (declared != null) {
            final UiFontGlyphs glyphs = this.glyphs(name);
            // Older transported programs have identifiers without coverage metadata.
            if (glyphs == null || glyphs.supports(text)) {
                return declared;
            }
        }
        if (name.equals("unicode")) {
            return "viabedrock:unicode";
        }
        if (name.equals("rune") && this.bitmaps.resources().containsKey(RUNE_FONT_DEFINITION)) {
            // Native draws rune labels with the ascii_sga atlas, which converts to Java's alt font.
            return "minecraft:alt";
        }
        final String characters = this.bitmapCharacters();
        if (characters.isEmpty()) {
            return null;
        }
        // Native bitmap labels switch the whole string when any visible character needs Unicode.
        int offset = 0;
        while (offset < text.length()) {
            final int character = text.codePointAt(offset);
            offset += Character.charCount(character);
            if (character == '§' && offset < text.length()) {
                offset += Character.charCount(text.codePointAt(offset));
            } else if (!Character.isWhitespace(character) && characters.indexOf(character) < 0) {
                return "viabedrock:unicode";
            }
        }
        return null;
    }

    private String family(final String name) {
        String family = name;
        for (int depth = 0; depth < MAX_FONTS; depth++) {
            final String parent = this.aliases.get(family);
            if (parent == null) {
                return family;
            }
            family = parent;
        }
        return null;
    }

    private UiFontGlyphs glyphs(final String name) {
        final String family = this.family(name);
        final String path = family == null ? null : this.families.get(family);
        return path == null || metrics(this.files.get(path), this.renderHeights.getOrDefault(family, 64)) == null
                ? null
                : this.fileGlyphs.computeIfAbsent(path, value -> UiFontGlyphs.read(this.files.get(value)));
    }

    String bitmapCharacters() {
        final String characters = this.bitmaps.characters();
        return characters;
    }

    Map<String, String> ids() {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final String name : this.families.keySet()) {
            final String id = this.id(name);
            if (id != null) {
                result.put(name, id);
            }
        }
        for (final String name : this.aliases.keySet()) {
            final String id = this.id(name);
            if (id != null) {
                result.put(name, id);
            }
        }
        return Collections.unmodifiableMap(result);
    }

    Double lineHeight(final String name) {
        final String family = this.family(name);
        final String path = family == null ? null : this.families.get(family);
        final Metrics metrics = path != null ? metrics(this.files.get(path), this.renderHeights.getOrDefault(family, 64)) : null;
        if (metrics != null) {
            return metrics.lineHeight();
        }
        return null;
    }

    Map<String, byte[]> bitmapResources() {
        return this.bitmaps.resources();
    }

    Map<String, byte[]> resources() {
        final Map<String, byte[]> result = new LinkedHashMap<>();
        this.families.forEach((name, path) -> {
            final byte[] bytes = this.files.get(path);
            final Metrics metrics = metrics(bytes, this.renderHeights.getOrDefault(name, 64));
            if (metrics == null) {
                return;
            }
            final String id = identifier(name);
            final String resource = id.substring("viabedrock:".length());
            final JsonObject face = new JsonObject();
            face.addProperty("type", "ttf");
            face.addProperty("file", id + ".ttf");
            face.addProperty("size", metrics.size());
            face.addProperty("oversample", 8);
            final JsonArray shift = new JsonArray();
            shift.add(0);
            // Java 26.3 GlyphBitmap uses a seven-unit baseline; native TTF normalizes hhea descent.
            shift.add(metrics.baseline() - 7);
            face.add("shift", shift);
            final JsonObject fallback = new JsonObject();
            fallback.addProperty("type", "reference");
            fallback.addProperty("id", "minecraft:default");
            final JsonArray providers = new JsonArray();
            providers.add(face);
            providers.add(fallback);
            final JsonObject definition = new JsonObject();
            definition.add("providers", providers);
            result.put("assets/viabedrock/font/" + resource + ".json", definition.toString().getBytes(StandardCharsets.UTF_8));
            result.put("assets/viabedrock/font/" + resource + ".ttf", bytes);
            final JsonObject nativeLayout = new JsonObject();
            nativeLayout.addProperty("render_height", this.renderHeights.getOrDefault(name, 64));
            final JsonObject nativeMetadata = new JsonObject();
            nativeMetadata.add("viabedrock:truetype", nativeLayout);
            result.put("assets/viabedrock/font/" + resource + ".ttf.mcmeta", nativeMetadata.toString().getBytes(StandardCharsets.UTF_8));
        });
        return Collections.unmodifiableMap(result);
    }

    /** Normalize the native hhea cache, then apply its TTF display transform to outline and baseline. */
    static Metrics metrics(final byte[] bytes) {
        return metrics(bytes, 64);
    }

    static Metrics metrics(final byte[] bytes, final int renderHeight) {
        if (renderHeight <= 0 || renderHeight >= 256 || bytes == null || bytes.length < 12) {
            return null;
        }
        try {
            final ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
            if (buffer.getInt(0) != 0x00010000) {
                return null;
            }
            final int count = Short.toUnsignedInt(buffer.getShort(4));
            if (count > 256 || 12L + count * 16L > bytes.length) {
                return null;
            }
            int units = 0;
            int ascent = 0;
            int descent = 0;
            int gap = 0;
            for (int index = 0; index < count; index++) {
                final int record = 12 + index * 16;
                final int tag = buffer.getInt(record);
                final long offset = Integer.toUnsignedLong(buffer.getInt(record + 8));
                final long length = Integer.toUnsignedLong(buffer.getInt(record + 12));
                if (offset + length > bytes.length) {
                    return null;
                }
                if (tag == 0x68656164 && length >= 20) {
                    units = Short.toUnsignedInt(buffer.getShort((int) offset + 18));
                } else if (tag == 0x68686561 && length >= 8) {
                    ascent = buffer.getShort((int) offset + 4);
                    descent = buffer.getShort((int) offset + 6);
                    if (length >= 10) {
                        gap = buffer.getShort((int) offset + 8);
                    }
                }
            }
            if (units < 16 || ascent <= descent || ascent - descent > 65535) {
                return null;
            }
            final float scale = (float) renderHeight / (ascent - descent);
            final double size = 8D * units / (ascent - descent);
            final double baseline = 8D + (int) (descent * scale) * 8D / renderHeight;
            final double lineHeight = ((int) (ascent * scale) - (int) (descent * scale) + (int) (gap * scale)) * 8D / renderHeight * TTF_DISPLAY_SCALE;
            return lineHeight > 0 && lineHeight <= 4096 ? new Metrics(size * TTF_DISPLAY_SCALE, baseline * TTF_DISPLAY_SCALE, lineHeight) : null;
        } catch (final IndexOutOfBoundsException ignored) {
            return null;
        }
    }

    private static String identifier(final String name) {
        try {
            return "viabedrock:server_ui/" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(name.getBytes(StandardCharsets.UTF_8)), 0, 16);
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    record Metrics(double size, double baseline, double lineHeight) { }

}
