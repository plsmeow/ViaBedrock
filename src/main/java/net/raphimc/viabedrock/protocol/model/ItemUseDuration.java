/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;

public final class ItemUseDuration {

    private ItemUseDuration() {
    }

    /** Network item properties carry ticks, unlike the authored use-modifiers component's seconds. */
    public static Integer fromNetworkComponents(final CompoundTag components) {
        if (components.get("item_properties") instanceof CompoundTag properties
                && properties.get("use_duration") instanceof IntTag ticks && ticks.asInt() >= 0) {
            return ticks.asInt();
        }
        return null;
    }

}
