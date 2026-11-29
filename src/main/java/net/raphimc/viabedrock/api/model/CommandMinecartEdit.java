/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

/**
 * One complete command block minecart edit. Java's minecart packet carries only the command and track output; the native
 * editor also edits the tick delay and execute on first tick.
 *
 * @param javaEntityId the Java id of the minecart
 */
public record CommandMinecartEdit(int javaEntityId, String command, boolean trackOutput, int tickDelay,
                                  boolean executeOnFirstTick) {

    public static final String CHANNEL = "viabedrock:command_minecart_edit_v1";
    public static final Type<CommandMinecartEdit> TYPE = new Type<>(CommandMinecartEdit.class) {
        @Override
        public CommandMinecartEdit read(final ByteBuf buffer) {
            if (Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported native command minecart edit");
            }
            final var edit = new CommandMinecartEdit(Types.VAR_INT.readPrimitive(buffer), Types.STRING.read(buffer),
                    buffer.readBoolean(), Types.VAR_INT.readPrimitive(buffer), buffer.readBoolean());
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Unexpected command minecart edit fields");
            }
            return edit;
        }

        @Override
        public void write(final ByteBuf buffer, final CommandMinecartEdit edit) {
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_INT.writePrimitive(buffer, edit.javaEntityId);
            Types.STRING.write(buffer, edit.command);
            buffer.writeBoolean(edit.trackOutput);
            Types.VAR_INT.writePrimitive(buffer, edit.tickDelay);
            buffer.writeBoolean(edit.executeOnFirstTick);
        }
    };

    public CommandMinecartEdit {
        if (command == null || command.length() > CommandBlockEdit.MAX_COMMAND_LENGTH || tickDelay < 0) {
            throw new IllegalArgumentException("Invalid native command minecart edit");
        }
    }

}
