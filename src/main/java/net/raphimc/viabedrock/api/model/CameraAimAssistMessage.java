/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** Negotiated, ordered aim state; actor bindings have the same lifetime as native actor snapshots. */
public sealed interface CameraAimAssistMessage permits CameraAimAssistMessage.Fragment, CameraAimAssistMessage.Binding, CameraAimAssistMessage.Remove, CameraAimAssistMessage.Withdraw {

    String CHANNEL = "viabedrock:camera_aim_assist_v2";
    int FRAGMENT_BYTES = 256 * 1024;
    // Transport memory guard, not a claim about native definition limits.
    int MAX_VIEW_BYTES = 64 * 1024 * 1024;
    Type<CameraAimAssistMessage> TYPE = new Type<>(CameraAimAssistMessage.class) {
        @Override
        public CameraAimAssistMessage read(final ByteBuf b) {
            if (Types.VAR_INT.readPrimitive(b) != 2 || Types.VAR_INT.readPrimitive(b) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported aim-assist transport");
            }
            final int kind = b.readUnsignedByte();
            final long sequence = b.readLong();
            sequence(sequence);
            final CameraAimAssistMessage message = switch (kind) {
                case 0 -> {
                    final boolean reset = b.readBoolean();
                    final int total = b.readInt();
                    final int offset = b.readInt();
                    validate(total, offset, b.readableBytes());
                    final byte[] data = new byte[b.readableBytes()];
                    b.readBytes(data);
                    yield new Fragment(sequence, reset, total, offset, data);
                }
                case 1 -> new Binding(sequence, Types.UUID.read(b), Types.UUID.read(b), b.readLong(), b.readInt(), b.readInt(), b.readInt(), b.readBoolean());
                case 2 -> new Remove(sequence, Types.UUID.read(b), Types.UUID.read(b));
                case 3 -> new Withdraw(sequence);
                default -> throw new IllegalArgumentException("Unknown aim-assist message");
            };
            if (b.isReadable()) {
                throw new IllegalArgumentException("Unexpected aim-assist transport fields");
            }
            return message;
        }

        @Override
        public void write(final ByteBuf b, final CameraAimAssistMessage value) {
            Types.VAR_INT.writePrimitive(b, 2);
            Types.VAR_INT.writePrimitive(b, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            b.writeByte(switch (value) {
                case Fragment _ -> 0;
                case Binding _ -> 1;
                case Remove _ -> 2;
                case Withdraw _ -> 3;
            });
            b.writeLong(value.sequence());
            switch (value) {
                case Fragment f -> b.writeBoolean(f.resetBindings).writeInt(f.totalLength).writeInt(f.offset).writeBytes(f.data);
                case Binding a -> {
                    Types.UUID.write(b, a.actor);
                    Types.UUID.write(b, a.lifetime);
                    b.writeLong(a.uniqueId).writeInt(a.presetId).writeInt(a.categoryId).writeInt(a.actorId).writeBoolean(a.localPlayer);
                }
                case Remove a -> {
                    Types.UUID.write(b, a.actor);
                    Types.UUID.write(b, a.lifetime);
                }
                case Withdraw _ -> { }
            }
        }
    };

    long sequence();

    static byte[] encode(final CameraAimAssistView view) {
        final ByteBuf b = Unpooled.buffer(256, MAX_VIEW_BYTES);
        try {
            CameraAimAssistView.TYPE.write(b, view);
            final byte[] bytes = new byte[b.readableBytes()];
            b.readBytes(bytes);
            return bytes;
        } finally {
            b.release();
        }
    }

    static void split(final long sequence, final boolean resetBindings, final byte[] bytes, final Consumer<CameraAimAssistMessage> send) {
        validate(bytes.length, 0, Math.min(bytes.length, FRAGMENT_BYTES));
        for (int offset = 0; offset < bytes.length; offset += FRAGMENT_BYTES) {
            send.accept(new Fragment(sequence, resetBindings, bytes.length, offset, Arrays.copyOfRange(bytes, offset, Math.min(offset + FRAGMENT_BYTES, bytes.length))));
        }
    }

    private static void sequence(final long value) {
        if (value < 0) {
            throw new IllegalArgumentException("Negative aim-assist sequence");
        }
    }

    private static void validate(final int total, final int offset, final int length) {
        if (total <= 0 || total > MAX_VIEW_BYTES || offset < 0 || offset >= total || length <= 0 || length > FRAGMENT_BYTES || length > total - offset) {
            throw new IllegalArgumentException("Invalid aim-assist fragment range");
        }
    }

    record Fragment(long sequence, boolean resetBindings, int totalLength, int offset, byte[] data) implements CameraAimAssistMessage {
        public Fragment {
            CameraAimAssistMessage.sequence(sequence);
            validate(totalLength, offset, data.length);
            data = data.clone();
        }

        @Override
        public byte[] data() {
            return this.data.clone();
        }
    }

    record Binding(long sequence, UUID actor, UUID lifetime, long uniqueId, int presetId, int categoryId, int actorId, boolean localPlayer) implements CameraAimAssistMessage {
        public Binding {
            CameraAimAssistMessage.sequence(sequence);
            Objects.requireNonNull(actor);
            Objects.requireNonNull(lifetime);
        }

        public Binding withSequence(final long value) {
            return new Binding(value, this.actor, this.lifetime, this.uniqueId, this.presetId, this.categoryId, this.actorId, this.localPlayer);
        }
    }

    record Remove(long sequence, UUID actor, UUID lifetime) implements CameraAimAssistMessage {
        public Remove {
            CameraAimAssistMessage.sequence(sequence);
            Objects.requireNonNull(actor);
            Objects.requireNonNull(lifetime);
        }
    }

    record Withdraw(long sequence) implements CameraAimAssistMessage {
        public Withdraw {
            CameraAimAssistMessage.sequence(sequence);
        }
    }

}
