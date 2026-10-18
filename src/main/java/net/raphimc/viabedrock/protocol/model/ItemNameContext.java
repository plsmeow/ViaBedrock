/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Connection-owned sources stay lazy until the receiving native name method needs them. */
public record ItemNameContext(BiFunction<String, Short, String> blockNames, Function<String, String> translate,
                              Supplier<BaseGameVersion> baseGameVersion) {

    public ItemNameContext {
        Objects.requireNonNull(blockNames);
        Objects.requireNonNull(translate);
        Objects.requireNonNull(baseGameVersion);
    }

}
