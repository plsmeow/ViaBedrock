/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.java.EntityEvent;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ArmadilloEntityTest {

    @BeforeAll
    static void initializeTypes() throws ClassNotFoundException {
        // Bootstrap item component keys before the versioned codecs, matching ViaVersion.
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void publishesScaredStateAfterRollingAndPeeksOncePerTransition() throws Exception {
        final var fields = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        fields.setAccessible(true);
        final Object previous = fields.get(BedrockProtocol.MAPPINGS);
        final UserConnection user = mock(UserConnection.class);
        final PacketWrapper packet = mock(PacketWrapper.class);
        final ArmadilloEntity armadillo = new ArmadilloEntity(user, 1, 1, "minecraft:armadillo", 2, UUID.randomUUID());
        final List<EntityData> data = new ArrayList<>();
        fields.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.ARMADILLO, List.of(EntityDataFields.ARMADILLO_STATE)));
        try (var packets = mockStatic(PacketWrapper.class);
             var events = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, user)).thenReturn(packet);
            armadillo.translateState("unrolled", data);
            assertEquals(Integer.valueOf(0), data.removeFirst().getValue());
            armadillo.translateState("rolled_up", data);
            assertEquals(Integer.valueOf(1), data.removeFirst().getValue());
            for (int tick = 0; tick < 9; tick++) {
                armadillo.tick();
            }
            verifyNoInteractions(packet);
            armadillo.tick();
            verify(packet).write(eq(VersionedTypes.V26_3.entityDataList), argThat(metadata ->
                    metadata != null && metadata.size() == 1
                            && metadata.getFirst().id() == 0
                            && metadata.getFirst().dataType() == VersionedTypes.V26_3.entityDataTypes().armadilloState
                            && Integer.valueOf(2).equals(metadata.getFirst().getValue())));
            armadillo.translateState("rolled_up_peeking", data);
            armadillo.tick();
            armadillo.translateState("rolled_up_peeking", data);
            armadillo.tick();
            assertTrue(data.isEmpty());
            events.verify(() -> PacketFactory.sendJavaEntityEvent(user, armadillo, EntityEvent.ARMADILLO_PEEK), times(1));
            armadillo.translateState("rolled_up_unrolling", data);
            assertEquals(Integer.valueOf(3), data.removeFirst().getValue());
        } finally {
            fields.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

}
