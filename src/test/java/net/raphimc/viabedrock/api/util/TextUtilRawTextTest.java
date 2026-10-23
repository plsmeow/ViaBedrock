/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.util;

import java.util.Map;
import java.util.function.Function;
import net.lenni0451.mcstructs_bedrock.text.serializer.BedrockComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextUtilRawTextTest {

    private static final Function<String, String> ENGLISH = key -> Map.of(
            "death.attack.mob", "%1$s was slain by %2$s",
            "entity.skeleton.name", "Skeleton",
            "Player", "Translated literal").getOrDefault(key, key);

    @Test
    void nestedRawTextTranslationsUseTheSameLookupAndLiteralTextStaysLiteral() {
        final String message = """
                {"rawtext":[{"translate":"death.attack.mob","with":{"rawtext":[{"text":"Player"},{"translate":"entity.skeleton.name"}]}}]}""";
        final var root = BedrockComponentSerializer.deserialize(message);
        TextUtil.setTranslator(root, ENGLISH);
        assertEquals("Player was slain by Skeleton", root.asString());
        assertEquals("Player was slain by Skeleton", TextUtil.resolveRawText(message, ENGLISH));
    }

}
