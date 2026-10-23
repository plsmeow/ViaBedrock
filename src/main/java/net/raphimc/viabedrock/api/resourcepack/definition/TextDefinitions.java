/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.resourcepack.definition;

import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class TextDefinitions {

    private final LanguageLookup language;

    public TextDefinitions(final ResourcePackStorage resourcePackStorage) {
        this(resourcePackStorage.getPackStackBottomToTop());
    }

    /** Uses already accepted layers in their resolved bottom-to-top order. */
    public TextDefinitions(final Iterable<ResourcePack> packs) {
        final Map<String, String> translations = new HashMap<>();
        for (final ResourcePack pack : packs) {
            if (pack.content().contains("texts/en_US.lang")) {
                translations.putAll(pack.content().getLang("texts/en_US.lang"));
            }
        }
        final Map<String, String> snapshot = Map.copyOf(translations);
        this.language = new LanguageLookup(key -> {
            final String value = snapshot.get(NbtUtf8.decode(key));
            return value == null ? null : NbtUtf8.encode(value);
        });
    }

    public String translate(final String text, final Object... args) {
        return NbtUtf8.decode(this.translate(NbtUtf8.encode(text), Arrays.stream(args)
                .map(argument -> NbtUtf8.encode(String.valueOf(argument))).toList()));
    }

    /** Native bytes from the current English table, before conversion to Java display text. */
    public byte[] translate(final byte[] text, final List<byte[]> arguments) {
        return LanguageTranslations.translate(text, arguments, this.language);
    }

    public String get(final String key) {
        final byte[] value = this.language.apply(NbtUtf8.encode(key));
        return value == null ? key : NbtUtf8.decode(value);
    }

    public Function<String, String> lookup() {
        return this::get;
    }

    /** Integer labels use raw lookup followed by printf, independently of language token expansion. */
    public String formatInteger(final String key, final int value) {
        return LanguageIntegerFormat.format(this.get(key), value);
    }

}
