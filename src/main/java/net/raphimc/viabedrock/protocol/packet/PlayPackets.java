/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandlers;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.CommandOriginType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.Difficulty;
import net.raphimc.viabedrock.protocol.model.CommandOriginData;
import net.raphimc.viabedrock.protocol.storage.BlobCache;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.Map;
import java.util.UUID;

public final class PlayPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.SET_DIFFICULTY, ClientboundPackets26_3.CHANGE_DIFFICULTY, new PacketHandlers() {
            @Override
            public void register() {
                map(BedrockTypes.UNSIGNED_VAR_INT, Types.VAR_INT); // difficulty
                create(Types.BOOLEAN, false); // locked
                handler(wrapper -> wrapper.user().get(GameSessionStorage.class).setDifficulty(
                        Difficulty.getByValue(wrapper.get(Types.VAR_INT, 0), Difficulty.Unknown)));
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.CLIENT_CACHE_MISS_RESPONSE, null, wrapper -> {
            wrapper.cancel();
            final BlobCache blobCache = wrapper.user().get(BlobCache.class);
            final int length = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // blob count
            for (int i = 0; i < length; i++) {
                final long hash = wrapper.read(BedrockTypes.LONG_LE); // blob hash
                final byte[] blob = wrapper.read(BedrockTypes.BYTE_ARRAY); // blob data
                blobCache.addBlob(hash, blob);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.TRANSFER, ClientboundPackets26_3.TRANSFER, new PacketHandlers() {
            @Override
            protected void register() {
                map(BedrockTypes.STRING, Types.STRING); // address
                map(BedrockTypes.UNSIGNED_SHORT_LE, Types.VAR_INT); // port
                handler(wrapper -> {
                    if (wrapper.read(Types.BOOLEAN)) { // reload world
                        wrapper.cancel();
                    }
                });
                handler(wrapper -> {
                    if (wrapper.read(Types.BOOLEAN)) { // Gatherings Configuration
                        wrapper.read(BedrockTypes.UUID); // experienceId
                        wrapper.read(BedrockTypes.STRING); // experienceName
                        wrapper.read(BedrockTypes.UUID); // worldId
                        wrapper.read(BedrockTypes.STRING); // worldName
                        wrapper.read(BedrockTypes.STRING); // creatorId
                        wrapper.read(BedrockTypes.UUID); // targetId
                        wrapper.read(BedrockTypes.STRING); // scenarioId
                        wrapper.read(BedrockTypes.STRING); // serverId
                    }
                });
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.GAME_RULES_CHANGED, null, wrapper -> {
            wrapper.cancel();
            wrapper.user().get(GameRulesStorage.class).updateGameRules(wrapper.read(BedrockTypes.GAME_RULE_ARRAY)); // game rules
        });

        protocol.registerServerbound(ServerboundPackets26_3.CHANGE_DIFFICULTY, ServerboundBedrockPackets.SET_DIFFICULTY, wrapper -> {
            final int difficulty = wrapper.read(Types.VAR_INT);
            if (difficulty < 0 || difficulty > 3) {
                wrapper.cancel();
                return;
            }
            wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, difficulty);
        });

        protocol.registerServerbound(ServerboundPackets26_3.SET_GAME_RULE, null, wrapper -> {
            wrapper.cancel();
            final GameRulesStorage gameRules = wrapper.user().get(GameRulesStorage.class);
            final int count = wrapper.read(Types.VAR_INT);
            for (int i = 0; i < count; i++) {
                final String javaName = wrapper.read(Types.STRING);
                final String value = wrapper.read(Types.STRING);
                final String command = gameRules.toBedrockGameRuleCommand(javaName, value);
                if (command == null) {
                    continue;
                }

                final PacketWrapper request = PacketWrapper.create(ServerboundBedrockPackets.COMMAND_REQUEST, wrapper.user());
                request.write(BedrockTypes.STRING, command);
                request.write(BedrockTypes.COMMAND_ORIGIN_DATA, new CommandOriginData(CommandOriginType.Player, UUID.randomUUID(), ""));
                request.write(Types.BOOLEAN, false);
                request.write(BedrockTypes.STRING, ProtocolConstants.BEDROCK_COMMAND_VERSION);
                request.sendToServer(BedrockProtocol.class);
            }
        });

        protocol.registerServerbound(ServerboundPackets26_3.CLIENT_INFORMATION, ServerboundBedrockPackets.REQUEST_CHUNK_RADIUS, MultiStatePackets.CLIENT_SETTINGS_HANDLER);
        protocol.registerServerbound(ServerboundPackets26_3.CUSTOM_PAYLOAD, null, MultiStatePackets.CUSTOM_PAYLOAD_HANDLER);
        protocol.registerServerbound(ServerboundPackets26_3.PING_REQUEST, null, wrapper -> {
            wrapper.cancel();
            final PacketWrapper pongResponse = wrapper.create(ClientboundPackets26_3.PONG_RESPONSE);
            pongResponse.write(Types.LONG, wrapper.read(Types.LONG)); // time
            pongResponse.send(BedrockProtocol.class);
        });
    }

    static void sendJavaGameRuleValues(final UserConnection user) {
        final Map<String, String> values = user.get(GameRulesStorage.class).getJavaGameRuleValues();
        final PacketWrapper response = PacketWrapper.create(ClientboundPackets26_3.GAME_RULE_VALUES, user);
        writeJavaGameRuleValues(response, values);
        response.send(BedrockProtocol.class);
    }

    static void writeJavaGameRuleValues(final PacketWrapper response, final Map<String, String> values) {
        response.write(Types.VAR_INT, values.size());
        for (Map.Entry<String, String> entry : values.entrySet()) {
            response.write(Types.STRING, entry.getKey());
            response.write(Types.STRING, entry.getValue());
        }
    }

    private PlayPackets() {
    }

}
