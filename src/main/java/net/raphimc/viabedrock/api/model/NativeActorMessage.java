/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.StringType;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;

import java.util.EnumMap;
import java.util.List;
import java.util.function.Predicate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.TreeMap;

/** Immutable native inputs, independent of frontend translation objects. */
public sealed interface NativeActorMessage permits NativeActorMessage.Snapshot, NativeActorMessage.Remove {

    String CHANNEL = "viabedrock:actor_state_v2";
    String CURRENT_CHANNEL = "viabedrock:actor_state_v3";
    String QUERY_CHANNEL = "viabedrock:actor_state_v4";
    String METADATA_CHANNEL = "viabedrock:actor_state_v5";
    String COLOR_CHANNEL = "viabedrock:actor_state_v6";
    String DATA_CHANNEL = "viabedrock:actor_state_v7";
    int MAX_PAYLOAD_BYTES = 1 << 20;
    int MAX_PROPERTIES = 4096;
    StringType STRING = new StringType(4096);
    Type<NativeActorMessage> TYPE = codec(2);
    Type<NativeActorMessage> CURRENT_TYPE = codec(3);
    Type<NativeActorMessage> QUERY_TYPE = codec(4);

    Type<NativeActorMessage> METADATA_TYPE = codec(5);
    Type<NativeActorMessage> COLOR_TYPE = codec(6);
    Type<NativeActorMessage> DATA_TYPE = codec(7);
    List<String> CHANNELS = List.of(DATA_CHANNEL, COLOR_CHANNEL, METADATA_CHANNEL, QUERY_CHANNEL, CURRENT_CHANNEL, CHANNEL);

    static String preferredChannel(final Predicate<String> registered) {
        for (final String channel : CHANNELS) {
            if (registered.test(channel)) {
                return channel;
            }
        }
        return null;
    }

    static boolean hasStateChannel(final Predicate<String> registered) {
        return preferredChannel(registered) != null;
    }

    static boolean hasIdentityChannel(final Predicate<String> registered) {
        final String channel = preferredChannel(registered);
        return channel != null && !CHANNEL.equals(channel);
    }

    static Type<NativeActorMessage> type(final String channel) {
        return switch (channel) {
            case DATA_CHANNEL -> DATA_TYPE;
            case COLOR_CHANNEL -> COLOR_TYPE;
            case METADATA_CHANNEL -> METADATA_TYPE;
            case QUERY_CHANNEL -> QUERY_TYPE;
            case CURRENT_CHANNEL -> CURRENT_TYPE;
            case CHANNEL -> TYPE;
            default -> throw new IllegalArgumentException("Unknown native actor channel");
        };
    }

    private static Type<NativeActorMessage> codec(final int revision) {
        return new Type<>(NativeActorMessage.class) {
            // values() copies the constant array on every call, so read the limits once per codec.
            private final int maxFlags = ActorFlags.values().length;
            private final int maxMetadata = ActorDataIds.values().length;

            @Override
            public NativeActorMessage read(final ByteBuf buffer) {
                if (buffer.readableBytes() > MAX_PAYLOAD_BYTES
                        || Types.VAR_INT.readPrimitive(buffer) != revision
                        || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                    throw new IllegalArgumentException("Unsupported native actor state");
                }
                final int kind = buffer.readUnsignedByte();
                final UUID uuid = Types.UUID.read(buffer);
                final UUID lifetime = Types.UUID.read(buffer);
                final boolean local = buffer.readBoolean();
                final NativeActorMessage message;
                if (kind == 0) {
                    final long runtimeId = buffer.readLong();
                    final Long uniqueId = revision >= 3 ? buffer.readLong() : null;
                    final Long targetId = revision >= 4 ? buffer.readLong() : null;
                    final String identifier = STRING.read(buffer);
                    final String actorName = STRING.read(buffer);
                    final float scale = buffer.readFloat();
                    final int variant = buffer.readInt();
                    final int markVariant = buffer.readInt();
                    final Integer spellColor = buffer.readBoolean() ? buffer.readInt() : null;
                    final Set<ActorFlags> flags = new HashSet<>();
                    final int flagCount = count(buffer, this.maxFlags);
                    for (int i = 0; i < flagCount; i++) {
                        final ActorFlags flag = ActorFlags.getByValue(Types.VAR_INT.readPrimitive(buffer));
                        if (flag == null || !flags.add(flag)) {
                            throw new IllegalArgumentException("Invalid native actor flag");
                        }
                    }
                    final Map<String, Object> properties = new HashMap<>();
                    final int propertyCount = count(buffer, MAX_PROPERTIES);
                    for (int i = 0; i < propertyCount; i++) {
                        final String name = STRING.read(buffer);
                        final Object value = switch (buffer.readUnsignedByte()) {
                            case 0 -> STRING.read(buffer);
                            case 1 -> buffer.readBoolean();
                            case 2 -> buffer.readInt();
                            case 3 -> buffer.readLong();
                            case 4 -> buffer.readFloat();
                            case 5 -> buffer.readDouble();
                            default -> throw new IllegalArgumentException("Unknown native actor property type");
                        };
                        if (properties.putIfAbsent(name, value) != null) {
                            throw new IllegalArgumentException("Duplicate native actor property");
                        }
                    }
                    final Map<ActorDataIds, Integer> integerMetadata;
                    if (revision >= 5) {
                        integerMetadata = new EnumMap<>(ActorDataIds.class);
                        final int metadataCount = count(buffer, this.maxMetadata);
                        for (int i = 0; i < metadataCount; i++) {
                            final var id = ActorDataIds.getByValue(Types.VAR_INT.readPrimitive(buffer));
                            if (id == null || integerMetadata.putIfAbsent(id, buffer.readInt()) != null) {
                                throw new IllegalArgumentException("Invalid native actor integer metadata");
                            }
                        }
                    } else {
                        integerMetadata = null;
                    }
                    final Colors colors = revision >= 6 ? new Colors(buffer.readUnsignedByte(), buffer.readUnsignedByte()) : null;
                    final Map<ActorDataIds, Number> numericMetadata;
                    if (revision >= 7) {
                        numericMetadata = new EnumMap<>(ActorDataIds.class);
                        final int metadataCount = count(buffer, this.maxMetadata);
                        for (int i = 0; i < metadataCount; i++) {
                            final var id = ActorDataIds.getByValue(Types.VAR_INT.readPrimitive(buffer));
                            final Number value = switch (buffer.readUnsignedByte()) {
                                case 0 -> buffer.readShort();
                                case 1 -> buffer.readLong();
                                case 2 -> buffer.readFloat();
                                case 3 -> buffer.readByte();
                                default -> throw new IllegalArgumentException("Invalid native actor data type");
                            };
                            if (id == null || numericMetadata.putIfAbsent(id, value) != null) {
                                throw new IllegalArgumentException("Invalid native actor data");
                            }
                        }
                    } else {
                        numericMetadata = null;
                    }
                    message = new Snapshot(uuid, lifetime, local, runtimeId, identifier, actorName, scale, flags, variant, markVariant, spellColor, properties, uniqueId, targetId, integerMetadata, colors, numericMetadata);
                } else if (kind == 1) {
                    message = new Remove(uuid, lifetime, local);
                } else {
                    throw new IllegalArgumentException("Unknown native actor state message");
                }
                if (buffer.isReadable()) {
                    throw new IllegalArgumentException("Trailing native actor state data");
                }
                return message;
            }

            @Override
            public void write(final ByteBuf buffer, final NativeActorMessage message) {
                if (revision >= 3 && message instanceof Snapshot snapshot && snapshot.uniqueId == null) {
                    throw new IllegalArgumentException("Missing native actor unique ID");
                }
                if (revision >= 4 && message instanceof Snapshot snapshot && snapshot.targetId == null) {
                    throw new IllegalArgumentException("Missing native actor target metadata");
                }
                if (revision >= 5 && message instanceof Snapshot snapshot && snapshot.integerMetadata == null) {
                    throw new IllegalArgumentException("Missing native actor integer metadata");
                }
                if (revision >= 7 && message instanceof Snapshot snapshot && snapshot.numericMetadata == null) {
                    throw new IllegalArgumentException("Native actor data is unavailable");
                }
                if (revision >= 6 && message instanceof Snapshot snapshot && snapshot.colors == null) {
                    throw new IllegalArgumentException("Native actor color metadata is unavailable");
                }
                final int start = buffer.writerIndex();
                Types.VAR_INT.writePrimitive(buffer, revision);
                Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
                buffer.writeByte(message instanceof Snapshot ? 0 : 1);
                Types.UUID.write(buffer, message.uuid());
                Types.UUID.write(buffer, message.lifetime());
                buffer.writeBoolean(message.localPlayer());
                if (message instanceof Snapshot snapshot) {
                    buffer.writeLong(snapshot.runtimeId);
                    if (revision >= 3) {
                        buffer.writeLong(snapshot.uniqueId);
                    }
                    if (revision >= 4) {
                        buffer.writeLong(snapshot.targetId);
                    }
                    STRING.write(buffer, snapshot.identifier);
                    STRING.write(buffer, snapshot.name);
                    buffer.writeFloat(snapshot.scale).writeInt(snapshot.variant).writeInt(snapshot.markVariant);
                    buffer.writeBoolean(snapshot.spellColor != null);
                    if (snapshot.spellColor != null) {
                        buffer.writeInt(snapshot.spellColor);
                    }
                    Types.VAR_INT.writePrimitive(buffer, snapshot.flags.size());
                    for (ActorFlags flag : snapshot.flags.stream().sorted(java.util.Comparator.comparingInt(ActorFlags::getValue)).toList()) {
                        Types.VAR_INT.writePrimitive(buffer, flag.getValue());
                    }
                    if (snapshot.properties.size() > MAX_PROPERTIES) {
                        throw new IllegalArgumentException("Too many native actor properties");
                    }
                    Types.VAR_INT.writePrimitive(buffer, snapshot.properties.size());
                    for (var entry : new TreeMap<>(snapshot.properties).entrySet()) {
                        STRING.write(buffer, entry.getKey());
                        switch (entry.getValue()) {
                            case String string -> {
                                buffer.writeByte(0);
                                STRING.write(buffer, string);
                            }
                            case Boolean bool -> buffer.writeByte(1).writeBoolean(bool);
                            case Integer integer -> buffer.writeByte(2).writeInt(integer);
                            case Long integer -> buffer.writeByte(3).writeLong(integer);
                            case Float number -> buffer.writeByte(4).writeFloat(number);
                            case Double number -> buffer.writeByte(5).writeDouble(number);
                            default -> throw new IllegalArgumentException("Unsupported native actor property type");
                        }
                        checkSize(buffer, start);
                    }
                    if (revision >= 5) {
                        Types.VAR_INT.writePrimitive(buffer, snapshot.integerMetadata.size());
                        for (var entry : snapshot.integerMetadata.entrySet().stream()
                                .sorted(java.util.Comparator.comparingInt(value -> value.getKey().getValue())).toList()) {
                            Types.VAR_INT.writePrimitive(buffer, entry.getKey().getValue());
                            buffer.writeInt(entry.getValue());
                            checkSize(buffer, start);
                        }
                    }
                    if (revision >= 6) {
                        buffer.writeByte(snapshot.colors.primary).writeByte(snapshot.colors.secondary);
                    }
                    if (revision >= 7) {
                        Types.VAR_INT.writePrimitive(buffer, snapshot.numericMetadata.size());
                        for (var entry : snapshot.numericMetadata.entrySet().stream()
                                .sorted(java.util.Comparator.comparingInt(value -> value.getKey().getValue())).toList()) {
                            Types.VAR_INT.writePrimitive(buffer, entry.getKey().getValue());
                            switch (entry.getValue()) {
                                case Short value -> buffer.writeByte(0).writeShort(value);
                                case Long value -> buffer.writeByte(1).writeLong(value);
                                case Float value -> buffer.writeByte(2).writeFloat(value);
                                case Byte value -> buffer.writeByte(3).writeByte(value);
                                default -> throw new IllegalArgumentException("Unsupported native actor data type");
                            }
                            checkSize(buffer, start);
                        }
                    }
                }
                checkSize(buffer, start);
            }

            private static int count(final ByteBuf buffer, final int maximum) {
                final int count = Types.VAR_INT.readPrimitive(buffer);
                if (count < 0 || count > maximum) {
                    throw new IllegalArgumentException("Invalid native actor state count");
                }
                return count;
            }

            private static void checkSize(final ByteBuf buffer, final int start) {
                if (buffer.writerIndex() - start > MAX_PAYLOAD_BYTES) {
                    throw new IllegalArgumentException("Native actor state exceeds the payload limit");
                }
            }
        };
    }

    UUID uuid();

    UUID lifetime();

    boolean localPlayer();

    record Snapshot(UUID uuid, UUID lifetime, boolean localPlayer, long runtimeId, String identifier, String name,
                    float scale, Set<ActorFlags> flags, int variant, int markVariant, Integer spellColor,
                    Map<String, Object> properties, Long uniqueId, Long targetId,
                    Map<ActorDataIds, Integer> integerMetadata, Colors colors,
                    Map<ActorDataIds, Number> numericMetadata) implements NativeActorMessage {
        /** Legacy snapshots have no native unique ID association. */
        public Snapshot(final UUID uuid, final UUID lifetime, final boolean localPlayer, final long runtimeId,
                        final String identifier, final String name, final float scale, final Set<ActorFlags> flags,
                        final int variant, final int markVariant, final Integer spellColor, final Map<String, Object> properties) {
            this(uuid, lifetime, localPlayer, runtimeId, identifier, name, scale, flags, variant, markVariant, spellColor, properties, null, null, null, null, null);
        }

        /** Identity-only snapshots do not carry native query metadata. */
        public Snapshot(final UUID uuid, final UUID lifetime, final boolean localPlayer, final long runtimeId,
                        final String identifier, final String name, final float scale, final Set<ActorFlags> flags,
                        final int variant, final int markVariant, final Integer spellColor, final Map<String, Object> properties,
                        final Long uniqueId) {
            this(uuid, lifetime, localPlayer, runtimeId, identifier, name, scale, flags, variant, markVariant, spellColor, properties, uniqueId, null, null, null, null);
        }

        /** Target-aware legacy snapshots have no typed integer metadata view. */
        public Snapshot(final UUID uuid, final UUID lifetime, final boolean localPlayer, final long runtimeId,
                        final String identifier, final String name, final float scale, final Set<ActorFlags> flags,
                        final int variant, final int markVariant, final Integer spellColor, final Map<String, Object> properties,
                        final Long uniqueId, final Long targetId) {
            this(uuid, lifetime, localPlayer, runtimeId, identifier, name, scale, flags, variant, markVariant,
                    spellColor, properties, uniqueId, targetId, null, null, null);
        }

        /** Integer-metadata snapshots predate native byte-sized palette indices. */
        public Snapshot(final UUID uuid, final UUID lifetime, final boolean localPlayer, final long runtimeId,
                        final String identifier, final String name, final float scale, final Set<ActorFlags> flags,
                        final int variant, final int markVariant, final Integer spellColor, final Map<String, Object> properties,
                        final Long uniqueId, final Long targetId, final Map<ActorDataIds, Integer> integerMetadata) {
            this(uuid, lifetime, localPlayer, runtimeId, identifier, name, scale, flags, variant, markVariant,
                    spellColor, properties, uniqueId, targetId, integerMetadata, null, null);
        }

        /** Palette snapshots predate the short, long and float actor data view. */
        public Snapshot(final UUID uuid, final UUID lifetime, final boolean localPlayer, final long runtimeId,
                        final String identifier, final String name, final float scale, final Set<ActorFlags> flags,
                        final int variant, final int markVariant, final Integer spellColor, final Map<String, Object> properties,
                        final Long uniqueId, final Long targetId, final Map<ActorDataIds, Integer> integerMetadata,
                        final Colors colors) {
            this(uuid, lifetime, localPlayer, runtimeId, identifier, name, scale, flags, variant, markVariant,
                    spellColor, properties, uniqueId, targetId, integerMetadata, colors, null);
        }

        public Snapshot {
            integerMetadata = integerMetadata == null ? null : Map.copyOf(integerMetadata);
            numericMetadata = numericMetadata == null ? null : Map.copyOf(numericMetadata);
            if (numericMetadata != null && !numericMetadata.values().stream()
                    .allMatch(value -> value instanceof Byte || value instanceof Short || value instanceof Long || value instanceof Float)) {
                throw new IllegalArgumentException("Unsupported native actor data type");
            }
            flags = Set.copyOf(flags);
            properties = Map.copyOf(properties);
            for (Object value : properties.values()) {
                if (!(value instanceof String || value instanceof Boolean || value instanceof Integer
                        || value instanceof Long || value instanceof Float || value instanceof Double)) {
                    throw new IllegalArgumentException("Unsupported native actor property type");
                }
            }
        }
    }

    /** Raw unsigned native palette indices, independent of frontend dye colors. */
    record Colors(int primary, int secondary) {
        public Colors {
            if (primary < 0 || primary > 255 || secondary < 0 || secondary > 255) {
                throw new IllegalArgumentException("Native actor palette index must fit an unsigned byte");
            }
        }
    }

    record Remove(UUID uuid, UUID lifetime, boolean localPlayer) implements NativeActorMessage {
    }

}
