/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.chunk.blockstate;

import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.protocol.model.BlockProperties;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class VanillaBlockStates {

    private VanillaBlockStates() { }

    /** Data-driven vanilla blocks exist only when StartGame registers their definitions. */
    public static List<BedrockBlockState> forServer(final Collection<BedrockBlockState> canonical, final BlockProperties[] definitions,
                                                    final Set<String> serverDefined) {
        final Set<String> registered = new HashSet<>();
        for (final BlockProperties definition : definitions) {
            if (definition.legacyId() != null) {
                registered.add(definition.name().toLowerCase(Locale.ROOT));
            }
        }
        final List<BedrockBlockState> states = new ArrayList<>(canonical.size());
        for (final BedrockBlockState state : canonical) {
            if (!serverDefined.contains(state.namespacedIdentifier()) || registered.contains(state.namespacedIdentifier())) {
                states.add(state);
            }
        }
        return states;
    }

}
