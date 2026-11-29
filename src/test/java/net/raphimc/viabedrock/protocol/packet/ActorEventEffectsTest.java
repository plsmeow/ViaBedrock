/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ActorEventEffectsTest {

    @Test
    void fleeingSquidsUseTheirOwnInkAndSquirtSound() {
        assertEquals(new EntityPackets.SquidInk("minecraft:squid_ink", "squid.ink_squirt", 20),
                EntityPackets.squidInk(EntityTypes26_3.SQUID, false));
        assertEquals(new EntityPackets.SquidInk("minecraft:glow_squid_ink", "glow_squid.ink_squirt", 13),
                EntityPackets.squidInk(EntityTypes26_3.GLOW_SQUID, true));
    }

    @Test
    void fleeingEventIsIgnoredForOtherActors() {
        // Only the native Squid and GlowSquid classes override the fleeing event.
        assertNull(EntityPackets.squidInk(EntityTypes26_3.COD, false));
    }

    @Test
    void dragonBreathFansRingsOfSixFromTheHeadAndTurnsEachRing() {
        final AtomicInteger ring = new AtomicInteger();
        // One Gaussian sample per ring, added to all three axes at half scale.
        final List<EntityPackets.DirectedParticle> particles = EntityPackets.dragonBreath(new Position3f(0F, -0.6F, 0.8F),
                new Position3f(10F, 70F, -5F), () -> ring.getAndIncrement() * 2D);

        assertEquals(48, particles.size());
        assertEquals(new Position3f(10F, 70F, -5F), particles.get(0).position());
        assertEquals(new Position3f(11F, 71F, -4F), particles.get(6).position());
        assertSame(particles.get(6).position(), particles.get(11).position());
        // The first particle of a ring only falls; later ones fan out 45 degrees to the right of the view.
        assertVelocity(0F, 0.36F, 0F, particles.get(0));
        assertVelocity(-0.045255F, 0.36F, 0.045255F, particles.get(1));
        assertVelocity(-0.22627F, 0.36F, 0.22627F, particles.get(5));
        // The next ring turns the direction by about 11.25 degrees.
        assertVelocity(-0.035556F, 0.36F, 0.053214F, particles.get(7));
    }

    private static void assertVelocity(final float x, final float y, final float z, final EntityPackets.DirectedParticle particle) {
        assertEquals(x, particle.velocity().x(), 1.0E-5F);
        assertEquals(y, particle.velocity().y(), 1.0E-5F);
        assertEquals(z, particle.velocity().z(), 1.0E-5F);
    }

}
