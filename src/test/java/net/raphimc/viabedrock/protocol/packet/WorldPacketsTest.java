/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.CommandBlockMode;
import net.raphimc.viabedrock.protocol.storage.WorldClockTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldPacketsTest {

    @Test
    void treatsNativeSubChunkLimitsAsCountsAndPreservesUnlimitedDimensions() {
        // Target 1.26.51.1 columns at four heights advertise these counts and
        // the native client requests exactly this many sections, not count + 1.
        for (final int limit : new int[]{1, 2, 5, 9}) {
            assertEquals(limit, WorldPackets.requestSectionCount(limit, 24));
        }
        assertEquals(0, WorldPackets.requestSectionCount(0, 24));
        assertEquals(24, WorldPackets.requestSectionCount(-1, 24));
        assertEquals(24, WorldPackets.requestSectionCount(64, 24));
        assertEquals(16, WorldPackets.requestSectionCount(-1, 16));
    }

    @Test
    void writesCommandBlockModeAndPreservesBedrockOnlySettings() throws Exception {
        final CompoundTag tag = new CompoundTag();
        tag.putString("CustomName", "Runner");
        tag.putString("LastOutput", "done");
        tag.putInt("TickDelay", 8);
        tag.putByte("ExecuteOnFirstTick", (byte) 1);
        final BlockPosition position = new BlockPosition(4, 70, -6);
        final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE, null, null);
        WorldPackets.writeCommandBlockUpdate(wrapper, position, "say test", WorldPackets.commandBlockMode(0),
                true, true, false, tag);

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE.getId(), Types.VAR_INT.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer));
            assertEquals(position, BedrockTypes.BLOCK_POSITION.read(buffer));
            assertEquals(CommandBlockMode.Chain.getValue(), BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer));
            assertEquals("say test", BedrockTypes.STRING.read(buffer));
            assertEquals("done", BedrockTypes.STRING.read(buffer));
            assertEquals("Runner", BedrockTypes.STRING.read(buffer));
            assertEquals("", BedrockTypes.STRING.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer));
            assertEquals(8, BedrockTypes.INT_LE.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void mapsJavaCommandBlockModeOrderToBedrock() {
        assertEquals(CommandBlockMode.Chain, WorldPackets.commandBlockMode(0));
        assertEquals(CommandBlockMode.Repeating, WorldPackets.commandBlockMode(1));
        assertEquals(CommandBlockMode.Normal, WorldPackets.commandBlockMode(2));
    }

    @Test
    void writesCompleteLegacyTimeWithTheDaylightRuleRate() throws Exception {
        final WorldClockTracker tracker = new WorldClockTracker();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> {
                    if (method.getName().equals("get") && args[0] == WorldClockTracker.class) {
                        return tracker;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final PacketWrapper wrapper = new PacketWrapperImpl(ClientboundPackets26_3.SET_TIME, null, user);
        WorldPackets.writeLegacyTime(wrapper, WorldPackets.javaGameTime(100L, 20), 48_001L, true);

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ClientboundPackets26_3.SET_TIME.getId(), Types.VAR_INT.read(buffer));
            assertEquals(120L, Types.LONG.read(buffer));
            assertEquals(1, Types.VAR_INT.read(buffer));
            assertEquals(0, Types.VAR_INT.read(buffer));
            assertEquals(48_001L, Types.VAR_LONG.read(buffer));
            assertEquals(0F, Types.FLOAT.read(buffer));
            assertEquals(1F, Types.FLOAT.read(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void writesMultipleClockUpdatesWithTheirOwnRates() throws Exception {
        final PacketWrapper wrapper = new PacketWrapperImpl(ClientboundPackets26_3.SET_TIME, null, null);
        WorldPackets.writeJavaTime(wrapper, 120L, List.of(
                new WorldPackets.JavaClockUpdate(0, 18_000L, false),
                new WorldPackets.JavaClockUpdate(1, 6_000L, true)));

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ClientboundPackets26_3.SET_TIME.getId(), Types.VAR_INT.read(buffer));
            assertEquals(120L, Types.LONG.read(buffer));
            assertEquals(2, Types.VAR_INT.read(buffer));
            assertEquals(0, Types.VAR_INT.read(buffer));
            assertEquals(18_000L, Types.VAR_LONG.read(buffer));
            assertEquals(0F, Types.FLOAT.read(buffer));
            assertEquals(0F, Types.FLOAT.read(buffer));
            assertEquals(1, Types.VAR_INT.read(buffer));
            assertEquals(6_000L, Types.VAR_LONG.read(buffer));
            assertEquals(0F, Types.FLOAT.read(buffer));
            assertEquals(1F, Types.FLOAT.read(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void resolvesWorldClockIdsFromTheSentRegistryOrder() {
        final CompoundTag registry = new CompoundTag();
        registry.put("minecraft:overworld", new CompoundTag());
        registry.put("minecraft:the_end", new CompoundTag());

        assertEquals(0, WorldPackets.javaWorldClockId(registry, "overworld"));
        assertEquals(1, WorldPackets.javaWorldClockId(registry, "minecraft:the_end"));
        assertEquals(-1, WorldPackets.javaWorldClockId(registry, "custom:clock"));
    }

    @Test
    void usesLevelTimeWhenDayCycleIsRunningAtJoin() {
        assertEquals(37_250L, JoinPackets.initialDayTime(-1, 37_250L));
        assertEquals(6_000L, JoinPackets.initialDayTime(6_000, 37_250L));
    }

}
