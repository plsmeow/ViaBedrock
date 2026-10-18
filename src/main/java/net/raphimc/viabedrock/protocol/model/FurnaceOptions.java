/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

/** Native per-family preferences; retain unknown enum values without interpreting them. */
public record FurnaceOptions(int furnaceType, int leftTab, boolean filtering, int layout) {

    public FurnaceOptions {
        if (furnaceType < 0 || furnaceType > 255) {
            throw new IllegalArgumentException("Furnace type exceeds its wire range");
        }
    }

}
