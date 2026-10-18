/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

/**
 * A resolved HUD scene and its native lifetime. Frontends resolve it from {@link NativeHudInputs}; an empty scene
 * clears its kind.
 */
public record NativeHudMessage(String scene, boolean restart, int ticks) {

    /** Keep a factory instance until an authored animation destroys its controls. */
    public static final int ANIMATION_LIFETIME = -1;
    public static final int MAX_BYTES = 16 << 20;

    public NativeHudMessage {
        if (scene == null || scene.length() > MAX_BYTES || ticks < ANIMATION_LIFETIME || ticks > 216000) {
            throw new IllegalArgumentException("Invalid native HUD scene");
        }
    }

}
