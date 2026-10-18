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
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PistonBlockEntityRewriterTest {

    private static final BlockState RETRACTED = BlockState.fromString("minecraft:sticky_piston[extended=false,facing=west]");

    @Test
    void usesNativePistonArmStatesWithoutChangingDirectionOrStickyType() {
        final CompoundTag tag = new CompoundTag();
        tag.putByte("State", (byte) 2);
        assertEquals(RETRACTED.withProperty("extended", "true"), PistonBlockEntityRewriter.javaBlockState(RETRACTED, tag));

        tag.putByte("State", (byte) 1);
        assertEquals(RETRACTED.withProperty("extended", "true"), PistonBlockEntityRewriter.javaBlockState(RETRACTED, tag));

        tag.putByte("State", (byte) 3);
        assertEquals(RETRACTED, PistonBlockEntityRewriter.javaBlockState(RETRACTED, tag));

        tag.putByte("State", (byte) 0);
        assertEquals(RETRACTED, PistonBlockEntityRewriter.javaBlockState(RETRACTED, tag));
    }

    @Test
    void animatesTheHeadOnExtensionAndTheBaseOnRetraction() {
        final BlockPosition position = new BlockPosition(16, 64, 0);
        final CompoundTag tag = new CompoundTag();
        tag.putByte("State", (byte) 1);
        tag.putFloat("Progress", 0.5f);
        final var extension = PistonBlockEntityRewriter.animation(position, RETRACTED, tag);
        assertEquals(new BlockPosition(15, 64, 0), extension.position());
        assertEquals((byte) 1, extension.data().getByte("source"));
        assertEquals((byte) 1, extension.data().getByte("extending"));
        assertEquals(0.5f, extension.data().getFloat("progress"));

        tag.putByte("State", (byte) 3);
        tag.putFloat("Progress", 1f);
        final var retraction = PistonBlockEntityRewriter.animation(position, RETRACTED, tag);
        assertEquals(position, retraction.position());
        assertEquals((byte) 0, retraction.data().getByte("extending"));
        assertEquals(0f, retraction.data().getFloat("progress"));

        tag.putByte("State", (byte) 0);
        assertNull(PistonBlockEntityRewriter.animation(position, RETRACTED, tag));
        tag.putByte("State", (byte) 2);
        assertNull(PistonBlockEntityRewriter.animation(position, RETRACTED, tag));
    }

}
