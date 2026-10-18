/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;

import java.util.List;
import java.util.Objects;

/** The native typed crafting-table component, independently of its admission and state selection. */
public record NativeCraftingContext(int gridSize, String tableName, List<String> tags) {

    public static final List<String> DEFAULT_TAGS = List.of("crafting_table");

    public NativeCraftingContext {
        Objects.requireNonNull(tableName);
        tags = List.copyOf(tags);
    }

    public static NativeCraftingContext read(final CompoundTag data) {
        final int grid = data.get("grid_size") instanceof IntTag value ? value.asInt() : 0;
        final String name = data.get("table_name") instanceof StringTag value ? value.getValue() : "";
        final List<String> tags = data.get("crafting_tags") instanceof ListTag<?> values
                ? values.getValue().stream().map(tag -> tag instanceof StringTag text ? text.getValue() : "").toList() : List.of();
        return new NativeCraftingContext(grid, name, tags);
    }

}
