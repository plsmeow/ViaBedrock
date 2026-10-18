/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.libs.gson.JsonObject;

/** Material lighting retained on each authored face, independently of texture and culling identity. */
public record CustomBlockLighting(float ambientOcclusion, boolean faceDimming) {

    public static final String KEY = "viabedrock_lighting";

    public CustomBlockLighting {
        if (!Float.isFinite(ambientOcclusion) || ambientOcclusion < 0F || ambientOcclusion > 10F) {
            throw new IllegalArgumentException("Invalid material ambient occlusion exponent");
        }
    }

    public JsonObject json() {
        final JsonObject json = new JsonObject();
        json.addProperty("ambient_occlusion", this.ambientOcclusion);
        json.addProperty("face_dimming", this.faceDimming);
        return json;
    }

    public static CustomBlockLighting fromJson(final JsonObject json) {
        if (!json.has("ambient_occlusion") || !json.has("face_dimming")
                || !json.get("ambient_occlusion").isJsonPrimitive() || !json.getAsJsonPrimitive("ambient_occlusion").isNumber()
                || !json.get("face_dimming").isJsonPrimitive() || !json.getAsJsonPrimitive("face_dimming").isBoolean()) {
            throw new IllegalArgumentException("Invalid material lighting fields");
        }
        return new CustomBlockLighting(json.get("ambient_occlusion").getAsFloat(), json.get("face_dimming").getAsBoolean());
    }

    /** Combine native corner samples in Java's packed smooth-light representation without averaging or zero replacement. */
    public static int maximumLight(final int first, final int second, final int third, final int fourth) {
        final int block = Math.max(Math.max(first & 0xFF, second & 0xFF), Math.max(third & 0xFF, fourth & 0xFF));
        final int sky = Math.max(Math.max((first >>> 16) & 0xFF, (second >>> 16) & 0xFF), Math.max((third >>> 16) & 0xFF, (fourth >>> 16) & 0xFF));
        return block | (sky << 16);
    }

    /**
     * Native emitter 0x1468c33f3 multiplies the dimming factor by powf(AO, exponent) and clamps the product.
     * Dimming stays outside the exponent; a disabled material uses factor 1.
     */
    public float shade(final float ambient, final float directional) {
        final float factor = (this.faceDimming ? directional : 1F) * (float) Math.pow(ambient, this.ambientOcclusion);
        return Math.clamp(factor, 0F, 1F);
    }

    /**
     * Native dimming stage weights each normal component by the coefficient for its sign and returns the
     * length of the weighted vector. Axis-aligned normals give the cardinal coefficient unchanged.
     */
    public static float directional(final float nx, final float ny, final float nz, final float west, final float east,
                                    final float down, final float up, final float north, final float south) {
        final float x = nx * (nx < 0F ? west : east);
        final float y = ny * (ny < 0F ? down : up);
        final float z = nz * (nz < 0F ? north : south);
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

}
