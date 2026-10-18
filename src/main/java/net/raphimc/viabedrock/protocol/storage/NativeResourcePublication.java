/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;

/** The advertised converted stack, and whether its native resource payload was already requested for this client. */
public final class NativeResourcePublication implements StorableObject {

    private final ResourcePackStorage storage;
    private boolean requested;

    public NativeResourcePublication(final ResourcePackStorage storage) {
        this.storage = storage;
    }

    public ResourcePackStorage storage() {
        return this.storage;
    }

    /** Returns true only for the first request, so the payload pack is pushed at most once per stack. */
    public boolean request() {
        if (this.requested) {
            return false;
        }
        this.requested = true;
        return true;
    }

}
