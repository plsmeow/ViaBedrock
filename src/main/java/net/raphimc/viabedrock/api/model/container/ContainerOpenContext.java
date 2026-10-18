/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.minecraft.BlockPosition;

import java.util.Objects;

/** Native opening fields, distinct from the translated menu type and physical block binding. */
public record ContainerOpenContext(byte nativeType, BlockPosition position, long actorUniqueId) {

    public ContainerOpenContext {
        Objects.requireNonNull(position, "position");
    }

}
