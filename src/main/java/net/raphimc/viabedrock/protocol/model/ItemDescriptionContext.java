/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/** Description sources are evaluated only by the selected definition's producer. */
public record ItemDescriptionContext(Function<String, String> translate, Supplier<BaseGameVersion> baseGameVersion,
                                     ToIntFunction<BedrockItem> auxiliary, Function<CompoundTag, BedrockItem> savedItem,
                                     Function<BedrockItem, String> primaryName, BiFunction<String, Integer, String> formatInteger) {

    public ItemDescriptionContext {
        Objects.requireNonNull(translate);
        Objects.requireNonNull(baseGameVersion);
        Objects.requireNonNull(auxiliary);
        Objects.requireNonNull(savedItem);
        Objects.requireNonNull(primaryName);
        Objects.requireNonNull(formatInteger);
    }

}
