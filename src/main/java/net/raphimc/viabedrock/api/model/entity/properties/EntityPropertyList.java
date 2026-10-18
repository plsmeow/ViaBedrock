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
package net.raphimc.viabedrock.api.model.entity.properties;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.libs.fastutil.ints.Int2IntMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectMap;
import net.raphimc.viabedrock.protocol.model.EntityProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.HashMap;
import java.util.Map;

public record EntityPropertyList(List<EntityProperty> properties) {

    public EntityPropertyList {
        properties = List.copyOf(properties);
    }

    public static Optional<EntityPropertyList> fromTag(final CompoundTag tag) {
        final ListTag<CompoundTag> definitions = tag.getListTag("properties", CompoundTag.class);
        if (definitions == null) {
            return Optional.empty();
        }

        final List<EntityProperty> properties = new ArrayList<>(definitions.size());
        for (CompoundTag definition : definitions) {
            final String name = definition.getString("name");
            if (name == null || name.isBlank() || !definition.contains("type")) {
                return Optional.empty();
            }
            switch (definition.getInt("type")) {
                case 0 -> properties.add(new EntityProperty.IntProperty(name, definition.getInt("min"), definition.getInt("max")));
                case 1 -> properties.add(new EntityProperty.FloatProperty(name, definition.getFloat("min"), definition.getFloat("max")));
                case 2 -> properties.add(new EntityProperty.BooleanProperty(name));
                case 3 -> {
                    final ListTag<StringTag> values = definition.getListTag("enum", StringTag.class);
                    if (values == null || values.isEmpty()) {
                        return Optional.empty();
                    }
                    properties.add(new EntityProperty.EnumProperty(name, values.stream().map(StringTag::getValue).toList()));
                }
                default -> {
                    return Optional.empty();
                }
            }
        }
        return Optional.of(new EntityPropertyList(properties));
    }

    public List<IntValue> resolveInts(final Int2IntMap values) {
        final List<IntValue> resolved = new ArrayList<>(values.size());
        for (Int2IntMap.Entry entry : values.int2IntEntrySet()) {
            final int index = entry.getIntKey();
            if (index >= 0 && index < this.properties.size() && !(this.properties.get(index) instanceof EntityProperty.FloatProperty)) {
                resolved.add(new IntValue(this.properties.get(index), entry.getIntValue()));
            }
        }
        return resolved;
    }

    public List<FloatValue> resolveFloats(final Int2ObjectMap<Float> values) {
        final List<FloatValue> resolved = new ArrayList<>(values.size());
        for (Int2ObjectMap.Entry<Float> entry : values.int2ObjectEntrySet()) {
            final int index = entry.getIntKey();
            if (index >= 0 && index < this.properties.size() && this.properties.get(index) instanceof EntityProperty.FloatProperty property) {
                resolved.add(new FloatValue(property, entry.getValue()));
            }
        }
        return resolved;
    }

    public Map<String, Object> resolveValues(final EntityProperties values) {
        final Map<String, Object> resolved = new HashMap<>();
        for (IntValue entry : this.resolveInts(values.intProperties())) {
            if (entry.property() instanceof EntityProperty.BooleanProperty property) {
                resolved.put(property.identifier(), entry.value() != 0);
            } else if (entry.property() instanceof EntityProperty.IntProperty property) {
                resolved.put(property.identifier(), entry.value());
            } else if (entry.property() instanceof EntityProperty.EnumProperty property) {
                if (entry.value() >= 0 && entry.value() < property.possibleValues().size()) {
                    resolved.put(property.identifier(), property.possibleValues().get(entry.value()));
                }
            }
        }
        for (FloatValue entry : this.resolveFloats(values.floatProperties())) {
            if (Float.isFinite(entry.value())) {
                resolved.put(entry.property().identifier(), entry.value());
            }
        }
        return Map.copyOf(resolved);
    }

    public record IntValue(EntityProperty property, int value) {
    }

    public record FloatValue(EntityProperty.FloatProperty property, float value) {
    }

}
