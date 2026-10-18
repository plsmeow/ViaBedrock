/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

/** Native slot, cursor and recipe labels share this count text producer. */
public final class InventoryStackCount {

    private InventoryStackCount() {
    }

    public static String format(final int count) {
        if (count < 2) {
            return "";
        }
        return count > 99 ? "99+" : Integer.toString(count);
    }

}
