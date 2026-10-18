/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.api.model.BlockState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MovingBlockBlockEntityRewriterTest {

    @Test
    void retainsNativePistonDirectionAndProgress() {
        final CompoundTag moving = new CompoundTag();
        moving.putByte("expanding", (byte) 1);
        final CompoundTag piston = new CompoundTag();
        piston.putByte("State", (byte) 1);
        piston.putFloat("Progress", 0.5f);
        final BlockState base = BlockState.fromString("minecraft:sticky_piston[extended=false,facing=east]");
        final BlockState carried = BlockState.fromString("minecraft:oak_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]");

        final CompoundTag javaData = MovingBlockBlockEntityRewriter.javaData(moving, carried, base, piston);
        assertEquals(5, javaData.getInt("facing"));
        assertEquals(0.5f, javaData.getFloat("progress"));
        assertEquals((byte) 1, javaData.getByte("extending"));
        assertEquals("sticky", MovingBlockBlockEntityRewriter.movingPistonState(base).properties().get("type"));
        assertEquals("east", MovingBlockBlockEntityRewriter.movingPistonState(base).properties().get("facing"));
    }

    @Test
    void reversesNativeProgressWhenStickyPistonRetracts() {
        final CompoundTag moving = new CompoundTag();
        moving.putByte("expanding", (byte) 0);
        final CompoundTag piston = new CompoundTag();
        final BlockState base = BlockState.fromString("minecraft:sticky_piston[extended=false,facing=east]");

        piston.putByte("State", (byte) 3);
        piston.putFloat("Progress", 1f);
        assertEquals(0f, MovingBlockBlockEntityRewriter.javaData(moving, BlockState.fromString("minecraft:stone"), base, piston).getFloat("progress"));

        piston.putFloat("Progress", 0f);
        assertEquals(1f, MovingBlockBlockEntityRewriter.javaData(moving, BlockState.fromString("minecraft:stone"), base, piston).getFloat("progress"));
    }

    @Test
    void startsAtZeroWhenTheMovingBlockPrecedesTheNewArmTag() {
        final CompoundTag piston = new CompoundTag();
        piston.putByte("State", (byte) 0);
        piston.putFloat("Progress", 0f);
        assertEquals(0f, MovingBlockBlockEntityRewriter.javaProgress(true, piston));
        piston.putByte("State", (byte) 2);
        piston.putFloat("Progress", 1f);
        assertEquals(0f, MovingBlockBlockEntityRewriter.javaProgress(false, piston));
        piston.putByte("State", (byte) 1);
        piston.putFloat("Progress", Float.NaN);
        assertEquals(0f, MovingBlockBlockEntityRewriter.javaProgress(true, piston));
    }

}
