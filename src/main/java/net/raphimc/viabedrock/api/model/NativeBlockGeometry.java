/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Native physical bounds and offsets, independent of a Java block carrier or resource pack. */
public record NativeBlockGeometry(List<CustomBlockVisual.Box> collisionBoxes, CustomBlockOffset randomOffset) {

    public static final int MAX_BOXES = 512;
    public static final NativeBlockGeometry EMPTY = new NativeBlockGeometry(List.of(), CustomBlockOffset.NONE);
    private static final CustomBlockVisual.Box ZERO = new CustomBlockVisual.Box(0, 0, 0, 0, 0, 0);

    public NativeBlockGeometry {
        Objects.requireNonNull(randomOffset, "randomOffset");
        if (collisionBoxes == null || collisionBoxes.size() > MAX_BOXES) {
            throw new IllegalArgumentException("Too many native block boxes");
        }
        final List<CustomBlockVisual.Box> normalized = new ArrayList<>(collisionBoxes.size());
        for (final CustomBlockVisual.Box box : collisionBoxes) {
            if (box == null || !Float.isFinite((float) box.minX()) || !Float.isFinite((float) box.minY())
                    || !Float.isFinite((float) box.minZ()) || !Float.isFinite((float) box.maxX())
                    || !Float.isFinite((float) box.maxY()) || !Float.isFinite((float) box.maxZ())
                    || box.minX() > box.maxX() || box.minY() > box.maxY() || box.minZ() > box.maxZ()) {
                throw new IllegalArgumentException("Invalid native block box");
            }
            normalized.add(new CustomBlockVisual.Box((float) box.minX(), (float) box.minY(), (float) box.minZ(),
                    (float) box.maxX(), (float) box.maxY(), (float) box.maxZ()));
        }
        collisionBoxes = List.copyOf(normalized);
    }

    /** Native primary bounds retain collapsed planes; disabled collision returns the untranslated zero box. */
    public CustomBlockVisual.Box primaryBoundsAt(final int x, final int y, final int z) {
        return primaryBoundsAt(this.collisionBoxes, this.randomOffset, x, y, z);
    }

    public List<CustomBlockVisual.Box> cameraBoxesAt(final int x, final int y, final int z) {
        return cameraBoxesAt(this.collisionBoxes, this.randomOffset, x, y, z);
    }

    public static List<CustomBlockVisual.Box> cameraBoxesAt(final List<CustomBlockVisual.Box> boxes, final CustomBlockOffset randomOffset,
                                                           final int x, final int y, final int z) {
        final CustomBlockVisual.Box box = primaryBoundsAt(boxes, randomOffset, x, y, z);
        return box.minX() < box.maxX() && box.minY() < box.maxY() && box.minZ() < box.maxZ() ? List.of(box) : List.of();
    }

    private static CustomBlockVisual.Box primaryBoundsAt(final List<CustomBlockVisual.Box> boxes, final CustomBlockOffset randomOffset,
                                                         final int x, final int y, final int z) {
        if (boxes.isEmpty()) {
            return ZERO;
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (final CustomBlockVisual.Box box : boxes) {
            minX = Math.min(minX, (float) box.minX());
            minY = Math.min(minY, (float) box.minY());
            minZ = Math.min(minZ, (float) box.minZ());
            maxX = Math.max(maxX, (float) box.maxX());
            maxY = Math.max(maxY, (float) box.maxY());
            maxZ = Math.max(maxZ, (float) box.maxZ());
        }
        final CustomBlockOffset.Offset offset = randomOffset.at(x, y, z);
        final float dx = x + offset.x();
        final float dy = y + offset.y();
        final float dz = z + offset.z();
        return new CustomBlockVisual.Box(minX + dx, minY + dy, minZ + dz, maxX + dx, maxY + dy, maxZ + dz);
    }

}
