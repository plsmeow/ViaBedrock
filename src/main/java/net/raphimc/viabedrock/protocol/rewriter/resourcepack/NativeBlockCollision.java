/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Physical collision components admitted by the protocol-2225 base block factory. */
public final class NativeBlockCollision {

    // These exact, case-sensitive names select other native factories in Windows 1.26.60.5.
    private static final Set<String> ARCHETYPES = Set.of("double_sapling_block", "shelf_block", "bush_block", "wall_foliage_block",
            "hanging_sign_block", "farm_block", "slab_block", "leaves_block", "door_block", "log_block", "button_block",
            "carpet_block", "stripped_log_block", "mushroom_block", "crop_block", "dirt_block", "path_block", "fence_block",
            "fence_gate_block", "flower_bed_block", "planks_block", "pressure_plate_block", "pumpkin_block", "sapling_block",
            "sign_block", "stair_block", "trapdoor_block", "wall_sign_block");

    private NativeBlockCollision() {
    }

    public static boolean usesBaseFactory(final CompoundTag properties) {
        if (properties.get("vanilla_block_data") instanceof CompoundTag vanilla
                && vanilla.get("block_archetype") instanceof CompoundTag archetype
                && archetype.get("type") instanceof StringTag type) {
            return !ARCHETYPES.contains(type.getValue());
        }
        return true;
    }

    public static List<CustomBlockVisual.Box> decode(final CompoundTag components) {
        return decode(component(components, "minecraft:collision_box"),
                new NativeBlockTransform(component(components, "minecraft:transformation")));
    }

    static List<CustomBlockVisual.Box> decode(final CompoundTag component, final NativeBlockTransform transform) {
        if (component == null) {
            return List.of(new CustomBlockVisual.Box(0, 0, 0, 1, 1, 1));
        }
        if (!(component.get("enabled") instanceof ByteTag enabled) || enabled.asByte() == 0) {
            return List.of();
        }
        final List<double[]> bounds = new ArrayList<>();
        if (component.get("boxes") instanceof ListTag<?> supplied) {
            for (final Tag tag : supplied) {
                if (tag instanceof CompoundTag box) {
                    bounds.add(new double[]{coordinate(box, "minX", 16F), coordinate(box, "minY", 24F), coordinate(box, "minZ", 16F),
                            coordinate(box, "maxX", 16F), coordinate(box, "maxY", 24F), coordinate(box, "maxZ", 16F)});
                }
            }
        }
        if (bounds.isEmpty()) {
            bounds.add(new double[]{0, 0, 0, 16, 16, 16});
        }
        final List<CustomBlockVisual.Box> result = new ArrayList<>();
        for (final double[] box : bounds) {
            result.add(transform.box(box));
        }
        return List.copyOf(result);
    }

    private static CompoundTag component(final CompoundTag components, final String key) {
        return components.get(key) instanceof CompoundTag tag ? tag : null;
    }

    private static float coordinate(final CompoundTag box, final String key, final float maximum) {
        final float value = box.get(key) instanceof FloatTag number ? number.asFloat() : 0F;
        return value > maximum ? maximum : value > 0F ? value : 0F;
    }

}
