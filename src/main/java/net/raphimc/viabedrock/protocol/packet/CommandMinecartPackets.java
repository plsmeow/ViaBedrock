/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import net.raphimc.viabedrock.api.model.CommandMinecartEdit;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.Map;

/**
 * Translates Java command block minecart edits. The native 1.26.60.5 editor sends CommandBlockUpdate with the entity
 * target when a changed minecart screen closes (0x1474dfb40 to 0x14267e000). It copies every field from the minecart's
 * command block component (0x144194d60), so fields that Java cannot edit keep their synced actor data values.
 */
public final class CommandMinecartPackets {

    static final int MAX_TICK_DELAY = 99999;

    public static void register(final BedrockProtocol protocol) {
        protocol.registerServerbound(ServerboundPackets26_3.SET_COMMAND_MINECART, ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE, wrapper -> {
            final int javaId = wrapper.read(Types.VAR_INT); // entity id
            final String command = wrapper.read(Types.STRING); // command
            final boolean trackOutput = wrapper.read(Types.BOOLEAN); // track output
            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByJid(javaId);
            if (entity == null || !entity.javaType().is(EntityTypes26_3.COMMAND_BLOCK_MINECART)) {
                wrapper.cancel();
                return;
            }
            writeUpdate(wrapper, entity.runtimeId(), command, trackOutput, tickDelay(entity.entityData()),
                    executeOnFirstTick(entity.entityData()), entity.entityData());
        });
    }

    /** Sends a client add-on's complete minecart edit, including the settings that Java's packet lacks. */
    public static void handleNativeEdit(final UserConnection user, final CommandMinecartEdit edit) {
        final Entity entity = user.get(EntityTracker.class).getEntityByJid(edit.javaEntityId());
        if (entity == null || !entity.javaType().is(EntityTypes26_3.COMMAND_BLOCK_MINECART)) {
            return;
        }
        final PacketWrapper update = PacketWrapper.create(ServerboundBedrockPackets.COMMAND_BLOCK_UPDATE, user);
        writeUpdate(update, entity.runtimeId(), edit.command(), edit.trackOutput(), edit.tickDelay(), edit.executeOnFirstTick(),
                entity.entityData());
        update.sendToServer(BedrockProtocol.class);
    }

    /**
     * Writes the protocol 2225 CommandBlockUpdatePacket entity variant after the packet id. Like the native commit
     * (0x14266c210), the tick delay is clamped to 0..99999.
     */
    static void writeUpdate(final PacketWrapper wrapper, final long runtimeId, final String command, final boolean trackOutput,
                            final int tickDelay, final boolean executeOnFirstTick, final Map<ActorDataIds, EntityData> data) {
        wrapper.write(Types.BOOLEAN, false); // block target
        wrapper.write(BedrockTypes.UNSIGNED_VAR_LONG, runtimeId); // target runtime id
        wrapper.write(BedrockTypes.STRING, command); // command
        wrapper.write(BedrockTypes.STRING, stringValue(data, ActorDataIds.LAST_COMMAND_OUTPUT)); // last output
        wrapper.write(BedrockTypes.STRING, stringValue(data, ActorDataIds.NAME)); // name
        wrapper.write(BedrockTypes.STRING, ""); // filtered name
        wrapper.write(Types.BOOLEAN, trackOutput); // track output
        wrapper.write(BedrockTypes.INT_LE, Math.clamp(tickDelay, 0, MAX_TICK_DELAY)); // tick delay
        wrapper.write(Types.BOOLEAN, executeOnFirstTick); // execute on first tick
    }

    /** Returns the minecart's synced COMMAND_BLOCK_TICK_DELAY for an editor. */
    public static int tickDelay(final Map<ActorDataIds, EntityData> data) {
        return numberValue(data, ActorDataIds.COMMAND_BLOCK_TICK_DELAY);
    }

    /** Returns the minecart's synced COMMAND_BLOCK_EXECUTE_ON_FIRST_TICK for an editor. */
    public static boolean executeOnFirstTick(final Map<ActorDataIds, EntityData> data) {
        return numberValue(data, ActorDataIds.COMMAND_BLOCK_EXECUTE_ON_FIRST_TICK) != 0;
    }

    /**
     * Returns the minecart's synced TRACK_COMMAND_OUTPUT. Java never syncs this setting, so its editor needs it from the
     * native actor data. A minecart without the value tracks output, like a new native command block.
     */
    public static boolean trackOutput(final Map<ActorDataIds, EntityData> data) {
        final EntityData value = data.get(ActorDataIds.TRACK_COMMAND_OUTPUT);
        return value == null || !(value.value() instanceof Number number) || number.intValue() != 0;
    }

    private static String stringValue(final Map<ActorDataIds, EntityData> data, final ActorDataIds id) {
        final EntityData value = data.get(id);
        return value != null && value.value() instanceof String string ? string : "";
    }

    private static int numberValue(final Map<ActorDataIds, EntityData> data, final ActorDataIds id) {
        final EntityData value = data.get(id);
        return value != null && value.value() instanceof Number number ? number.intValue() : 0;
    }

    private CommandMinecartPackets() {
    }

}
