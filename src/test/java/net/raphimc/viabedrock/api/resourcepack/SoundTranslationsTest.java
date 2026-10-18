/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack;

import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class SoundTranslationsTest {

    @Test
    void deferredLocalesKeepTheirSnapshotWhenTheInputChanges() {
        final byte[] german = "key=original".getBytes(StandardCharsets.UTF_8);
        final Map<String, byte[]> pack = new HashMap<>(Map.of("texts/de_DE.lang", german));
        final var translations = new SoundTranslations(List.of(pack));
        java.util.Arrays.fill(german, (byte) 'x');
        pack.clear();
        assertEquals("original", translations.translate("key", "de_DE"));
    }

    @Test
    void concurrentLocaleChangesKeepOverridesAndEnglishFallbacksIsolated() throws Exception {
        final var lower = new SoundTranslations(List.of(Map.of(
                "texts/en_US.lang", "fallback=english\nkey=base".getBytes(StandardCharsets.UTF_8),
                "texts/de_DE.lang", "key=deutsch".getBytes(StandardCharsets.UTF_8))));
        final var upper = lower.withOverrides(List.of(Map.of(
                "texts/fr_FR.lang", "key=français\nempty=".getBytes(StandardCharsets.UTF_8),
                "texts/en_US.lang", "key=override".getBytes(StandardCharsets.UTF_8))));
        try (var executor = Executors.newFixedThreadPool(4)) {
            final var calls = IntStream.range(0, 60).mapToObj(index -> (Callable<String>) () -> switch (index % 3) {
                case 0 -> upper.translate("key", "de_DE");
                case 1 -> upper.translate("key", "FR_fr");
                default -> upper.translate("key", "unknown");
            }).toList();
            final var results = executor.invokeAll(calls);
            for (int index = 0; index < results.size(); index++) {
                assertEquals(List.of("deutsch", "français", "override").get(index % 3), results.get(index).get());
            }
        }
        assertEquals("english", upper.translate("fallback", "fr_FR"));
        assertEquals("", upper.translate("empty", "fr_FR"));
        assertEquals("base", lower.translate("key", "unknown"));
    }

    @Test
    void resolvesLocaleOverridesAndFallbacksFromTheSharedArchive() throws Exception {
        final var lower = new InMemoryContent();
        final var upper = new InMemoryContent();
        lower.putString("texts/en_US.lang", "first=base\nsecond=fallback\nempty=base\n");
        lower.putString("texts/de_DE.lang", "first=lower\n");
        lower.put("sounds/test.ogg", new byte[]{1});
        upper.putString("texts/en_US.lang", "second=upper\nmissing=english\n");
        upper.putString("texts/de_DE.lang", "## comment\nfirst=old\r\nfirst=selected=a ## note\nempty=\r\n");
        upper.put("textures/test.png", new byte[]{2});
        final List<ResourcePack> sources = List.of(lower, upper).stream().map(content -> {
            content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"name\":\"test\",\"uuid\":\""
                    + UUID.randomUUID() + "\",\"version\":[1,0,0]}}");
            return new ResourcePack(content);
        }).toList();
        final var exported = BedrockResourcePackPayloads.export("1.26.60", sources, ignored -> true);
        final var accepted = BedrockResourcePackPayloads.prepare(exported.getJson("pack.mcmeta").getAsJsonObject(BedrockResourcePackPayloads.METADATA_SECTION),
                sha -> new ByteArrayInputStream(exported.get(BedrockResourcePackPayloads.PAYLOAD_DIRECTORY + sha + ".mcpack")));
        final var packs = NativeActorLibrary.effects(BedrockResourcePackPayloads.decode(accepted));
        final var translations = new SoundTranslations(packs);
        assertEquals("selected=a", translations.translate("first", "de_de"));
        assertEquals("upper", translations.translate("second", "de_DE"));
        assertEquals("english", translations.translate("missing", "de_de"));
        assertEquals("", translations.translate("empty", "de_de"));
        assertEquals("base", translations.translate("first", "unknown"));
        assertEquals("absent", translations.translate("absent", "de_de"));
    }

    @Test
    void overlaysReuseInheritedLocalesBeforeFallingBackToHigherEnglish() {
        final var builtin = new SoundTranslations(List.of(Map.of(
                "texts/de_DE.lang", "local=localized\nempty=localized\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "texts/en_US.lang", "local=english\nfallback=lower\n".getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        assertSame(builtin, builtin.withOverrides(List.of(Map.of("textures/test.png", new byte[]{1}))));
        final var overlay = builtin.withOverrides(List.of(Map.of(
                "texts/en_US.lang", "local=upper\nfallback=upper\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "texts/de_DE.lang", "empty=\n".getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        assertEquals("localized", overlay.translate("local", "de_DE"));
        assertEquals("upper", overlay.translate("local", "unknown"));
        assertEquals("upper", overlay.translate("fallback", "de_de"));
        assertEquals("", overlay.translate("empty", "de_de"));
        assertEquals("lower", builtin.translate("fallback", "unknown"));
        assertEquals("missing", overlay.translate("missing", "de_de"));
    }

}
