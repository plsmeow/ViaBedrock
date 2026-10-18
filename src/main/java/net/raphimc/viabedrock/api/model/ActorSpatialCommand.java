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
import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.Objects;
import java.util.UUID;

/** Admitted native movement, independent of both the receive cache and Java interpolation. */
public record ActorSpatialCommand(Action action, int entityId, UUID uuid, UUID lifetime, boolean localPlayer, long revision,
                                  Position3f position, short flags, long duration, boolean predictionComponent,
                                  boolean headRotation, boolean clientPredicted, float originOffset) {

    public static final String CHANNEL = "viabedrock:actor_spatial";
    public static final int MAX_PAYLOAD_BYTES = 128;
    public static final Type<ActorSpatialCommand> TYPE = new Type<>(ActorSpatialCommand.class) {
        @Override
        public ActorSpatialCommand read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_PAYLOAD_BYTES || Types.VAR_INT.readPrimitive(buffer) != 2
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported actor spatial command");
            }
            final var result = new ActorSpatialCommand(readAction(buffer), Types.VAR_INT.readPrimitive(buffer), Types.UUID.read(buffer),
                    Types.UUID.read(buffer), buffer.readBoolean(), buffer.readLong(),
                    new Position3f(buffer.readFloat(), buffer.readFloat(), buffer.readFloat()), buffer.readUnsignedByte(),
                    buffer.readLong(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(), buffer.readFloat());
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Trailing actor spatial command data");
            }
            return result;
        }

        @Override
        public void write(final ByteBuf buffer, final ActorSpatialCommand value) {
            Types.VAR_INT.writePrimitive(buffer, 2);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            buffer.writeByte(value.action.ordinal());
            Types.VAR_INT.writePrimitive(buffer, value.entityId);
            Types.UUID.write(buffer, value.uuid);
            Types.UUID.write(buffer, value.lifetime);
            buffer.writeBoolean(value.localPlayer).writeLong(value.revision);
            buffer.writeFloat(value.position.x()).writeFloat(value.position.y()).writeFloat(value.position.z());
            buffer.writeByte(value.flags).writeLong(value.duration).writeBoolean(value.predictionComponent)
                    .writeBoolean(value.headRotation).writeBoolean(value.clientPredicted).writeFloat(value.originOffset);
        }
    };

    private static Action readAction(final ByteBuf buffer) {
        return switch (buffer.readUnsignedByte()) {
            case 0 -> Action.MOVE;
            case 1 -> Action.CLEAR_INTERPOLATION;
            default -> throw new IllegalArgumentException("Unknown actor spatial action");
        };
    }

    public enum Action {
        MOVE,
        CLEAR_INTERPOLATION
    }

    public ActorSpatialCommand {
        Objects.requireNonNull(action);
        Objects.requireNonNull(uuid);
        Objects.requireNonNull(lifetime);
        Objects.requireNonNull(position);
        if (revision < 0 || flags < 0 || flags > 255 || !Float.isFinite(originOffset)
                || !Float.isFinite(position.x()) || !Float.isFinite(position.y()) || !Float.isFinite(position.z())) {
            throw new IllegalArgumentException("Invalid actor spatial command");
        }
    }

}
