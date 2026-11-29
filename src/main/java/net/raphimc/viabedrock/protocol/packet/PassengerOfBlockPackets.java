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
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.model.PassengerOfBlocks;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

/**
 * Seats actors on blocks like the native client. Starting a seat moves the actor to the block position plus the seat
 * offset, turns its yaw, head and body to the seat rotation, and stops its motion and interpolation. Leaving the seat
 * only forgets it, so the actor stays where the seat put it until the server moves it.
 */
public final class PassengerOfBlockPackets {

    private static final int INTERPOLATION_STEP_TICKS = 3;

    private PassengerOfBlockPackets() {
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.SET_PASSENGER_OF_BLOCK, ClientboundPackets26_3.ENTITY_POSITION_SYNC, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final long passengerUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // passenger
            final PassengerOfBlocks seat = wrapper.read(BedrockTypes.OPTIONAL_PASSENGER_OF_BLOCKS); // passenger of block data

            final Entity entity = entityTracker.getEntityByUid(passengerUniqueId);
            if (seat == null || entity == null) {
                wrapper.cancel();
                return;
            }
            seat(entity, seat);

            if (entity == entityTracker.getClientPlayer()) {
                wrapper.setPacketType(ClientboundPackets26_3.PLAYER_POSITION);
                entityTracker.getClientPlayer().writePlayerPositionPacketToClient(wrapper, Relative.NONE, true);
                return;
            }

            entity.clearSpatialInterpolation();
            final Position3f position = entity.javaPosition();
            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.VAR_INT, 1); // Stepped
            wrapper.write(Types.VAR_INT, 1); // 1 step
            wrapper.write(Types.DOUBLE, (double) position.x()); // x
            wrapper.write(Types.DOUBLE, (double) position.y()); // y
            wrapper.write(Types.DOUBLE, (double) position.z()); // z
            wrapper.write(Types.VAR_INT, INTERPOLATION_STEP_TICKS);
            wrapper.write(Types.FLOAT, entity.javaRotation().y()); // yaw
            wrapper.write(Types.FLOAT, entity.javaRotation().x()); // pitch
            wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground
            PacketFactory.sendJavaRotateHead(wrapper.user(), entity);
            PacketFactory.sendJavaEntityMotion(wrapper.user(), entity, Position3f.ZERO);
        });
    }

    /** Applies the actor state that the native client sets when the actor starts riding the block. */
    public static void seat(final Entity entity, final PassengerOfBlocks seat) {
        entity.setRotation(rotation(entity.rotation(), seat));
        entity.setPosition(position(seat));
    }

    /** The native client adds the offset to the block's minimum corner. It does not center the position on the block. */
    public static Position3f position(final PassengerOfBlocks seat) {
        return new Position3f(seat.position().x() + seat.offset().x(), seat.position().y() + seat.offset().y(), seat.position().z() + seat.offset().z());
    }

    /** Pitch stays unchanged. Yaw, head yaw and body yaw all take the seat rotation in degrees. */
    public static Position3f rotation(final Position3f current, final PassengerOfBlocks seat) {
        return new Position3f(current == null ? 0F : current.x(), seat.rotation(), seat.rotation());
    }

}
