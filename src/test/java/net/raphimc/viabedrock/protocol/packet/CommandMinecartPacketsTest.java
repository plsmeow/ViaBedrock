/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.CommandMinecartEdit;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandMinecartPacketsTest {

    @Test
    void writesTheEntityTargetWithTheMinecartSettingsJavaCannotEdit() throws Exception {
        final Map<ActorDataIds, EntityData> data = new EnumMap<>(ActorDataIds.class);
        data.put(ActorDataIds.NAME, new EntityData(ActorDataIds.NAME.getValue(), EntityDataTypesBedrock.STRING, "Cart"));
        data.put(ActorDataIds.LAST_COMMAND_OUTPUT, new EntityData(ActorDataIds.LAST_COMMAND_OUTPUT.getValue(), EntityDataTypesBedrock.STRING, "commands.say.success"));
        data.put(ActorDataIds.COMMAND_BLOCK_TICK_DELAY, new EntityData(ActorDataIds.COMMAND_BLOCK_TICK_DELAY.getValue(), EntityDataTypesBedrock.INT, 12));
        data.put(ActorDataIds.COMMAND_BLOCK_EXECUTE_ON_FIRST_TICK, new EntityData(ActorDataIds.COMMAND_BLOCK_EXECUTE_ON_FIRST_TICK.getValue(), EntityDataTypesBedrock.BYTE, (byte) 1));
        final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE, null, null);
        CommandMinecartPackets.writeUpdate(wrapper, 300L, "say hi", false, CommandMinecartPackets.tickDelay(data),
                CommandMinecartPackets.executeOnFirstTick(data), data);

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE.getId(), Types.VAR_INT.read(buffer));
            assertFalse(Types.BOOLEAN.read(buffer)); // entity target
            assertEquals(300L, BedrockTypes.UNSIGNED_VAR_LONG.read(buffer));
            assertEquals("say hi", BedrockTypes.STRING.read(buffer));
            assertEquals("commands.say.success", BedrockTypes.STRING.read(buffer));
            assertEquals("Cart", BedrockTypes.STRING.read(buffer));
            assertEquals("", BedrockTypes.STRING.read(buffer));
            assertFalse(Types.BOOLEAN.read(buffer)); // track output
            assertEquals(12, BedrockTypes.INT_LE.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer)); // execute on first tick
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void readsTheSyncedTrackOutputSettingForTheJavaEditor() {
        final Map<ActorDataIds, EntityData> data = new EnumMap<>(ActorDataIds.class);
        assertTrue(CommandMinecartPackets.trackOutput(data));
        data.put(ActorDataIds.TRACK_COMMAND_OUTPUT, new EntityData(ActorDataIds.TRACK_COMMAND_OUTPUT.getValue(), EntityDataTypesBedrock.BYTE, (byte) 0));
        assertFalse(CommandMinecartPackets.trackOutput(data));
    }

    @Test
    void sendsAnEditedTickDelayClampedLikeTheNativeCommit() throws Exception {
        final CommandMinecartEdit edit = new CommandMinecartEdit(7, "say hi", true, 250000, true);
        final ByteBuf message = Unpooled.buffer();
        try {
            CommandMinecartEdit.TYPE.write(message, edit);
            assertEquals(edit, CommandMinecartEdit.TYPE.read(message));
            message.clear();
            CommandMinecartEdit.TYPE.write(message, edit);
            message.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> CommandMinecartEdit.TYPE.read(message));
        } finally {
            message.release();
        }

        final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE, null, null);
        CommandMinecartPackets.writeUpdate(wrapper, 300L, edit.command(), edit.trackOutput(), edit.tickDelay(),
                edit.executeOnFirstTick(), new EnumMap<>(ActorDataIds.class));
        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            Types.VAR_INT.read(buffer); // packet id
            Types.BOOLEAN.read(buffer); // entity target
            BedrockTypes.UNSIGNED_VAR_LONG.read(buffer);
            assertEquals("say hi", BedrockTypes.STRING.read(buffer));
            BedrockTypes.STRING.read(buffer); // last output
            BedrockTypes.STRING.read(buffer); // name
            BedrockTypes.STRING.read(buffer); // filtered name
            assertTrue(Types.BOOLEAN.read(buffer)); // track output
            assertEquals(99999, BedrockTypes.INT_LE.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer)); // execute on first tick
        } finally {
            buffer.release();
        }
    }

}
