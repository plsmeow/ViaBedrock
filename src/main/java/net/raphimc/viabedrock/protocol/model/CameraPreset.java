/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.model.CameraInstruction.Vec2;
import net.raphimc.viabedrock.protocol.model.CameraInstruction.Vec3;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Protocol 2193 presets. Optional false and zero values remain distinct from absence. */
public record CameraPreset(String name, String parent, Float posX, Float posY, Float posZ,
                           Float rotX, Float rotY, Float rotationSpeed, Boolean snapToTarget,
                           Vec2 horizontalRotationLimit, Vec2 verticalRotationLimit, Boolean continueTargeting,
                           Float trackingRadius, Vec2 viewOffset, Vec3 entityOffset, Float radius,
                           Float minYawLimit, Float maxYawLimit, Integer audioListener, Boolean playerEffects,
                           AimAssist aimAssist, Integer controlScheme, boolean applyInheritedStartingRotation,
                           Vec2 startingRotation) {

    public static final int MAX_PRESETS = 4096;
    public static final Type<CameraPreset> TYPE = new Type<>(CameraPreset.class) {
        @Override
        public CameraPreset read(final ByteBuf b) {
            return new CameraPreset(string(b), string(b), optional(b, ByteBuf::readFloatLE),
                    optional(b, ByteBuf::readFloatLE), optional(b, ByteBuf::readFloatLE),
                    optional(b, ByteBuf::readFloatLE), optional(b, ByteBuf::readFloatLE),
                    optional(b, ByteBuf::readFloatLE), optional(b, ByteBuf::readBoolean),
                    optional(b, CameraPreset::vec2), optional(b, CameraPreset::vec2),
                    optional(b, ByteBuf::readBoolean), optional(b, ByteBuf::readFloatLE),
                    optional(b, CameraPreset::vec2), optional(b, CameraPreset::vec3),
                    optional(b, ByteBuf::readFloatLE), optional(b, ByteBuf::readFloatLE),
                    optional(b, ByteBuf::readFloatLE), optional(b, v -> (int) v.readUnsignedByte()),
                    optional(b, ByteBuf::readBoolean), optional(b, v -> new AimAssist(
                            optional(v, CameraPreset::string), optional(v, b1 -> (int) b1.readUnsignedByte()),
                            optional(v, CameraPreset::vec2), optional(v, ByteBuf::readFloatLE))),
                    optional(b, v -> (int) v.readUnsignedByte()), b.readBoolean(), optional(b, CameraPreset::vec2));
        }

        @Override
        public void write(final ByteBuf b, final CameraPreset p) {
            BedrockTypes.STRING.write(b, p.name);
            BedrockTypes.STRING.write(b, p.parent);
            optional(b, p.posX, ByteBuf::writeFloatLE);
            optional(b, p.posY, ByteBuf::writeFloatLE);
            optional(b, p.posZ, ByteBuf::writeFloatLE);
            optional(b, p.rotX, ByteBuf::writeFloatLE);
            optional(b, p.rotY, ByteBuf::writeFloatLE);
            optional(b, p.rotationSpeed, ByteBuf::writeFloatLE);
            optional(b, p.snapToTarget, ByteBuf::writeBoolean);
            optional(b, p.horizontalRotationLimit, CameraPreset::vec2);
            optional(b, p.verticalRotationLimit, CameraPreset::vec2);
            optional(b, p.continueTargeting, ByteBuf::writeBoolean);
            optional(b, p.trackingRadius, ByteBuf::writeFloatLE);
            optional(b, p.viewOffset, CameraPreset::vec2);
            optional(b, p.entityOffset, CameraPreset::vec3);
            optional(b, p.radius, ByteBuf::writeFloatLE);
            optional(b, p.minYawLimit, ByteBuf::writeFloatLE);
            optional(b, p.maxYawLimit, ByteBuf::writeFloatLE);
            optional(b, p.audioListener, ByteBuf::writeByte);
            optional(b, p.playerEffects, ByteBuf::writeBoolean);
            optional(b, p.aimAssist, (v, a) -> {
                optional(v, a.preset, (out, value) -> BedrockTypes.STRING.write(out, value));
                optional(v, a.targetMode, ByteBuf::writeByte);
                optional(v, a.angle, CameraPreset::vec2);
                optional(v, a.distance, ByteBuf::writeFloatLE);
            });
            optional(b, p.controlScheme, ByteBuf::writeByte);
            b.writeBoolean(p.applyInheritedStartingRotation);
            optional(b, p.startingRotation, CameraPreset::vec2);
        }
    };

    public static final Type<List<CameraPreset>> LIST_TYPE = new Type<>(List.class) {
        @Override
        public List<CameraPreset> read(final ByteBuf b) {
            final int count = BedrockTypes.UNSIGNED_VAR_INT.readPrimitive(b);
            if (count < 0 || count > MAX_PRESETS) {
                throw new IllegalArgumentException("Too many camera presets");
            }
            final List<CameraPreset> result = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                result.add(TYPE.read(b));
            }
            return List.copyOf(result);
        }

        @Override
        public void write(final ByteBuf b, final List<CameraPreset> presets) {
            if (presets.size() > MAX_PRESETS) {
                throw new IllegalArgumentException("Too many camera presets");
            }
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(b, presets.size());
            for (final CameraPreset preset : presets) {
                TYPE.write(b, preset);
            }
        }
    };

    /** Starting-rotation flags belong to the child, outside ordinary optional-field inheritance. */
    public CameraPreset inherit(final CameraPreset p) {
        return new CameraPreset(this.name, this.parent, first(this.posX, p.posX), first(this.posY, p.posY),
                first(this.posZ, p.posZ), first(this.rotX, p.rotX), first(this.rotY, p.rotY),
                first(this.rotationSpeed, p.rotationSpeed), first(this.snapToTarget, p.snapToTarget),
                first(this.horizontalRotationLimit, p.horizontalRotationLimit),
                first(this.verticalRotationLimit, p.verticalRotationLimit), first(this.continueTargeting, p.continueTargeting),
                first(this.trackingRadius, p.trackingRadius), first(this.viewOffset, p.viewOffset),
                first(this.entityOffset, p.entityOffset), first(this.radius, p.radius),
                first(this.minYawLimit, p.minYawLimit), first(this.maxYawLimit, p.maxYawLimit),
                first(this.audioListener, p.audioListener), first(this.playerEffects, p.playerEffects),
                first(this.aimAssist, p.aimAssist), first(this.controlScheme, p.controlScheme),
                this.applyInheritedStartingRotation, this.startingRotation);
    }

    private static <T> T first(final T child, final T parent) {
        return child != null ? child : parent;
    }

    private static String string(final ByteBuf b) {
        final String value = BedrockTypes.STRING.read(b);
        if (value.length() > 1024) {
            throw new IllegalArgumentException("Camera preset string exceeds 1024 characters");
        }
        return value;
    }

    private static Vec2 vec2(final ByteBuf b) {
        return new Vec2(b.readFloatLE(), b.readFloatLE());
    }

    private static Vec3 vec3(final ByteBuf b) {
        return new Vec3(b.readFloatLE(), b.readFloatLE(), b.readFloatLE());
    }

    private static void vec2(final ByteBuf b, final Vec2 v) {
        b.writeFloatLE(v.x()).writeFloatLE(v.y());
    }

    private static void vec3(final ByteBuf b, final Vec3 v) {
        b.writeFloatLE(v.x()).writeFloatLE(v.y()).writeFloatLE(v.z());
    }

    private static <T> T optional(final ByteBuf b, final Function<ByteBuf, T> read) {
        return b.readBoolean() ? read.apply(b) : null;
    }

    private static <T> void optional(final ByteBuf b, final T value, final BiConsumer<ByteBuf, T> write) {
        b.writeBoolean(value != null);
        if (value != null) {
            write.accept(b, value);
        }
    }

    public record AimAssist(String preset, Integer targetMode, Vec2 angle, Float distance) {
        public AimAssist {
            if (targetMode != null && (targetMode < 0 || targetMode > 255)) {
                throw new IllegalArgumentException("Invalid aim-assist target mode byte");
            }
        }
    }

}
