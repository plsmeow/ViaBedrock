/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

/** Native held-name/category cache and actor-exclusion recheck flag, retained for an active component's lifetime. */
public final class CameraAimAssistHeldItem {

    private String item = "";
    private String category = "";
    private boolean liquidItem;
    private boolean targetLiquids;
    private boolean recheckExclusions;

    public void capture(final int tick, final boolean removed, final String item, final String preset,
                        final CameraAimAssistPolicies policies, final boolean inLiquid) {
        if ((tick & 1) == 0 || removed) {
            return;
        }
        this.recheckExclusions = false;
        if (!this.item.equals(item) || this.category.isEmpty()) {
            this.item = item;
            this.category = policies.category(preset, item);
            this.liquidItem = policies.liquidItem(preset, item);
            this.recheckExclusions = true;
        }
        this.targetLiquids = this.liquidItem && !inLiquid;
    }

    public String item() {
        return this.item;
    }

    public String category() {
        return this.category;
    }

    public boolean liquidItem() {
        return this.liquidItem;
    }

    public boolean targetLiquids() {
        return this.targetLiquids;
    }

    public boolean recheckExclusions() {
        return this.recheckExclusions;
    }

}
