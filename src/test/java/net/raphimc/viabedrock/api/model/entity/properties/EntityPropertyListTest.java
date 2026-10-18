package net.raphimc.viabedrock.api.model.entity.properties;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.libs.fastutil.ints.Int2IntOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import net.raphimc.viabedrock.protocol.model.EntityProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityPropertyListTest {

    @Test
    void resolvesSparseValuesByTheirWireIndices() {
        final EntityPropertyList definitions = new EntityPropertyList(List.of(
                new EntityProperty.BooleanProperty("minecraft:first"),
                new EntityProperty.IntProperty("minecraft:unused", 0, 10),
                new EntityProperty.EnumProperty("minecraft:variant", List.of("temperate", "warm")),
                new EntityProperty.FloatProperty("minecraft:float", 0, 1)
        ));
        final Int2IntOpenHashMap integers = new Int2IntOpenHashMap();
        integers.put(2, 1);
        integers.put(0, 0);
        integers.put(7, 99);
        final Int2ObjectOpenHashMap<Float> floats = new Int2ObjectOpenHashMap<>();
        floats.put(Integer.valueOf(3), Float.valueOf(0.5F));

        final List<EntityPropertyList.IntValue> resolved = definitions.resolveInts(integers);
        assertEquals(2, resolved.size());
        assertTrue(resolved.stream().anyMatch(value -> value.property() instanceof EntityProperty.BooleanProperty && value.value() == 0));
        assertTrue(resolved.stream().anyMatch(value -> value.property() instanceof EntityProperty.EnumProperty && value.value() == 1));
        assertEquals(0.5F, definitions.resolveFloats(floats).get(0).value());
    }

    @Test
    void preservesSharedWireIndicesAcrossInterleavedTypes() {
        final CompoundTag root = new CompoundTag();
        final ListTag<CompoundTag> properties = new ListTag<>(CompoundTag.class);
        final CompoundTag booleanProperty = new CompoundTag();
        booleanProperty.put("name", new StringTag("minecraft:can_move"));
        booleanProperty.put("type", new IntTag(2));
        properties.add(booleanProperty);
        final CompoundTag floatProperty = new CompoundTag();
        floatProperty.put("name", new StringTag("minecraft:speed"));
        floatProperty.put("type", new IntTag(1));
        floatProperty.put("min", new FloatTag(0));
        floatProperty.put("max", new FloatTag(2));
        properties.add(floatProperty);
        final CompoundTag enumProperty = new CompoundTag();
        enumProperty.put("name", new StringTag("minecraft:climate_variant"));
        enumProperty.put("type", new IntTag(3));
        enumProperty.put("enum", new ListTag<>(List.of(new StringTag("temperate"), new StringTag("warm"))));
        properties.add(enumProperty);
        root.put("properties", properties);

        final EntityPropertyList definitions = EntityPropertyList.fromTag(root).orElseThrow();
        assertEquals(3, definitions.properties().size());
        assertInstanceOf(EntityProperty.FloatProperty.class, definitions.properties().get(1));
        assertInstanceOf(EntityProperty.EnumProperty.class, definitions.properties().get(2));
        final Int2IntOpenHashMap integers = new Int2IntOpenHashMap();
        integers.put(0, 1);
        integers.put(1, 99); // Wrong wire type must not resolve the float definition.
        integers.put(2, 1);
        final Int2ObjectOpenHashMap<Float> floats = new Int2ObjectOpenHashMap<>();
        floats.put(Integer.valueOf(0), Float.valueOf(99F));
        floats.put(Integer.valueOf(1), Float.valueOf(1.25F));
        floats.put(Integer.valueOf(2), Float.valueOf(99F));
        assertEquals(Map.of("minecraft:can_move", true, "minecraft:speed", 1.25F, "minecraft:climate_variant", "warm"),
                definitions.resolveValues(new EntityProperties(integers, floats)));
    }

    @Test
    void rejectsUnknownPropertyKinds() {
        final CompoundTag root = new CompoundTag();
        final CompoundTag property = new CompoundTag();
        property.put("name", new StringTag("minecraft:unknown"));
        property.put("type", new IntTag(9));
        root.put("properties", new ListTag<>(List.of(property)));

        assertTrue(EntityPropertyList.fromTag(root).isEmpty());
    }

}
