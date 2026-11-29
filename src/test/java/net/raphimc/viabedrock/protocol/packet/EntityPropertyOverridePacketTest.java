/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.libs.fastutil.ints.Int2IntOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import net.raphimc.viabedrock.api.model.entity.properties.EntityProperty;
import net.raphimc.viabedrock.api.model.entity.properties.EntityPropertyList;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.UpdateType;
import net.raphimc.viabedrock.protocol.model.EntityProperties;
import net.raphimc.viabedrock.protocol.storage.EntityPropertyTracker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class EntityPropertyOverridePacketTest {

    private static final long ACTOR = -7L;
    private static final EntityPropertyList DEFINITIONS = new EntityPropertyList(List.of(
            new EntityProperty.EnumProperty("example:color", List.of("red", "blue", "green")),
            new EntityProperty.FloatProperty("example:size", 0, 4),
            new EntityProperty.IntProperty("example:level", 0, 10)
    ));
    private static final EntityProperties SYNCED = values(Map.of(0, 0, 2, 3), Map.of(1, 1F));

    @Test
    void overridesReplaceSyncedValuesOnlyForThatActor() {
        final EntityPropertyTracker tracker = new EntityPropertyTracker(null);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 0, UpdateType.SetIntOverride, 2);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 1, UpdateType.SetFloatOverride, 2.5F);

        assertEquals(Map.of("example:color", "green", "example:size", 2.5F, "example:level", 3), resolve(tracker, ACTOR, SYNCED));
        assertEquals(Map.of("example:color", "red", "example:size", 1F, "example:level", 3), resolve(tracker, ACTOR + 1, SYNCED));
    }

    @Test
    void overridesApplyOnlyToPropertiesInTheSync() {
        final EntityPropertyTracker tracker = new EntityPropertyTracker(null);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 2, UpdateType.SetIntOverride, 9);

        assertEquals(Map.of("example:color", "red"), resolve(tracker, ACTOR, values(Map.of(0, 0), Map.of())));
        assertEquals(Map.of("example:level", 9), resolve(tracker, ACTOR, values(Map.of(2, 1), Map.of())));
    }

    @Test
    void overrideOfTheOtherValueKindKeepsTheSyncedValue() {
        final EntityPropertyTracker tracker = new EntityPropertyTracker(null);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 0, UpdateType.SetFloatOverride, 1F);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 1, UpdateType.SetIntOverride, 3);

        assertEquals(Map.of("example:color", "red", "example:size", 1F, "example:level", 3), resolve(tracker, ACTOR, SYNCED));
    }

    @Test
    void removeAndClearRestoreSyncedValues() {
        final EntityPropertyTracker tracker = new EntityPropertyTracker(null);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 0, UpdateType.SetIntOverride, 1);
        EntityPackets.applyPropertyOverride(tracker, ACTOR, 2, UpdateType.SetIntOverride, 7);

        EntityPackets.applyPropertyOverride(tracker, ACTOR, 0, UpdateType.RemoveOverride, null);
        assertEquals(Map.of("example:color", "red", "example:size", 1F, "example:level", 7), resolve(tracker, ACTOR, SYNCED));

        EntityPackets.applyPropertyOverride(tracker, ACTOR, 0, UpdateType.ClearOverrides, null);
        assertEquals(Map.of("example:color", "red", "example:size", 1F, "example:level", 3), resolve(tracker, ACTOR, SYNCED));
    }

    @Test
    void nonFiniteFloatOverrideIsRejected() {
        final EntityPropertyTracker tracker = new EntityPropertyTracker(null);
        assertFalse(EntityPackets.applyPropertyOverride(tracker, ACTOR, 1, UpdateType.SetFloatOverride, Float.NaN));

        assertEquals(1F, resolve(tracker, ACTOR, SYNCED).get("example:size"));
    }

    private static Map<String, Object> resolve(final EntityPropertyTracker tracker, final long actor, final EntityProperties synced) {
        return DEFINITIONS.resolveValues(tracker.applyOverrides(actor, synced));
    }

    private static EntityProperties values(final Map<Integer, Integer> integers, final Map<Integer, Float> floats) {
        return new EntityProperties(new Int2IntOpenHashMap(integers), new Int2ObjectOpenHashMap<>(floats));
    }

}
