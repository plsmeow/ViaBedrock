/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

/** Native 1.26.51 camera identifier/control-scheme interaction policy. */
public final class CameraAimAssistControls {

    private CameraAimAssistControls() { }

    public static boolean allowsInteraction(final String cameraIdentifier, final int controlScheme) {
        if (controlScheme < 0 || controlScheme > 4 || cameraIdentifier == null) {
            return false;
        }
        return switch (cameraIdentifier) {
            case "minecraft:free", "minecraft:fixed_boom" -> true;
            case "minecraft:follow_orbit" -> controlScheme == 1 || controlScheme == 3;
            default -> false;
        };
    }

}
