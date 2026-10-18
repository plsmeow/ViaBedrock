/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;

import java.util.UUID;
import java.util.function.Consumer;

/** Tracks acknowledgement of the supplemental block-model pack during configuration. */
public final class CustomBlockPackStorage implements StorableObject {

    private final Consumer<Boolean> completion;
    private UUID packId;
    private boolean completed;

    public CustomBlockPackStorage(final Consumer<Boolean> completion) {
        this.completion = completion;
    }

    public void expect(final UUID id) {
        this.packId = id;
    }

    public boolean complete(final UUID id, final boolean loaded) {
        if (this.completed || this.packId == null || !this.packId.equals(id)) {
            return false;
        }
        this.completed = true;
        this.completion.accept(loaded);
        return true;
    }

}
