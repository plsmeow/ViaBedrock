/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.IconSize;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.WorldPosition;

import java.util.UUID;

public record LocatorBarUpdate(UUID group, int flags, Boolean visible, WorldPosition position, String texture,
                               IconSize size, Integer color, Boolean clientPositionAuthority, Long actorUniqueId, int action) {

    public static final int POSITION = 1;
    public static final int VISIBILITY = 2;
    public static final int TEXTURE = 4;
    public static final int ICON_SIZE = 8;
    public static final int COLOR = 16;
    public static final int CLIENT_POSITION_AUTHORITY = 32;
    public static final int ALL_FIELDS = 63;
    public static final int NONE = 0;
    public static final int ADD = 1;
    public static final int REMOVE = 2;
    public static final int UPDATE = 3;

}
