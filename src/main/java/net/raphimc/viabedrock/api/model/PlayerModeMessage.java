/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Set;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;

/** A negotiated local mode event and an immutable copy of all native ability owners. */
public record PlayerModeMessage(int entityId, UUID uuid, UUID lifetime, long sequence, State state,
                                boolean change, PlayerModeTiming timing) {

    public static final String CHANNEL = "viabedrock:player_mode_v1";
    public static final int MAX_PAYLOAD_BYTES = 512;
    public static final Type<PlayerModeMessage> TYPE = new Type<>(PlayerModeMessage.class) {
        @Override
        public PlayerModeMessage read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_PAYLOAD_BYTES || Types.VAR_INT.readPrimitive(buffer) != 1
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported player mode message");
            }
            final int entityId = Types.VAR_INT.readPrimitive(buffer);
            final UUID uuid = Types.UUID.read(buffer);
            final UUID lifetime = Types.UUID.read(buffer);
            final long sequence = Types.VAR_LONG.readPrimitive(buffer);
            final int gameType = Types.VAR_INT.readPrimitive(buffer);
            final int levelGameType = Types.VAR_INT.readPrimitive(buffer);
            final int portalDuration = Types.VAR_INT.readPrimitive(buffer);
            final int count = buffer.readUnsignedByte();
            if (count > 6) {
                throw new IllegalArgumentException("Too many player ability layers");
            }
            final List<Layer> layers = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                layers.add(new Layer(buffer.readUnsignedByte(), buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readInt()));
            }
            final boolean change = buffer.readBoolean();
            final PlayerModeTiming timing = buffer.readBoolean() ? new PlayerModeTiming(Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer)) : null;
            final var value = new PlayerModeMessage(entityId, uuid, lifetime, sequence, new State(gameType, levelGameType, portalDuration, layers), change, timing);
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Trailing player mode data");
            }
            return value;
        }

        @Override
        public void write(final ByteBuf buffer, final PlayerModeMessage value) {
            Types.VAR_INT.writePrimitive(buffer, 1);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_INT.writePrimitive(buffer, value.entityId);
            Types.UUID.write(buffer, value.uuid);
            Types.UUID.write(buffer, value.lifetime);
            Types.VAR_LONG.writePrimitive(buffer, value.sequence);
            Types.VAR_INT.writePrimitive(buffer, value.state.gameType);
            Types.VAR_INT.writePrimitive(buffer, value.state.levelGameType);
            Types.VAR_INT.writePrimitive(buffer, value.state.portalDuration);
            buffer.writeByte(value.state.layers.size());
            for (Layer layer : value.state.layers) {
                buffer.writeByte(layer.id);
                buffer.writeInt(layer.declared);
                buffer.writeInt(layer.enabled);
                buffer.writeInt(layer.walkBits);
                buffer.writeInt(layer.flyBits);
                buffer.writeInt(layer.verticalBits);
            }
            buffer.writeBoolean(value.change);
            buffer.writeBoolean(value.timing != null);
            if (value.timing != null) {
                Types.VAR_LONG.writePrimitive(buffer, value.timing.tick());
                Types.VAR_LONG.writePrimitive(buffer, value.timing.inputTick());
                Types.VAR_LONG.writePrimitive(buffer, value.timing.inputFrame());
                Types.VAR_LONG.writePrimitive(buffer, value.timing.historyStartTick());
                Types.VAR_LONG.writePrimitive(buffer, value.timing.sourceFrame());
                Types.VAR_LONG.writePrimitive(buffer, value.timing.followingFrame());
            }
        }
    };

    public PlayerModeMessage {
        Objects.requireNonNull(uuid);
        Objects.requireNonNull(lifetime);
        Objects.requireNonNull(state);
        if (sequence < 0 || !change && timing != null) {
            throw new IllegalArgumentException("Invalid player mode message");
        }
    }

    public record State(int gameType, int levelGameType, int portalDuration, List<Layer> layers) {
        public State {
            layers = layers.stream().sorted(Comparator.comparingInt(Layer::id)).toList();
            if (gameType < -1 || gameType > 6 || levelGameType < -1 || levelGameType > 6
                    || portalDuration < 0 || portalDuration > 80 || layers.size() > 6
                    || layers.stream().map(Layer::id).distinct().count() != layers.size()) {
                throw new IllegalArgumentException("Invalid native player mode state");
            }
        }

        public static State capture(final int gameType, final int levelGameType, final int portalDuration, final PlayerAbilities abilities) {
            final List<Layer> layers = new ArrayList<>();
            abilities.abilityLayers().forEach((id, layer) -> layers.add(new Layer(id.getValue(), mask(layer.abilitiesSet()),
                    mask(layer.abilityValues()) & mask(layer.abilitiesSet()), Float.floatToRawIntBits(layer.walkSpeed()),
                    Float.floatToRawIntBits(layer.flySpeed()), Float.floatToRawIntBits(layer.verticalFlySpeed()))));
            return new State(gameType, levelGameType, portalDuration, layers);
        }

        public PlayerAbilities abilities() {
            final var result = new PlayerAbilities(0, (byte) 0, (byte) 0, new EnumMap<>(SerializedAbilitiesData_SerializedAbilitiesLayer.class));
            for (Layer layer : this.layers) {
                result.abilityLayers().put(SerializedAbilitiesData_SerializedAbilitiesLayer.getByValue(layer.id),
                        new PlayerAbilities.AbilitiesLayer(values(layer.declared), values(layer.enabled), Float.intBitsToFloat(layer.walkBits),
                                Float.intBitsToFloat(layer.flyBits), Float.intBitsToFloat(layer.verticalBits)));
            }
            return result;
        }

        public int eventMode() {
            return this.gameType == 5 ? this.levelGameType : this.gameType;
        }

        public static int portalDuration(final int mode, final int previous) {
            return switch (mode) {
                case 0, 2 -> 80;
                case 1 -> 0;
                default -> previous;
            };
        }

        private static int mask(final Set<AbilitiesIndex> values) {
            int mask = 0;
            for (AbilitiesIndex value : values) {
                if (value != AbilitiesIndex.Invalid) {
                    mask |= 1 << value.getValue();
                }
            }
            return mask;
        }

        private static EnumSet<AbilitiesIndex> values(final int mask) {
            final var result = EnumSet.noneOf(AbilitiesIndex.class);
            for (AbilitiesIndex value : AbilitiesIndex.values()) {
                if (value != AbilitiesIndex.Invalid && (mask & 1 << value.getValue()) != 0) {
                    result.add(value);
                }
            }
            return result;
        }
    }

    /** Float bits preserve signed zero and NaN payloads in historical state and equality. */
    public record Layer(int id, int declared, int enabled, int walkBits, int flyBits, int verticalBits) {
        public Layer {
            if (id < 0 || id >= 6 || (declared & ~0xFFFFF) != 0 || (enabled & ~declared) != 0) {
                throw new IllegalArgumentException("Invalid native player ability layer");
            }
        }
    }

}
