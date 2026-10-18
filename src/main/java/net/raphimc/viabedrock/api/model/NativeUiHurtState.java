/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.SharedTypes_Legacy_ActorDamageCause;

/** Player-owned pending check and update counter, independent of the current screen's lifetime. */
public final class NativeUiHurtState {

    private boolean pending;
    private int counter;

    public void accept(final NativeUiHurtEvent event) {
        final var cause = SharedTypes_Legacy_ActorDamageCause.getByValue(event.cause());
        final boolean triggersCheck = switch (cause) {
            case EntityAttack, Projectile, EntityExplosion, Magic, SonicBoom, MaceSmash -> true;
            case null, default -> false;
        };
        if (triggersCheck) {
            this.pending = true;
        }
    }

    /** Consume the pending check, then decrement a positive counter during this player update. */
    public boolean tick(final boolean closeOnPlayerHurt) {
        boolean close = false;
        if (this.pending) {
            if (this.counter < 1) {
                close = closeOnPlayerHurt;
                this.counter = 100;
            }
            this.pending = false;
        }
        if (this.counter > 0) {
            this.counter--;
        }
        return close;
    }

    public void clear() {
        this.pending = false;
        this.counter = 0;
    }

}
