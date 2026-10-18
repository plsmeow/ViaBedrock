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

import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.MapDecorationsMessage;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.util.map.JavaMapPaletteUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.MapTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.api.model.container.block.CartographyContainer;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.List;

public final class MapPackets {

    private MapPackets() {
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.MAP_ITEM_DATA, ClientboundPackets26_3.MAP_ITEM_DATA, wrapper -> {
            final long bedrockId = wrapper.read(BedrockTypes.VAR_LONG);
            final byte dimension = wrapper.read(Types.BYTE); // dimension
            final boolean locked = wrapper.read(Types.BOOLEAN);
            final BlockPosition origin = wrapper.read(BedrockTypes.BLOCK_POSITION); // origin

            final List<Long> creationMapIds;
            if (wrapper.read(Types.BOOLEAN)) { // creation map ids present
                final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                creationMapIds = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    creationMapIds.add(wrapper.read(BedrockTypes.VAR_LONG));
                }
            } else {
                creationMapIds = null;
            }

            final Byte scale = wrapper.read(Types.BOOLEAN) ? wrapper.read(Types.BYTE) : null;
            // Protocol 2225 pairs these ids with the decorations by index. They identify a decoration's
            // owner and never draw a marker of their own, so the decorations alone carry what is drawn.
            if (wrapper.read(Types.BOOLEAN)) { // tracked actor ids present
                final int trackedCount = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                for (int i = 0; i < trackedCount; i++) {
                    wrapper.read(BedrockTypes.INT_LE); // tracked actor type
                    if (wrapper.read(Types.BOOLEAN)) {
                        wrapper.read(BedrockTypes.VAR_LONG); // entity id
                    }
                    if (wrapper.read(Types.BOOLEAN)) {
                        wrapper.read(BedrockTypes.BLOCK_POSITION); // block position
                    }
                }
            }

            final ChannelStorage channels = wrapper.user().get(ChannelStorage.class);
            final boolean nativeIcons = channels != null && channels.hasChannel(MapDecorationsMessage.CHANNEL);
            final List<Decoration> decorations = new ArrayList<>();
            final List<MapDecorationsMessage.Decoration> nativeDecorations = new ArrayList<>();
            final boolean hasDecorations = wrapper.read(Types.BOOLEAN);
            if (hasDecorations) {
                final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                for (int i = 0; i < count; i++) {
                    final int type = Byte.toUnsignedInt(wrapper.read(Types.BYTE));
                    final byte rotation = wrapper.read(Types.BYTE);
                    final byte x = wrapper.read(Types.BYTE);
                    final byte y = wrapper.read(Types.BYTE);
                    final String label = wrapper.read(BedrockTypes.STRING);
                    final int color = wrapper.read(BedrockTypes.INT_LE); // ARGB
                    final int javaType = javaDecorationType(type, nativeIcons);
                    if (javaType != -1) {
                        decorations.add(new Decoration(javaType, x, y, rotation, label));
                        nativeDecorations.add(new MapDecorationsMessage.Decoration(type, color));
                    }
                }
            }

            int width = 0;
            int height = 0;
            int startX = 0;
            int startY = 0;
            short[] colors = new short[0];
            if (wrapper.read(Types.BOOLEAN)) {
                width = wrapper.read(BedrockTypes.VAR_INT);
            }
            if (wrapper.read(Types.BOOLEAN)) {
                height = wrapper.read(BedrockTypes.VAR_INT);
            }
            if (wrapper.read(Types.BOOLEAN)) {
                startX = wrapper.read(BedrockTypes.VAR_INT);
            }
            if (wrapper.read(Types.BOOLEAN)) {
                startY = wrapper.read(BedrockTypes.VAR_INT);
            }
            if (wrapper.read(Types.BOOLEAN)) {
                final int colorCount = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                if (width < 0 || height < 0 || startX < 0 || startY < 0
                        || width + startX > 128 || height + startY > 128 || colorCount != width * height) {
                    wrapper.cancel();
                    return;
                }

                final int[] bedrockColors = new int[colorCount];
                for (int i = 0; i < colorCount; i++) {
                    bedrockColors[i] = (int) (long) wrapper.read(BedrockTypes.UNSIGNED_INT_LE);
                }
                colors = JavaMapPaletteUtil.convertToJavaPalette(bedrockColors);
            }

            final MapTracker maps = wrapper.user().get(MapTracker.class);
            final MapTracker.MapData mapData = maps.updateData(bedrockId, dimension, locked, origin, scale, creationMapIds);
            if (nativeIcons && hasDecorations) {
                final PacketWrapper icons = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                icons.write(Types.STRING, MapDecorationsMessage.CHANNEL);
                icons.write(MapDecorationsMessage.TYPE, new MapDecorationsMessage(maps.javaId(bedrockId), nativeDecorations));
                icons.send(BedrockProtocol.class);
            }
            if (wrapper.user().get(InventoryTracker.class).getCurrentContainer() instanceof CartographyContainer cartography) {
                cartography.refresh();
            }
            wrapper.write(Types.VAR_INT, maps.javaId(bedrockId));
            wrapper.write(Types.BYTE, mapData.javaScale());
            wrapper.write(Types.BOOLEAN, locked);
            wrapper.write(Types.BOOLEAN, hasDecorations);
            if (hasDecorations) {
                wrapper.write(Types.VAR_INT, decorations.size());
                for (Decoration decoration : decorations) {
                    wrapper.write(Types.VAR_INT, decoration.type());
                    wrapper.write(Types.BYTE, decoration.x());
                    wrapper.write(Types.BYTE, decoration.y());
                    wrapper.write(Types.BYTE, decoration.rotation());
                    wrapper.write(Types.OPTIONAL_TAG, decoration.label().isEmpty() ? null : TextUtil.stringToNbt(decoration.label()));
                }
            }
            wrapper.write(Types.UNSIGNED_BYTE, (short) width);
            if (width > 0) {
                wrapper.write(Types.UNSIGNED_BYTE, (short) height);
                wrapper.write(Types.UNSIGNED_BYTE, (short) startX);
                wrapper.write(Types.UNSIGNED_BYTE, (short) startY);
                wrapper.write(Types.VAR_INT, colors.length);
                for (short color : colors) {
                    wrapper.write(Types.UNSIGNED_BYTE, color);
                }
            }
        });
    }

    /**
     * Selects the Java 26.3 map decoration type whose icon matches the native one. Bedrock draws types 0 to 15 from
     * cells of textures/map/map_icons and types 17 to 29 from one structure texture each, and skips NoDraw (16).
     * Markers that Java lacks keep the same shape in white when the client cannot draw native icons. With native
     * icons, the client replaces the sprite, so a sign marker only needs a Java entry to hold its place.
     */
    static int javaDecorationType(final int bedrockType, final boolean nativeIcons) {
        return switch (bedrockType) {
            case 0, 8, 9, 10, 11 -> 0; // white, pink, orange, yellow and teal markers -> player
            case 1 -> 1; // green marker -> frame
            case 2 -> 2; // red marker
            case 3 -> 3; // blue marker
            case 4 -> 26; // the XWhite cell draws a red X -> red_x
            case 5, 12 -> 5; // red and green triangles -> target_point
            case 6 -> 6; // player_off_map
            case 7 -> nativeIcons ? 0 : -1; // sign marker, no Java shape
            case 13 -> 7; // player_off_limits
            case 14 -> 8; // woodland_mansion
            case 15 -> 9; // ocean_monument
            case 17, 18, 19, 20, 21, 22, 23, 24 -> bedrockType + 10; // villages, jungle temple, swamp hut, trial chambers
            case 25 -> 35; // abandoned_camp
            case 26 -> 36; // ancient_city
            case 27 -> 38; // mineshaft
            case 28 -> 37; // desert_pyramid
            case 29 -> 39; // ocean_ruin_warm
            default -> -1;
        };
    }

    private record Decoration(int type, byte x, byte y, byte rotation, String label) {
    }

}
