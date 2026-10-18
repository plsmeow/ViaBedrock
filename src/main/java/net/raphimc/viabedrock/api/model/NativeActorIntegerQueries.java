/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;

/**
 * Target-verified Molang reads from the actor's typed integer metadata, without Java entity substitutions. Native
 * 1.26.60.5 answers 0 when the slot is absent or not an INT, and the typed queries answer 0 for other actor types.
 */
public final class NativeActorIntegerQueries {

    private static final Map<String, ToFloatBiFunction> FIELDS = Map.of(
            "skin_id", raw(ActorDataIds.SKIN_ID), "trade_tier", raw(ActorDataIds.TRADE_TIER),
            "max_trade_tier", raw(ActorDataIds.MAX_TRADE_TIER),
            "structural_integrity", raw(ActorDataIds.STRUCTURAL_INTEGRITY),
            // query.fuse_time (0x142cb52d0) returns the fuse ticks.
            "fuse_time", raw(ActorDataIds.FUSE_TIME),
            // query.life_span (0x142cb9b00) clamps negative lifetime ticks to 0.
            "life_span", (identifier, metadata) -> Math.max(0, metadata.getOrDefault(ActorDataIds.DATA_LIFETIME_TICKS, 0)),
            // query.heartbeat_interval (0x142cbb1d0) divides the ticks by 20.0 (0x14efd2348), giving seconds.
            "heartbeat_interval", (identifier, metadata) -> metadata.getOrDefault(ActorDataIds.HEARTBEAT_INTERVAL_TICKS, 0) / 20F,
            // query.invulnerable_ticks (0x142cb7960) reads INV only for the wither.
            "invulnerable_ticks", (identifier, metadata) -> "minecraft:wither".equals(identifier)
                    ? metadata.getOrDefault(ActorDataIds.INV, 0) : 0F,
            // query.texture_frame_index (0x142cbf2a0) picks an experience orb frame from its value.
            "texture_frame_index", (identifier, metadata) -> "minecraft:xp_orb".equals(identifier)
                    ? experienceFrame(metadata.getOrDefault(ActorDataIds.VALUE, 0)) : 0F);

    /** The lowest experience value of frames 1 to 10. */
    private static final int[] EXPERIENCE_FRAMES = {3, 7, 17, 37, 73, 149, 307, 617, 1237, 2477};

    private NativeActorIntegerQueries() {
    }

    public static Set<String> names() {
        return FIELDS.keySet();
    }

    /** A null view is unavailable in older channel revisions; an empty view has native zero defaults. */
    public static Map<String, Float> values(final String identifier, final Map<ActorDataIds, Integer> metadata) {
        if (metadata == null) {
            return Map.of();
        }
        final Map<String, Float> values = new HashMap<>();
        FIELDS.forEach((name, query) -> values.put(name, query.apply(identifier, metadata)));
        return Map.copyOf(values);
    }

    static float experienceFrame(final int value) {
        int frame = 0;
        while (frame < EXPERIENCE_FRAMES.length && value >= EXPERIENCE_FRAMES[frame]) {
            frame++;
        }
        return frame;
    }

    private static ToFloatBiFunction raw(final ActorDataIds id) {
        return (identifier, metadata) -> metadata.getOrDefault(id, 0).floatValue();
    }

    @FunctionalInterface
    private interface ToFloatBiFunction {
        float apply(String identifier, Map<ActorDataIds, Integer> metadata);
    }

}
