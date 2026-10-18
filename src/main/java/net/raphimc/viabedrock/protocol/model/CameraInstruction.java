/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.api.model.CameraEase;
import net.raphimc.viabedrock.api.model.CameraPose.Vector;
import net.raphimc.viabedrock.api.model.CameraSplineProgram;
import net.raphimc.viabedrock.api.model.CameraSplineProgram.Keyframe;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Protocol 2193 camera fields. Null means absent, including optional booleans. */
public record CameraInstruction(SetCamera set, Boolean clear, Fade fade, Target target, Boolean removeTarget,
                                FieldOfView fieldOfView, Spline spline, Long attachToEntity, Boolean detachFromEntity) {

    public static final Type<CameraInstruction> TYPE = new Type<>(CameraInstruction.class) {
        @Override
        public CameraInstruction read(final ByteBuf buffer) {
            return new CameraInstruction(optional(buffer, CameraInstruction::readSet), optional(buffer, ByteBuf::readBoolean),
                    optional(buffer, CameraInstruction::readFade), optional(buffer, b -> new Target(optional(b, CameraInstruction::readVec3), b.readLongLE())),
                    optional(buffer, ByteBuf::readBoolean), optional(buffer, b -> new FieldOfView(b.readFloatLE(), b.readFloatLE(), string(b), b.readBoolean())),
                    optional(buffer, CameraInstruction::readSpline), optional(buffer, ByteBuf::readLongLE), optional(buffer, ByteBuf::readBoolean));
        }

        @Override
        public void write(final ByteBuf buffer, final CameraInstruction value) {
            optional(buffer, value.set, CameraInstruction::writeSet);
            optional(buffer, value.clear, ByteBuf::writeBoolean);
            optional(buffer, value.fade, CameraInstruction::writeFade);
            optional(buffer, value.target, (b, target) -> {
                optional(b, target.centerOffset, CameraInstruction::writeVec3);
                b.writeLongLE(target.actorUniqueId);
            });
            optional(buffer, value.removeTarget, ByteBuf::writeBoolean);
            optional(buffer, value.fieldOfView, (b, fov) -> {
                b.writeFloatLE(fov.value).writeFloatLE(fov.easeTime);
                BedrockTypes.STRING.write(b, fov.easeType);
                b.writeBoolean(fov.clear);
            });
            optional(buffer, value.spline, CameraInstruction::writeSpline);
            optional(buffer, value.attachToEntity, ByteBuf::writeLongLE);
            optional(buffer, value.detachFromEntity, ByteBuf::writeBoolean);
        }
    };

    /** Native camera actions are mutually exclusive, even when several optional fields are present. */
    public Action action() {
        if (this.set != null) {
            return Action.SET;
        }
        if (this.attachToEntity != null) {
            return Action.ATTACH;
        }
        if (Boolean.TRUE.equals(this.detachFromEntity)) {
            return Action.DETACH;
        }
        if (Boolean.TRUE.equals(this.removeTarget)) {
            return Action.REMOVE_TARGET;
        }
        if (this.target != null) {
            return Action.TARGET;
        }
        if (this.fieldOfView != null) {
            return Action.FIELD_OF_VIEW;
        }
        if (this.spline != null) {
            return Action.SPLINE;
        }
        if (Boolean.TRUE.equals(this.clear)) {
            return Action.CLEAR;
        }
        return Action.NONE;
    }

    public enum Action {
        SET, ATTACH, DETACH, REMOVE_TARGET, TARGET, FIELD_OF_VIEW, SPLINE, CLEAR, NONE
    }

    private static SetCamera readSet(final ByteBuf b) {
        return new SetCamera(b.readUnsignedIntLE(), optional(b, v -> new Ease(v.readUnsignedByte(), v.readFloatLE())),
                optional(b, CameraInstruction::readVec3), optional(b, CameraInstruction::readVec2), optional(b, CameraInstruction::readVec3),
                optional(b, CameraInstruction::readVec2), optional(b, CameraInstruction::readVec3), optional(b, ByteBuf::readBoolean), b.readBoolean());
    }

    private static void writeSet(final ByteBuf b, final SetCamera value) {
        b.writeIntLE((int) value.preset);
        optional(b, value.ease, (v, ease) -> v.writeByte(ease.type).writeFloatLE(ease.duration));
        optional(b, value.position, CameraInstruction::writeVec3);
        optional(b, value.rotation, CameraInstruction::writeVec2);
        optional(b, value.facing, CameraInstruction::writeVec3);
        optional(b, value.viewOffset, CameraInstruction::writeVec2);
        optional(b, value.entityOffset, CameraInstruction::writeVec3);
        optional(b, value.defaults, ByteBuf::writeBoolean);
        b.writeBoolean(value.ignoreStartingValues);
    }

    private static Fade readFade(final ByteBuf b) {
        return new Fade(optional(b, v -> new Times(v.readFloatLE(), v.readFloatLE(), v.readFloatLE())), optional(b, CameraInstruction::readVec3));
    }

    private static void writeFade(final ByteBuf b, final Fade value) {
        optional(b, value.times, (v, time) -> v.writeFloatLE(time.fadeIn).writeFloatLE(time.hold).writeFloatLE(time.fadeOut));
        optional(b, value.color, CameraInstruction::writeVec3);
    }

    private static Spline readSpline(final ByteBuf b) {
        final float time = b.readFloatLE();
        final int type = b.readUnsignedByte();
        final List<Vec3> curve = list(b, CameraInstruction::readVec3);
        final List<Progress> progress = list(b, v -> new Progress(v.readFloatLE(), v.readFloatLE(), string(v)));
        final List<Rotation> rotation = list(b, v -> new Rotation(readVec3(v), v.readFloatLE(), string(v)));
        return new Spline(time, type, curve, progress, rotation, string(b), b.readBoolean());
    }

    private static void writeSpline(final ByteBuf b, final Spline value) {
        b.writeFloatLE(value.totalTime);
        b.writeByte(value.type);
        list(b, value.curve, CameraInstruction::writeVec3);
        list(b, value.progress, (v, frame) -> {
            v.writeFloatLE(frame.value).writeFloatLE(frame.time);
            BedrockTypes.STRING.write(v, frame.easeType);
        });
        list(b, value.rotations, (v, frame) -> {
            writeVec3(v, frame.value);
            v.writeFloatLE(frame.time);
            BedrockTypes.STRING.write(v, frame.easeType);
        });
        BedrockTypes.STRING.write(b, value.identifier);
        b.writeBoolean(value.loadFromJson);
    }

    private static String string(final ByteBuf b) {
        final String value = BedrockTypes.STRING.read(b);
        if (value.length() > 1024) {
            throw new IllegalArgumentException("Camera string exceeds 1024 characters");
        }
        return value;
    }

    private static Vec2 readVec2(final ByteBuf b) {
        return new Vec2(b.readFloatLE(), b.readFloatLE());
    }

    private static Vec3 readVec3(final ByteBuf b) {
        return new Vec3(b.readFloatLE(), b.readFloatLE(), b.readFloatLE());
    }

    private static void writeVec2(final ByteBuf b, final Vec2 v) {
        b.writeFloatLE(v.x).writeFloatLE(v.y);
    }

    private static void writeVec3(final ByteBuf b, final Vec3 v) {
        b.writeFloatLE(v.x).writeFloatLE(v.y).writeFloatLE(v.z);
    }

    private static <T> T optional(final ByteBuf b, final Function<ByteBuf, T> reader) {
        return b.readBoolean() ? reader.apply(b) : null;
    }

    private static <T> void optional(final ByteBuf b, final T value, final BiConsumer<ByteBuf, T> writer) {
        b.writeBoolean(value != null);
        if (value != null) {
            writer.accept(b, value);
        }
    }

    private static <T> List<T> list(final ByteBuf b, final Function<ByteBuf, T> reader) {
        final int count = BedrockTypes.UNSIGNED_VAR_INT.readPrimitive(b);
        if (count < 0 || count > 4096) {
            throw new IllegalArgumentException("Too many camera spline entries");
        }
        final List<T> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(reader.apply(b));
        }
        return values;
    }

    private static <T> void list(final ByteBuf b, final List<T> values, final BiConsumer<ByteBuf, T> writer) {
        BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(b, values.size());
        for (final T value : values) {
            writer.accept(b, value);
        }
    }

    public record Vec2(float x, float y) { }

    public record Vec3(float x, float y, float z) { }

    public record Ease(int type, float duration) { }

    public record SetCamera(long preset, Ease ease, Vec3 position, Vec2 rotation, Vec3 facing,
                            Vec2 viewOffset, Vec3 entityOffset, Boolean defaults, boolean ignoreStartingValues) { }

    public record Fade(Times times, Vec3 color) { }

    public record Times(float fadeIn, float hold, float fadeOut) { }

    public record Target(Vec3 centerOffset, long actorUniqueId) { }

    public record FieldOfView(float value, float easeTime, String easeType, boolean clear) { }

    public record Progress(float value, float time, String easeType) { }

    public record Rotation(Vec3 value, float time, String easeType) { }

    public record Spline(float totalTime, int type, List<Vec3> curve, List<Progress> progress,
                         List<Rotation> rotations, String identifier, boolean loadFromJson) {
        public Spline {
            curve = List.copyOf(curve);
            progress = List.copyOf(progress);
            rotations = List.copyOf(rotations);
            if (curve.size() > 4096 || progress.size() > 4096 || rotations.size() > 4096) {
                throw new IllegalArgumentException("Too many camera spline entries");
            }
            if (type < 0 || type > 255 || identifier == null || identifier.length() > 1024) {
                throw new IllegalArgumentException("Invalid camera spline fields");
            }
        }

        public CameraSplineProgram compile() {
            if (this.loadFromJson) {
                throw new IllegalArgumentException("Unresolved named camera spline " + this.identifier);
            }
            if (this.type != 0 && this.type != 1) {
                throw new IllegalArgumentException("Unsupported camera spline type " + this.type);
            }
            return new CameraSplineProgram(this.totalTime, this.type == 1,
                    this.curve.stream().map(v -> new Vector(v.x, v.y, v.z)).toList(),
                    this.progress.stream().map(f -> new Keyframe(
                            new Vector(f.value, 0, 0), f.time,
                            CameraEase.fromName(f.easeType))).toList(),
                    this.rotations.stream().map(f -> new Keyframe(
                            new Vector(f.value.x * .017453292F, f.value.y * .017453292F, f.value.z * .017453292F),
                            f.time, CameraEase.fromName(f.easeType))).toList());
        }
    }

}
