/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.List;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.IntUnaryOperator;

/**
 * The movement sounds that the Bedrock client plays itself for every actor it ticks. The server sends no level sound
 * event for them.
 */
public final class ActorStepSounds {

    /** The value of MOVEMENT_SOUND_DISTANCE_OFFSET that Actor::_defineEntityData (REA: 0x140b91370) sets. */
    public static final float DEFAULT_DISTANCE_OFFSET = 1F;
    /**
     * Blocks whose BlockLegacy property bit 33 makes ClimbingLadderBlockSystem (REA: per actor 0x1433700f0) record them. The
     * block registration (REA: 0x14ce9ad30) sets the bit for exactly these blocks.
     */
    public static final Set<String> CLIMBABLE_BLOCKS = Set.of("minecraft:ladder", "minecraft:vine", "minecraft:weeping_vines",
            "minecraft:twisting_vines", "minecraft:cave_vines", "minecraft:cave_vines_body_with_berries", "minecraft:cave_vines_head_with_berries");
    /**
     * Blocks with the block component that PlayActorStepSoundSystem (REA: 0x14337cfe0) checks on the block above the one the
     * actor stands on. Their constructors and the registration (REA: 0x14b27af00, 0x14a23a7a0, 0x149c49910, 0x14d007303) add it.
     */
    public static final Set<String> STEP_ON_ABOVE_BLOCKS = Set.of("minecraft:snow_layer", "minecraft:powder_snow", "minecraft:glow_lichen",
            "minecraft:resin_clump", "minecraft:sculk_vein", "minecraft:leaf_litter");
    /** Blocks whose material has the liquid flag (water, lava, bubble column). PlayActorStepSoundSystem plays nothing on them. */
    public static final Set<String> LIQUID_MATERIAL_BLOCKS = Set.of("minecraft:water", "minecraft:flowing_water", "minecraft:lava",
            "minecraft:flowing_lava", "minecraft:bubble_column");
    /** Blocks with lava material (type 6), which PlayLavaStepSoundSystem and the airborne lava request check. */
    public static final Set<String> LAVA_BLOCKS = Set.of("minecraft:lava", "minecraft:flowing_lava");
    /** Sand and concrete powder blocks on which PlayCamelStepSoundSystem (REA: 0x143385610) plays step_sand. */
    public static final Set<String> CAMEL_SAND_BLOCKS = Set.of("minecraft:sand", "minecraft:red_sand", "minecraft:suspicious_sand",
            "minecraft:white_concrete_powder", "minecraft:orange_concrete_powder", "minecraft:magenta_concrete_powder",
            "minecraft:light_blue_concrete_powder", "minecraft:yellow_concrete_powder", "minecraft:lime_concrete_powder",
            "minecraft:pink_concrete_powder", "minecraft:gray_concrete_powder", "minecraft:light_gray_concrete_powder",
            "minecraft:cyan_concrete_powder", "minecraft:purple_concrete_powder", "minecraft:blue_concrete_powder",
            "minecraft:brown_concrete_powder", "minecraft:green_concrete_powder", "minecraft:red_concrete_powder",
            "minecraft:black_concrete_powder");
    private static final int HORSE_TYPE_HORSE = 0;
    private static final int HORSE_TYPE_DONKEY = 1;
    private static final int HORSE_TYPE_MULE = 2;
    private static final int HEAVY_STEP_COUNT = 4;
    private static final int GALLOP_INTERVAL = 3;
    private static final int BREATHE_CHANCE = 10;
    private static final float STANDING_QUERY_DEPTH = 0.2F;
    private static final float CLIMB_DISTANCE_SCALE = 0.3F;
    private static final float WALK_DISTANCE_SCALE = 0.6F;
    private static final float FLOAT_EPSILON = 1.1920929E-7F;
    private static final float SWIM_VOLUME_SCALE = 0.35F;
    private static final float SWIM_HORIZONTAL_WEIGHT = 0.2F;
    private static final int SWIM_VOLUME_RANGE = 0xFFFFFF;
    private static final int CHIME_INTERVAL_TICKS = 20;
    private static final double CHIME_DECAY = 0.997D;
    private static final float CHIME_STEP = 0.07F;

    private Position3f previousPosition;
    private float distance;
    private float nextStep;
    private float chimeIntensity;
    private long lastChimeTick;
    private int gallopCounter;

    /**
     * The native ShouldPlayMovementSoundSystem (REA: 0x143394af0) and the mode switch of MovementSoundRequestSystem
     * (REA: 0x14337a620). Returns the movement sound that the actor requests this tick, or {@code null}.
     *
     * @param climbing      whether the actor has ClimbingLadderBlockComponent (see {@link #climbs})
     * @param inScaffolding the IN_SCAFFOLDING actor flag
     * @param inWater       whether the actor was in water
     * @param onGround      whether the actor is on the ground
     * @param flying        whether the actor has the Flying ability (players only)
     * @param offset        MOVEMENT_SOUND_DISTANCE_OFFSET
     */
    public Movement tick(final Position3f position, final boolean climbing, final boolean inScaffolding, final boolean inWater, final boolean onGround,
                         final boolean flying, final float offset) {
        final Position3f previous = this.previousPosition;
        this.previousPosition = position;
        if (previous == null) {
            return null;
        }
        final float dx = position.x() - previous.x();
        final float dy = position.y() - previous.y();
        final float dz = position.z() - previous.z();
        final Mode mode;
        if (climbing) {
            this.distance += (float) Math.sqrt(dx * dx + dy * dy + dz * dz) * CLIMB_DISTANCE_SCALE;
            mode = Mode.LADDER;
        } else if (inScaffolding && dy != 0F) {
            this.distance += Math.abs(dy) * CLIMB_DISTANCE_SCALE;
            mode = Mode.SCAFFOLDING;
        } else {
            this.distance += (float) Math.sqrt(dx * dx + dz * dz) * WALK_DISTANCE_SCALE;
            mode = inWater ? Mode.SWIM : onGround ? Mode.STEP : Mode.FLY;
        }
        if (this.distance <= this.nextStep) {
            return null;
        }
        if (inWater && flying) {
            // An actor flying in water requests nothing and keeps its next step distance.
            return null;
        }
        this.nextStep = this.distance + offset;
        if (Math.abs(offset - 1F) <= FLOAT_EPSILON) {
            this.nextStep = (float) Math.floor(this.nextStep);
        }
        if (mode != Mode.SWIM) {
            return new Movement(mode, -1);
        }
        final float volume = Math.min(1F, (float) Math.sqrt(dx * dx * SWIM_HORIZONTAL_WEIGHT + dy * dy + dz * dz * SWIM_HORIZONTAL_WEIGHT) * SWIM_VOLUME_SCALE);
        return new Movement(mode, (int) (volume * SWIM_VOLUME_RANGE));
    }

    /**
     * ClimbingLadderBlockSystem (REA: per actor 0x1433700f0) records the block at the actor's x and z and the bottom of its
     * collision box. Only actors with CanClimbComponent run it; the client keeps that component in sync with the CAN_CLIMB
     * actor flag (REA: 0x1437d94c0). Powder snow also counts for actors that can stand on it, which is not tracked here.
     *
     * @return the climbed block's position, or {@code null}
     */
    public static BlockPosition climbs(final boolean canClimb, final Position3f position, final float feetY, final BlockLookup blocks) {
        if (!canClimb) {
            return null;
        }
        final BlockPosition block = new BlockPosition(floor(position.x()), floor(feetY), floor(position.z()));
        return CLIMBABLE_BLOCKS.contains(blocks.identifier(block)) ? block : null;
    }

    /**
     * CurrentlyStandingOnBlockSystem (REA: 0x1433760c0) asks the block source for the tallest collision shape that meets a flat
     * box at the bottom of the actor's collision box, 0.2 lower. It uses the floored minimum corner of that shape, or the
     * floored actor position when nothing meets the box. This walks the footprint in x, then z order and keeps the first
     * shape when two tops tie, which is the documented approximation for the native block-source order.
     *
     * @param position the actor position, which is above the feet for players
     * @return the block that the actor stands on
     */
    public static BlockPosition standingBlock(final Position3f position, final float minX, final float feetY, final float minZ, final float maxX,
                                              final float maxZ, final ShapeLookup shapes) {
        final float plane = feetY - STANDING_QUERY_DEPTH;
        final int y = floor(plane);
        boolean found = false;
        float bestMaxY = 0F;
        float bestMinX = 0F;
        float bestMinY = 0F;
        float bestMinZ = 0F;
        for (int x = floor(minX); x < maxX; x++) {
            for (int z = floor(minZ); z < maxZ; z++) {
                final float[] boxes = shapes.boxesAt(x, y, z);
                if (boxes == null) {
                    continue;
                }
                for (int i = 0; i < boxes.length; i += 6) {
                    final float boxMinX = boxes[i] + x;
                    final float boxMinY = boxes[i + 1] + y;
                    final float boxMinZ = boxes[i + 2] + z;
                    final float boxMaxX = boxes[i + 3] + x;
                    final float boxMaxY = boxes[i + 4] + y;
                    final float boxMaxZ = boxes[i + 5] + z;
                    if (boxMinX < maxX && boxMaxX > minX && boxMinY < plane && boxMaxY > plane
                            && boxMinZ < maxZ && boxMaxZ > minZ && (!found || boxMaxY > bestMaxY)) {
                        found = true;
                        bestMaxY = boxMaxY;
                        bestMinX = boxMinX;
                        bestMinY = boxMinY;
                        bestMinZ = boxMinZ;
                    }
                }
            }
        }
        return found ? new BlockPosition(floor(bestMinX), floor(bestMinY), floor(bestMinZ))
                : new BlockPosition(floor(position.x()), floor(position.y()), floor(position.z()));
    }

    private static int floor(final float value) {
        return (int) Math.floor(value);
    }

    /**
     * The amethyst chime of PlayActorStepSoundSystem (REA: 0x14337d170). A step on an amethyst block chimes at most every
     * 20 ticks. The intensity decays by 0.997 per tick since the last chime and then rises by 0.07, up to 1. A silent
     * actor restarts the interval without a chime.
     *
     * @return the chime volume and pitch, or {@code null}
     */
    public Chime chime(final long tick, final boolean silent, final DoubleSupplier random) {
        if (tick < this.lastChimeTick + CHIME_INTERVAL_TICKS) {
            return null;
        }
        final float intensity = Math.min(1F, (float) (this.chimeIntensity * Math.pow(CHIME_DECAY, tick - this.lastChimeTick)) + CHIME_STEP);
        this.chimeIntensity = intensity;
        this.lastChimeTick = tick;
        if (silent) {
            return null;
        }
        return new Chime(0.1F + intensity * 1.2F, 0.5F + intensity * (float) random.getAsDouble() * 1.2F);
    }

    /**
     * The ridden branch of PlayGallopSoundSystem (REA: per actor 0x143389530). A ridden horse that is neither a donkey nor a
     * mule counts its steps from zero: the first five play heavy.step, then every third step plays gallop. A horse also
     * breathes with a one in ten chance on each gallop. The counter starts with the horse and never resets.
     *
     * @param horseType the native horse type: 0 horse, 1 donkey, 2 mule, 3 skeleton horse, 4 zombie horse
     * @return the level sound events to play in order
     */
    public List<String> gallop(final boolean ridden, final int horseType, final IntUnaryOperator nextInt) {
        if (!ridden || horseType == HORSE_TYPE_DONKEY || horseType == HORSE_TYPE_MULE) {
            return List.of("step");
        }
        final int count = this.gallopCounter++;
        if (count <= HEAVY_STEP_COUNT) {
            return List.of("heavy.step");
        }
        if (count % GALLOP_INTERVAL != 0) {
            return List.of();
        }
        return horseType == HORSE_TYPE_HORSE && nextInt.applyAsInt(BREATHE_CHANCE) == 0 ? List.of("gallop", "breathe") : List.of("gallop");
    }

    public enum Mode {
        /** step (2) with the climbed block while the actor has ClimbingLadderBlockComponent. */
        LADDER,
        /** block.scaffolding.climb (244) while the actor moves vertically in scaffolding. */
        SCAFFOLDING,
        /** swim (29), with the volume as a 24-bit fraction in the data. */
        SWIM,
        /** A step request for the block that the actor stands on. */
        STEP,
        /** fly (3) while the actor is in the air. */
        FLY
    }

    public record Movement(Mode mode, int data) {
    }

    public record Chime(float volume, float pitch) {
    }

    @FunctionalInterface
    public interface BlockLookup {
        String identifier(BlockPosition position);
    }

    @FunctionalInterface
    public interface ShapeLookup {
        /** Block-local collision boxes as 6 floats per box, or null when the block has none. */
        float[] boxesAt(int x, int y, int z);
    }

}
