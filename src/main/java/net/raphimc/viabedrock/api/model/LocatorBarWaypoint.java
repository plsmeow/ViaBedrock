/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.model.Position3f;

public record LocatorBarWaypoint(boolean visible, WorldPosition position, String texture, IconSize size, int color,
                                 boolean clientPositionAuthority, Long actorUniqueId) {

    public static final LocatorBarWaypoint EMPTY = new LocatorBarWaypoint(false, null, "", IconSize.ZERO, -1, false, null);

    public record WorldPosition(Position3f position, int dimension) {
    }

    public record IconSize(float width, float height) {
        public static final IconSize ZERO = new IconSize(0F, 0F);
    }

}
