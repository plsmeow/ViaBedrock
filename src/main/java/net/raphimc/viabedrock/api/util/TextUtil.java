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
package net.raphimc.viabedrock.api.util;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.mcstructs.text.Style;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import com.viaversion.viaversion.libs.mcstructs.text.TextFormatting;
import com.viaversion.viaversion.libs.mcstructs.text.serializer.LegacyStringDeserializer;
import com.viaversion.viaversion.libs.mcstructs.text.utils.TextUtils;
import net.lenni0451.mcstructs_bedrock.text.BedrockComponent;
import net.lenni0451.mcstructs_bedrock.text.BedrockTextFormatting;
import net.lenni0451.mcstructs_bedrock.text.components.RootBedrockComponent;
import net.lenni0451.mcstructs_bedrock.text.components.TranslationBedrockComponent;
import net.lenni0451.mcstructs_bedrock.text.serializer.BedrockComponentSerializer;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

public final class TextUtil {

    private static final Function<Character, TextFormatting> BEDROCK_FORMATTING_RESOLVER = c -> {
        if (Character.toLowerCase(c) == 'w') {
            return new TextFormatting(0x8CB3FF);
        }
        return Optional.ofNullable(BedrockTextFormatting.getByCode(c)).map(f -> {
            if (f.isColor()) {
                return new TextFormatting(switch (f) {
                        case MINECOIN_GOLD -> 0xDED605;
                        case MATERIAL_EMERALD -> 0x11A036;
                        default -> f.getRgbValue();
                    });
            } else if (f.equals(BedrockTextFormatting.OBFUSCATED)) {
                return TextFormatting.OBFUSCATED;
            } else if (f.equals(BedrockTextFormatting.BOLD)) {
                return TextFormatting.BOLD;
            } else if (f.equals(BedrockTextFormatting.ITALIC)) {
                return TextFormatting.ITALIC;
            } else if (f.equals(BedrockTextFormatting.RESET)) {
                return TextFormatting.RESET;
            } else {
                throw new IllegalArgumentException("Unhandled BedrockTextFormatting: " + f);
            }
        }).orElse(null);
    };

    /**
     * Give every translation its lookup, including translations nested in rawtext "with" arguments.
     * RootBedrockComponent.forEach does not visit those arguments, which left keys such as
     * entity.skeleton.name untranslated inside death.attack.mob. Literal text stays literal.
     */
    public static void setTranslator(final BedrockComponent component, final Function<String, String> translator) {
        if (component instanceof RootBedrockComponent root) {
            for (final BedrockComponent child : root.getComponents()) {
                setTranslator(child, translator);
            }
        } else if (component instanceof TranslationBedrockComponent translation) {
            translation.setTranslator(translator);
            for (final Object argument : translation.getArgs()) {
                if (argument instanceof BedrockComponent nested) {
                    setTranslator(nested, translator);
                }
            }
        }
    }

    /** Resolve item rawtext while keeping ordinary and malformed text literal. */
    public static String resolveRawText(final String value, final Function<String, String> translator) {
        if (!value.stripLeading().startsWith("{")) {
            return value;
        }
        try {
            final var parsed = JsonParser.parseString(value);
            if (!parsed.isJsonObject() || !parsed.getAsJsonObject().has("rawtext")) {
                return value;
            }
            final var root = BedrockComponentSerializer.deserialize(value);
            setTranslator(root, translator);
            return root.asString();
        } catch (final RuntimeException malformed) {
            return value;
        }
    }

    public static String stringToJson(final String text) {
        return textComponentToJson(stringToTextComponent(text));
    }

    public static String textComponentToJson(final TextComponent textComponent) {
        return ProtocolConstants.JAVA_TEXT_COMPONENT_SERIALIZER.serializeJsonString(textComponent);
    }

    public static JsonElement stringToGson(final String text) {
        return textComponentToGson(stringToTextComponent(text));
    }

    public static JsonElement textComponentToGson(final TextComponent textComponent) {
        return ProtocolConstants.JAVA_TEXT_COMPONENT_SERIALIZER.serializeJsonTree(textComponent);
    }

    public static Tag stringToNbt(final String text) {
        return textComponentToNbt(stringToTextComponent(text));
    }

    public static Tag stringToNbt(final String text, final Map<Character, Integer> colors) {
        return textComponentToNbt(stringToTextComponent(text, colors));
    }

    public static Tag stringToNbt(final String text, final UserConnection user) {
        final ResourcePackStorage packs = user.get(ResourcePackStorage.class);
        return stringToNbt(text, packs == null ? Map.of() : packs.getTextFormatting().colors());
    }

    public static Tag textComponentToNbt(final TextComponent textComponent) {
        return ProtocolConstants.JAVA_TEXT_COMPONENT_SERIALIZER.serializeNbtTree(textComponent);
    }

    public static TextComponent stringToTextComponent(final String text) {
        return stringToTextComponent(text, Map.of());
    }

    public static TextComponent stringToTextComponent(final String text, final Map<Character, Integer> colors) {
        final Function<Character, TextFormatting> resolver = c -> {
            final Integer color = colors.get(Character.toLowerCase(c));
            return color == null ? BEDROCK_FORMATTING_RESOLVER.apply(c) : new TextFormatting(color);
        };
        final TextComponent textComponent = LegacyStringDeserializer.parse(appendFormattingCodesAfterColorCode(text, resolver), TextFormatting.COLOR_CHAR, ResetTrackingStyle::new, resolver);
        final AtomicBoolean wasReset = new AtomicBoolean(false);
        TextUtils.iterateAll(textComponent, c -> {
            final Style style = c.getStyle();
            if (style instanceof ResetTrackingStyle resetTrackingStyle && resetTrackingStyle.wasReset) {
                wasReset.set(true);
            }
            if (wasReset.get()) {
                if (!style.isBold()) {
                    style.setBold(false);
                }
                if (!style.isUnderlined()) {
                    style.setUnderlined(false);
                }
                if (!style.isItalic()) {
                    style.setItalic(false);
                }
            }
        });
        return textComponent;
    }

    public static CompoundTag ensureCompoundTag(final Tag tag) {
        if (tag instanceof CompoundTag compoundTag) {
            return compoundTag;
        } else if (tag instanceof StringTag stringTag) {
            final CompoundTag compoundTag = new CompoundTag();
            compoundTag.putString("text", stringTag.getValue());
            return compoundTag;
        } else {
            final CompoundTag compoundTag = new CompoundTag();
            compoundTag.putString("text", "");
            compoundTag.put("extra", new ListTag<>(List.of(tag)));
            return compoundTag;
        }
    }

    /**
     * Preprocesses bedrock text to fix the java client resetting the formatting after a color code
     */
    private static String appendFormattingCodesAfterColorCode(final String s, final Function<Character, TextFormatting> resolver) {
        final char[] chars = s.toCharArray();
        final Set<BedrockTextFormatting> styles = EnumSet.noneOf(BedrockTextFormatting.class);
        final StringBuilder out = new StringBuilder();

        int i = 0;
        while (i < chars.length) {
            final char c = chars[i++];
            out.append(c);
            if (c == BedrockTextFormatting.COLOR_CHAR) {
                if (i < chars.length) {
                    final char code = chars[i++];
                    out.append(code);
                    final BedrockTextFormatting formatting = BedrockTextFormatting.getByCode(code);
                    final TextFormatting resolved = resolver.apply(code);
                    final boolean customColor = resolved != null && resolved.isColor();
                    if (formatting == null && !customColor) {
                        continue;
                    }

                    if (BedrockTextFormatting.RESET.equals(formatting)) {
                        styles.clear();
                    } else if (customColor || formatting.isColor()) {
                        for (BedrockTextFormatting style : styles) {
                            out.append(style.asString());
                        }
                    } else {
                        styles.add(formatting);
                    }
                }
            }
        }
        return out.toString();
    }

    private TextUtil() {
    }

    private static final class ResetTrackingStyle extends Style {

        private boolean wasReset;

        @Override
        public Style setFormatting(final TextFormatting formatting) {
            if (formatting == TextFormatting.RESET) {
                this.wasReset = true;
            }
            return super.setFormatting(formatting);
        }

        @Override
        public Style copy() {
            final ResetTrackingStyle copy = new ResetTrackingStyle();
            copy.setParent(super.copy());
            copy.mergeParent();
            copy.wasReset = this.wasReset;
            return copy;
        }

    }

}
