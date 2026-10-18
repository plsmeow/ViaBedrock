/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import net.raphimc.viabedrock.api.model.entity.MobEntity;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EntityTrackerMultipartTest {

    @Test
    void enderDragonPartIdsResolveToTheDragonAndStayFreeForOtherEntities() {
        final var user = mock(UserConnection.class);
        when(user.get(any())).thenAnswer(call -> mock((Class<?>) call.getArgument(0)));
        when(user.getProtocolInfo()).thenReturn(mock(ProtocolInfo.class));
        final var tracker = new EntityTracker(user);
        when(user.get(EntityTracker.class)).thenReturn(tracker);
        final var dragon = tracker.addEntity(new MobEntity(user, 10, 2, "minecraft:ender_dragon",
                tracker.getNextJavaEntityId(), UUID.randomUUID(), EntityTypes26_3.ENDER_DRAGON));
        final var pig = tracker.addEntity(new MobEntity(user, 11, 3, "minecraft:pig",
                tracker.getNextJavaEntityId(), UUID.randomUUID(), EntityTypes26_3.PIG));

        assertEquals(dragon.javaId() + 9, pig.javaId());
        for (int part = 1; part <= 8; part++) {
            assertSame(dragon, tracker.getEntityByJid(dragon.javaId() + part));
        }
        assertSame(pig, tracker.getEntityByJid(pig.javaId()));

        tracker.removeEntity(dragon);
        assertNull(tracker.getEntityByJid(dragon.javaId() + 1));
        assertSame(pig, tracker.getEntityByJid(pig.javaId()));
    }

}
