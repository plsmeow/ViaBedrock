/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeItemNamesTest {

    @Test
    void keepsCustomPresenceDistinctFromEmptyTextAndDefinitionAbsence() {
        final var data = new CompoundTag();
        final var display = new CompoundTag();
        data.put("display", display);
        assertNull(NativeItemNames.customName(data, false));
        display.put("Name", new IntTag(7));
        data.put("title", new StringTag("Title"));
        assertEquals("", NativeItemNames.customName(data, false));
        assertEquals("Title", NativeItemNames.customName(data, true));
        assertEquals("Title", NativeItemNames.primary(true, data, true,
                () -> fail("Custom names must skip ordinary production"), key -> fail(), (key, args) -> fail()));
        assertEquals("", NativeItemNames.primary(false, data, true,
                () -> fail("Missing definitions must skip ordinary production"), key -> fail(), (key, args) -> fail()));
        final String custom = "Custom\0" + (char) 0xDCFF;
        display.put("Name", new StringTag(custom));
        display.put("FilteredName", new StringTag("Filtered"));
        data.put("filteredTitle", new StringTag("Filtered title"));
        assertEquals(custom, NativeItemNames.customName(data, true));
    }

    @Test
    void appliesTypedAppendPrecedenceAndRetainsTheEmptyFirstFormatArgument() {
        final var data = new CompoundTag();
        data.put("AppendCustomName", new IntTag(1));
        data.put("CustomName", new StringTag(" suffix"));
        assertEquals("Base", NativeItemNames.primary(true, data, false, () -> "Base", key -> fail(), (key, args) -> fail()));
        data.put("AppendCustomName", new ByteTag((byte) -1));
        assertEquals("Base suffix", NativeItemNames.primary(true, data, false, () -> "Base", key -> fail(), (key, args) -> fail()));
        data.put("GroupName", new StringTag("group"));
        data.put("BodyID", new StringTag("body"));
        final List<String> calls = new ArrayList<>();
        assertEquals("Base group", NativeItemNames.primary(true, data, false, () -> "Base", key -> {
            calls.add(key);
            return " " + key;
        }, (key, args) -> fail()));
        assertEquals(List.of("group"), calls);
        data.put("GroupName", new StringTag(""));
        data.put("Color2ID", new StringTag("second"));
        assertEquals("Base formatted", NativeItemNames.primary(true, data, false, () -> "Base", key -> key, (key, args) -> {
            assertEquals("body", key);
            assertEquals(List.of(""), args);
            return " formatted";
        }));
        data.put("ColorID", new StringTag("first"));
        assertEquals("Base formatted", NativeItemNames.primary(true, data, false, () -> "Base", key -> key, (key, args) -> {
            assertEquals(List.of("first", "second"), args);
            return " formatted";
        }));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_ITEM_NAMES", matches = ".+")
    void matchesNativeUnfilteredSelectionAndAppendCases() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_ITEM_NAMES")))).getAsJsonObject();
        final var translations = fixture.getAsJsonObject("translations");
        int cases = 0;
        for (final var element : fixture.getAsJsonArray("rows")) {
            final var row = element.getAsJsonObject();
            final var data = row.get("data").isJsonNull() ? null : compound(row.getAsJsonObject("data"));
            final boolean writtenBook = row.get("writtenBook").getAsBoolean();
            final String expectedCustom = row.get("custom").isJsonNull() ? null : row.get("custom").getAsString();
            assertEquals(expectedCustom, NativeItemNames.customName(data, writtenBook), "custom case " + cases);
            assertEquals(row.get("primary").getAsString(), NativeItemNames.primary(row.get("registered").getAsBoolean(), data, writtenBook,
                    () -> row.get("ordinary").getAsString(), key -> translate(translations, key), (key, args) -> {
                        String text = translate(translations, key);
                        for (int index = 0; index < args.size(); index++) {
                            text = text.replace("%" + (index + 1), args.get(index));
                        }
                        return text;
                    }), "primary case " + cases);
            cases++;
        }
        assertEquals(fixture.get("cases").getAsInt(), cases);
    }

    @Test
    void bundleDescriptionsMatchNativeNamespaceAndMissingTranslationFallbacks() throws Exception {
        try (var stream = getClass().getResourceAsStream("/inventory/native-bundle-description.json")) {
            assertNotNull(stream);
            final var fixture = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (final var element : fixture.getAsJsonArray("rows")) {
                final var row = element.getAsJsonObject();
                final var translations = row.getAsJsonObject("translations");
                final var calls = new ArrayList<String>();
                final String actual = NativeItemNames.bundleEmptyDescription(row.get("identifier").getAsString(), key -> {
                    calls.add(key);
                    return translate(translations, key);
                });
                assertEquals(row.get("text").getAsString(), actual);
                assertEquals(row.getAsJsonArray("keys").asList().stream().map(value -> value.getAsString()).toList(), calls);
            }
        }
    }

    private static String translate(final JsonObject translations, final String key) {
        return translations.has(key) ? translations.get(key).getAsString() : key;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_PRIMARY_COMPOSITION", matches = ".+")
    void primaryAndOrdinaryNamesComposeWithTheNativeLanguageManager() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_PRIMARY_COMPOSITION")))).getAsJsonObject();
        final var hex = HexFormat.of();
        int cases = 0;
        for (final var element : fixture.getAsJsonArray("rows")) {
            final var row = element.getAsJsonObject();
            final var table = row.has("translations") ? row.getAsJsonObject("translations") : fixture.getAsJsonObject("translations");
            final var translations = new HashMap<String, String>();
            table.entrySet().forEach(entry -> translations.put(entry.getKey(), entry.getValue().getAsString()));
            final var content = mock(Content.class);
            when(content.contains("texts/en_US.lang")).thenReturn(true);
            when(content.getLang("texts/en_US.lang")).thenReturn(translations);
            final var pack = mock(ResourcePack.class);
            when(pack.content()).thenReturn(content);
            final var storage = mock(ResourcePackStorage.class);
            when(storage.getPackStackBottomToTop()).thenReturn(List.of(pack));
            final var texts = new TextDefinitions(storage);
            final CompoundTag data = row.get("data").isJsonNull() ? null : compound(row.getAsJsonObject("data"));
            final String key = row.get("ordinaryKey").getAsString();
            final boolean registered = row.get("registered").getAsBoolean();
            final boolean writtenBook = row.get("writtenBook").getAsBoolean();
            final byte[] expected = hex.parseHex(row.get("result").getAsString());
            assertNativeBytes(expected, NativeItemNames.primary(registered, data, writtenBook,
                    () -> texts.translate(key), texts::translate, (body, arguments) -> texts.translate(body, arguments.toArray())),
                    "native primary composition " + cases);
            if (registered && NativeItemNames.customName(data, writtenBook) == null) {
                assertNativeBytes(expected, NativeItemNames.ordinary(data,
                        () -> texts.translate(key), texts::translate, (body, arguments) -> texts.translate(body, arguments.toArray())),
                        "native ordinary composition " + cases);
            }
            cases++;
        }
        assertEquals(2442, cases);
    }

    private static void assertNativeBytes(final byte[] expected, final String actual, final String context) {
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.TAG_LE.write(buffer, new StringTag(actual));
            assertEquals(8, buffer.readUnsignedByte());
            assertEquals(0, buffer.readUnsignedShortLE());
            final byte[] bytes = new byte[buffer.readUnsignedShortLE()];
            buffer.readBytes(bytes);
            assertFalse(buffer.isReadable());
            assertArrayEquals(expected, bytes, context);
        } finally {
            buffer.release();
        }
    }

    private static CompoundTag compound(final JsonObject object) {
        final var result = new CompoundTag();
        for (final var entry : object.entrySet()) {
            final var value = entry.getValue().getAsJsonArray();
            final Tag tag = switch (value.get(0).getAsInt()) {
                case 1 -> new ByteTag(value.get(1).getAsByte());
                case 3 -> new IntTag(value.get(1).getAsInt());
                case 8 -> new StringTag(value.get(1).getAsString());
                case 10 -> compound(value.get(1).getAsJsonObject());
                default -> throw new IllegalArgumentException("Unsupported fixture tag");
            };
            result.put(entry.getKey(), tag);
        }
        return result;
    }

}
