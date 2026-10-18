/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import net.raphimc.viabedrock.api.model.NativeBundleTooltipData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bedrock 1.26.60.5 bundle cells retain their original dynamic-container slots. */
public record BundleTooltipLayout(int rows, int columns, int visibleCells, int hiddenEntries,
                                  int hiddenItemCount, List<Integer> sourceSlots) {

    public BundleTooltipLayout {
        sourceSlots = List.copyOf(sourceSlots);
    }

    public static BundleTooltipLayout resolve(final NativeBundleTooltipData contents) {
        final var amounts = contents.amounts();
        final List<Integer> occupied = new ArrayList<>();
        for (int slot = 0; slot < amounts.size(); slot++) {
            if (amounts.get(slot) != 0) {
                occupied.add(slot);
            }
        }
        final int count = occupied.size();
        final int shown = Math.min(count, contents.viewableSlots());
        int columns = 4;
        int rows = 0;
        if (shown != 0) {
            rows = (int) Math.ceil((float) Math.sqrt(6.0F * shown / 11.0F));
            columns = (int) Math.ceil((float) shown / rows);
        }
        if (columns < 4 || shown == 0) {
            columns = 4;
            rows = (int) Math.ceil(shown * 0.25F);
        }
        final int capacity = columns * rows;
        final int visible = capacity < count ? (count - 1) % columns + (rows - 1) * columns : count;
        final int hidden = count - visible;
        int hiddenItems = 0;
        // Native sums this raw prefix, including holes, before its visible-cell mapping.
        for (int slot = 0; slot < hidden; slot++) {
            hiddenItems += amounts.get(slot);
        }
        final List<Integer> cells = new ArrayList<>(Collections.nCopies(capacity, -1));
        final int padding = (columns - 1) * count % columns;
        final int last = capacity - 1 - (hidden > 0 ? 1 : 0);
        for (int cell = padding; cell <= last; cell++) {
            final int index = padding + count - 1 - cell;
            if (index >= 0 && index < count) {
                cells.set(cell, occupied.get(index));
            }
        }
        return new BundleTooltipLayout(rows, columns, visible, hidden, hiddenItems, cells);
    }

}
