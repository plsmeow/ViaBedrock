/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.Objects;

/** Completed local physics for one Java movement frame, admitted through the Java movement gates. */
public record PlayerPrediction(long frameId, Position3f position, Position3f motion, PlayerPosture posture, boolean horizontalCollision, boolean verticalCollision, boolean groundJump, boolean inWater, float itemUseScale) {

    public static final String CHANNEL = "viabedrock:player_prediction_v7";
    public static final Type<PlayerPrediction> TYPE = new Type<>(PlayerPrediction.class) {
        @Override
        public PlayerPrediction read(final ByteBuf buffer) {
            if (Types.VAR_INT.readPrimitive(buffer) != 7
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported player prediction");
            }
            final long frameId = Types.VAR_LONG.readPrimitive(buffer);
            final Position3f position = readVector(buffer);
            final Position3f motion = readVector(buffer);
            final int flags = buffer.readUnsignedByte();
            if ((flags & ~127) != 0) {
                throw new IllegalArgumentException("Invalid player prediction flags");
            }
            return new PlayerPrediction(frameId, position, motion, new PlayerPosture((flags & 1) != 0, (flags & 16) != 0, (flags & 32) != 0), (flags & 2) != 0, (flags & 4) != 0, (flags & 8) != 0, (flags & 64) != 0, buffer.readFloat());
        }

        @Override
        public void write(final ByteBuf buffer, final PlayerPrediction value) {
            Types.VAR_INT.writePrimitive(buffer, 7);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_LONG.writePrimitive(buffer, value.frameId());
            writeVector(buffer, value.position());
            writeVector(buffer, value.motion());
            buffer.writeByte((value.posture().swimming() ? 1 : 0) | (value.horizontalCollision() ? 2 : 0) | (value.verticalCollision() ? 4 : 0) | (value.groundJump() ? 8 : 0)
                    | (value.posture().crawling() ? 16 : 0) | (value.posture().sneaking() ? 32 : 0) | (value.inWater() ? 64 : 0));
            buffer.writeFloat(value.itemUseScale());
        }
    };

    public PlayerPrediction {
        Objects.requireNonNull(posture, "posture");
        if (frameId < 0) {
            throw new IllegalArgumentException("Invalid player prediction frame identity");
        }
        requireFinite(position);
        requireFinite(motion);
        if (!Float.isFinite(itemUseScale) || itemUseScale < 0F) {
            throw new IllegalArgumentException("Invalid item-use movement scale");
        }
    }

    public boolean matches(final Position3f position) {
        return close(this.position.x(), position.x()) && close(this.position.y(), position.y())
                && close(this.position.z(), position.z());
    }

    private static boolean close(final float expected, final float actual) {
        // Java omits moves below 0.0002 blocks; eye-offset conversion also rounds float coordinates.
        return Math.abs(expected - actual) <= Math.max(0.001F, Math.ulp(actual) * 2F);
    }

    private static void requireFinite(final Position3f vector) {
        if (vector == null || !Float.isFinite(vector.x()) || !Float.isFinite(vector.y()) || !Float.isFinite(vector.z())) {
            throw new IllegalArgumentException("Non-finite player prediction");
        }
    }

    private static Position3f readVector(final ByteBuf buffer) {
        return new Position3f(buffer.readFloat(), buffer.readFloat(), buffer.readFloat());
    }

    private static void writeVector(final ByteBuf buffer, final Position3f vector) {
        buffer.writeFloat(vector.x());
        buffer.writeFloat(vector.y());
        buffer.writeFloat(vector.z());
    }

}
