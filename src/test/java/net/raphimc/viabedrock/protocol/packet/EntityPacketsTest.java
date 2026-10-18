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

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ActorEvent;
import net.raphimc.viabedrock.protocol.data.enums.java.EntityEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EntityPacketsTest {

    @Test
    void loveHeartsUsesTheJavaEntityType() {
        assertEquals(EntityEvent.LOVE_HEARTS, EntityPackets.javaEntityEvent(ActorEvent.LOVE_HEARTS, EntityTypes26_3.VILLAGER));
        assertEquals(EntityEvent.IN_LOVE_HEARTS, EntityPackets.javaEntityEvent(ActorEvent.LOVE_HEARTS, EntityTypes26_3.PIG));
    }

    @Test
    void eventsWithoutImplementedOutputAreDiscarded() {
        assertNull(EntityPackets.javaEntityEvent(ActorEvent.GUARDIAN_MINING_FATIGUE, EntityTypes26_3.ELDER_GUARDIAN));
        assertNull(EntityPackets.javaEntityEvent(ActorEvent.DRAGON_START_DEATH_ANIM, EntityTypes26_3.ENDER_DRAGON));
        assertNull(EntityPackets.javaEntityEvent(ActorEvent.IN_LOVE_HEARTS, EntityTypes26_3.PIG));
    }

    @Test
    void targetRocketAndCrossbowWireEventsRetainTheirSparseIds() {
        assertEquals(EntityEvent.FIREWORKS_EXPLODE,
                EntityPackets.javaEntityEvent(ActorEvent.getByValue(25), EntityTypes26_3.FIREWORK_ROCKET));
        assertEquals(ActorEvent.WITCH_HAT_MAGIC, ActorEvent.getByValue(24));
        assertEquals(ActorEvent.FINISHED_CHARGING_ITEM, ActorEvent.getByValue(74));
        assertEquals(ActorEvent.FEED, ActorEvent.getByValue(57));
        assertEquals(ActorEvent.TALISMAN_ACTIVATE, ActorEvent.getByValue(65));
    }

    @Test
    void protocol2193ActorEventIdsTranslateToJavaStatuses() {
        assertEquals(EntityEvent.EAT_GRASS,
                EntityPackets.javaEntityEvent(ActorEvent.getByValue(10), EntityTypes26_3.SHEEP));
        assertEquals(EntityEvent.POOF,
                EntityPackets.javaEntityEvent(ActorEvent.getByValue(61), EntityTypes26_3.PIG));
        assertEquals(EntityEvent.TENDRILS_SHIVER,
                EntityPackets.javaEntityEvent(ActorEvent.getByValue(77), EntityTypes26_3.PIG));
    }

}
