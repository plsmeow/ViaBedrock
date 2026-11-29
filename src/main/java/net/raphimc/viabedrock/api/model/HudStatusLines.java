/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.packet.WorldPackets;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.Optional;
import java.util.OptionalLong;

/**
 * The coordinates and days-played labels that the native HUD shows in its chat stack
 * (hud_screen.json player_position and number_of_days_played).
 */
public final class HudStatusLines {

    public static final int TICKS_PER_DAY = 24000;

    private HudStatusLines() {
    }

    /** The current labels, or empty values when the server's game rules hide them. */
    public static Lines current(final UserConnection user, final double x, final double feetY, final double z) {
        final GameRulesStorage rules = user.get(GameRulesStorage.class);
        final ResourcePackStorage packs = user.get(ResourcePackStorage.class);
        if (rules == null || packs == null) {
            return Lines.NONE;
        }
        final TextDefinitions texts = packs.getTexts();
        final Optional<String> position = Boolean.TRUE.equals(rules.getGameRule("showCoordinates"))
                ? Optional.of(position(texts, x, feetY, z)) : Optional.empty();
        final OptionalLong time = Boolean.TRUE.equals(rules.getGameRule("showDaysPlayed"))
                ? WorldPackets.overworldTime(user) : OptionalLong.empty();
        final Optional<String> days = time.isPresent() ? Optional.of(daysPlayed(texts, time.getAsLong())) : Optional.empty();
        return new Lines(position, days);
    }

    /** Native map.position with each component floored to a block coordinate. */
    public static String position(final TextDefinitions texts, final double x, final double feetY, final double z) {
        return texts.translate("map.position", (int) Math.floor(x), (int) Math.floor(feetY), (int) Math.floor(z));
    }

    /**
     * Native hudScreen.daysPlayed with the 32-bit level time divided by a day length. A negative quotient means the
     * time overflowed, and the native HUD prints hudScreen.daysPlayed.overflow in place of the number.
     */
    public static String daysPlayed(final TextDefinitions texts, final long time) {
        final int days = (int) time / TICKS_PER_DAY;
        final String count = days < 0 ? texts.translate("hudScreen.daysPlayed.overflow") : Integer.toString(days);
        return texts.translate("hudScreen.daysPlayed", count);
    }

    public record Lines(Optional<String> position, Optional<String> daysPlayed) {
        public static final Lines NONE = new Lines(Optional.empty(), Optional.empty());
    }

}
