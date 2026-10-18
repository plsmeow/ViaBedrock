/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class MountInventoryPacketTest {

    @Test
    void updateEquipOpensMuleStorageAndConsumesItsCompletePayload() throws Exception {
        final Fixture fixture = new Fixture();
        final ByteBuf input = fixture.equipment(0);
        final ByteBuf output = Unpooled.buffer();
        try {
            final PacketWrapper packet = fixture.translate(ClientboundBedrockPackets.UPDATE_EQUIP, input);
            packet.writeToBuffer(output);
            assertEquals(ClientboundPackets26_3.MOUNT_SCREEN_OPEN.getId(), Types.VAR_INT.read(output));
            assertEquals(8, Types.VAR_INT.read(output));
            assertEquals(5, Types.VAR_INT.read(output));
            assertEquals(47, Types.INT.read(output));
            assertEquals(0, input.readableBytes());
            assertEquals(0, output.readableBytes());
            assertEquals(16, fixture.inventory.getCurrentContainer().size());
            assertEquals(17, fixture.inventory.getCurrentContainer().javaSize());
            assertEquals(1, fixture.inventory.currentContainerGeneration());
            assertNull(fixture.inventory.currentContainerOpenContext());
        } finally {
            input.release();
            output.release();
        }
    }

    @Test
    void eitherOpeningOrderRetainsOneContainerAndDoesNotLoseItsContents() throws Exception {
        for (final boolean equipmentFirst : new boolean[]{false, true}) {
            final Fixture fixture = new Fixture();
            final ByteBuf first = equipmentFirst ? fixture.equipment(16) : fixture.open();
            final ByteBuf second = equipmentFirst ? fixture.open() : fixture.equipment(16);
            try {
                final PacketWrapper firstPacket = fixture.translate(equipmentFirst
                        ? ClientboundBedrockPackets.UPDATE_EQUIP : ClientboundBedrockPackets.CONTAINER_OPEN, first);
                assertFalse(firstPacket.isCancelled());
                final var container = fixture.inventory.getCurrentContainer();
                final long generation = fixture.inventory.currentContainerGeneration();
                if (equipmentFirst) {
                    assertNull(fixture.inventory.currentContainerOpenContext());
                }
                final var item = new BedrockItem(1);
                item.setNetId(51);
                container.setItem(15, item);
                final PacketWrapper secondPacket = fixture.translate(equipmentFirst
                        ? ClientboundBedrockPackets.CONTAINER_OPEN : ClientboundBedrockPackets.UPDATE_EQUIP, second);
                assertTrue(secondPacket.isCancelled());
                assertSame(container, fixture.inventory.getCurrentContainer());
                assertEquals(generation, fixture.inventory.currentContainerGeneration());
                final var origin = fixture.inventory.currentContainerOpenContext();
                assertEquals(ContainerType.HORSE.getValue(), Byte.toUnsignedInt(origin.nativeType()));
                assertEquals(new BlockPosition(0, 64, 0), origin.position());
                assertEquals(fixture.mule.uniqueId(), origin.actorUniqueId());
                assertEquals(51, container.getItem(15).netId());
                assertEquals(0, first.readableBytes());
                assertEquals(0, second.readableBytes());
            } finally {
                first.release();
                second.release();
            }
        }
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final Entity mule = new Entity(this.user, 33, 45, "minecraft:mule", 47, new UUID(0, 1), null);
        private final TestProtocol protocol = new TestProtocol();

        private Fixture() {
            this.mule.entityData().put(ActorDataIds.CONTAINER_SIZE,
                    new EntityData(45, EntityDataTypesBedrock.INT, 16));
            this.mule.entityData().put(ActorDataIds.RESERVED_0,
                    new EntityData(0, EntityDataTypesBedrock.LONG, 1L << ActorFlags.CHESTED.getValue()));
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(ChunkTracker.class, mock(ChunkTracker.class));
            this.storage.put(EntityTracker.class, new EntityTracker(this.user) {
                @Override
                public Entity getEntityByUid(final long uniqueId) {
                    return uniqueId == Fixture.this.mule.uniqueId() ? Fixture.this.mule : null;
                }
            });
        }

        private ByteBuf equipment(final int size) {
            final ByteBuf input = Unpooled.buffer();
            input.writeByte(8);
            input.writeByte(ContainerType.HORSE.getValue());
            BedrockTypes.VAR_INT.write(input, size);
            BedrockTypes.VAR_LONG.write(input, this.mule.uniqueId());
            BedrockTypes.NETWORK_TAG.write(input, new CompoundTag());
            return input;
        }

        private ByteBuf open() {
            final ByteBuf input = Unpooled.buffer();
            input.writeByte(8);
            input.writeByte(ContainerType.HORSE.getValue());
            BedrockTypes.BLOCK_POSITION.write(input, new BlockPosition(0, 64, 0));
            BedrockTypes.VAR_LONG.write(input, this.mule.uniqueId());
            return input;
        }

        private PacketWrapper translate(final ClientboundBedrockPackets type, final ByteBuf input) throws Exception {
            final PacketWrapper packet = new PacketWrapperImpl(type, input, this.user);
            this.protocol.translate(packet);
            return packet;
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            InventoryPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
