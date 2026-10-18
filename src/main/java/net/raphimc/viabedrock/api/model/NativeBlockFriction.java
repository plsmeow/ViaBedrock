/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;

/** Retained-motion coefficients read from the native block cache. */
public final class NativeBlockFriction {

    private NativeBlockFriction() {
    }

    /** Only for hardcoded types from the pinned vanilla palette, excluding server-defined blocks. */
    public static float vanilla(final String identifier) {
        return switch (identifier) {
            case "minecraft:air", "minecraft:unknown" -> 0.9F;
            case "minecraft:blue_ice" -> 0.989F;
            case "minecraft:ice", "minecraft:packed_ice", "minecraft:frosted_ice" -> 0.98F;
            case "minecraft:slime", "minecraft:honey_block" -> 0.8F;
            default -> 0.6F;
        };
    }

    /** Null leaves unresolved defaults and component forms unknown to the consumer. */
    public static Float explicit(final CompoundTag components) {
        if (components == null || !(components.get("minecraft:friction") instanceof CompoundTag friction)) {
            return null;
        }
        return 1F - (friction.get("value") instanceof FloatTag value ? value.asFloat() : 0F);
    }

}
