/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.util;

import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;

import java.util.Map;
import java.util.Objects;

/** Value equality for translated Java items. */
public final class JavaItems {

    private JavaItems() {
    }

    /**
     * Compares identifier, amount and component values. {@code StructuredItem.equals} compares the component
     * container by reference, so two translations of the same Bedrock item never compare equal.
     */
    public static boolean same(final Item first, final Item second) {
        if (first == second) {
            return true;
        }
        if (!(first instanceof StructuredItem firstItem) || !(second instanceof StructuredItem secondItem)) {
            return Objects.equals(first, second);
        }
        return firstItem.identifier() == secondItem.identifier() && firstItem.amount() == secondItem.amount()
                && firstItem.dataContainer().data().equals(secondItem.dataContainer().data());
    }

    public static boolean same(final Map<Integer, Item> first, final Map<Integer, Item> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (final Map.Entry<Integer, Item> entry : first.entrySet()) {
            if (!same(entry.getValue(), second.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

}
