/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Structure blocks that wait for a saved template query, keyed by structure name. */
public final class StructureTemplateQueries implements StorableObject {

    static final int MAX_PENDING_NAMES = 16;
    private final Map<String, Set<BlockPosition>> pending = new LinkedHashMap<>();

    public static StructureTemplateQueries of(final UserConnection user) {
        StructureTemplateQueries queries = user.get(StructureTemplateQueries.class);
        if (queries == null) {
            queries = new StructureTemplateQueries();
            user.put(queries);
        }
        return queries;
    }

    public void add(final String name, final BlockPosition position) {
        if (!this.pending.containsKey(name) && this.pending.size() >= MAX_PENDING_NAMES) {
            this.pending.remove(this.pending.keySet().iterator().next());
        }
        this.pending.computeIfAbsent(name, key -> new LinkedHashSet<>()).add(position);
    }

    public List<BlockPosition> complete(final String name) {
        final Set<BlockPosition> positions = this.pending.remove(name);
        return positions != null ? new ArrayList<>(positions) : List.of();
    }

}
