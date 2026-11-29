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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.libs.fastutil.ints.Int2IntMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2IntOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectMap;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.objects.Object2ObjectOpenHashMap;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.api.model.entity.properties.EntityPropertyList;
import net.raphimc.viabedrock.protocol.model.EntityProperties;

public class EntityPropertyTracker extends StoredObject {

    private final Object2ObjectOpenHashMap<String, EntityPropertyList> entities = new Object2ObjectOpenHashMap<>();
    /**
     * Per-player property overrides by actor unique ID and property index. Each value is an Integer or a Float.
     * Like the native store, an entry outlives the actor and only a clear or remove request deletes it.
     */
    private final Long2ObjectMap<Int2ObjectMap<Number>> overrides = new Long2ObjectOpenHashMap<>();

    public EntityPropertyTracker(final UserConnection user) {
        super(user);
    }

    public void addEntity(final String entityId, final EntityPropertyList properties) {
        this.entities.put(entityId, properties);
    }

    public boolean addFromTag(final Tag tag, final String fallbackType) {
        if (!(tag instanceof CompoundTag definitions)) {
            return false;
        }
        final String declaredType = definitions.getString("type");
        final String type = declaredType != null ? declaredType : fallbackType;
        if (type == null || type.isBlank()) {
            return false;
        }
        final EntityPropertyList properties = EntityPropertyList.fromTag(definitions).orElse(null);
        if (properties == null) {
            return false;
        }
        this.addEntity(Key.namespaced(type), properties);
        return true;
    }

    public EntityPropertyList getEntityProperties(final String entityId) {
        return this.entities.get(entityId);
    }

    public void setOverride(final long uniqueId, final int propertyIndex, final Number value) {
        if (!(value instanceof Integer) && !(value instanceof Float)) {
            throw new IllegalArgumentException("Property overrides hold an int or a float");
        }
        this.overrides.computeIfAbsent(uniqueId, id -> new Int2ObjectOpenHashMap<>()).put(propertyIndex, value);
    }

    public void removeOverride(final long uniqueId, final int propertyIndex) {
        final Int2ObjectMap<Number> actorOverrides = this.overrides.get(uniqueId);
        if (actorOverrides != null) {
            actorOverrides.remove(propertyIndex);
            if (actorOverrides.isEmpty()) {
                this.overrides.remove(uniqueId);
            }
        }
    }

    public void clearOverrides(final long uniqueId) {
        this.overrides.remove(uniqueId);
    }

    /**
     * Substitutes this player's overrides into synced property values. Only properties present in the sync change,
     * so a new or removed override shows when the server next syncs that property. An override of the other value
     * kind does not apply; the native client fails its variant access in that case.
     */
    public EntityProperties applyOverrides(final long uniqueId, final EntityProperties synced) {
        final Int2ObjectMap<Number> actorOverrides = this.overrides.get(uniqueId);
        if (actorOverrides == null) {
            return synced;
        }
        final Int2IntMap ints = new Int2IntOpenHashMap(synced.intProperties());
        for (Int2IntMap.Entry entry : ints.int2IntEntrySet()) {
            if (actorOverrides.get(entry.getIntKey()) instanceof Integer value) {
                entry.setValue(value.intValue());
            }
        }
        final Int2ObjectMap<Float> floats = new Int2ObjectOpenHashMap<>(synced.floatProperties());
        for (Int2ObjectMap.Entry<Float> entry : floats.int2ObjectEntrySet()) {
            if (actorOverrides.get(entry.getIntKey()) instanceof Float value) {
                entry.setValue(value);
            }
        }
        return new EntityProperties(ints, floats);
    }

}
