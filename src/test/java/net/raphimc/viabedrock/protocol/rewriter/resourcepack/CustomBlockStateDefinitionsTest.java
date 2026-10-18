/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.ReservedJavaBlocks;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CustomBlockStateDefinitionsTest {

    @Test
    void partitionsEveryWireStateWithoutChangingVanillaPiecesOrRotations() {
        final Map<BlockState, Integer> states = wireStates();
        final Map<Integer, String> assignments = new LinkedHashMap<>();
        states.values().stream().filter(id -> id * 37 % 1296 < 441)
                .forEach(id -> assignments.put(id, "viabedrock:block/custom/slot_" + id));
        assertEquals(441, assignments.size());
        final JsonObject definition = CustomBlockStateDefinitions.create(states, assignments).get("redstone_wire");
        for (Map.Entry<BlockState, Integer> state : states.entrySet()) {
            final String custom = assignments.get(state.getValue());
            final List<AppliedModel> expected = custom == null ? vanillaModels(state.getKey()) : List.of(new AppliedModel(custom, 0));
            assertEquals(sorted(expected), sorted(models(definition, state.getKey())), state.getKey().toBlockStateString());
        }
    }

    @Test
    void handlesNoAssignmentsAndFullyAssignedWireWithoutAddingVanillaLayers() {
        final Map<BlockState, Integer> states = wireStates();
        assertTrue(CustomBlockStateDefinitions.create(states, Map.of()).isEmpty());
        final Map<Integer, String> assignments = new LinkedHashMap<>();
        states.values().forEach(id -> assignments.put(id, "viabedrock:block/custom/slot_" + id));
        final JsonObject definition = CustomBlockStateDefinitions.create(states, assignments).get("redstone_wire");
        assertEquals(1296, definition.getAsJsonArray("multipart").size());
        states.forEach((state, id) -> assertEquals(List.of(new AppliedModel(assignments.get(id), 0)), models(definition, state)));
    }

    @Test
    void compactsAndDeterministicallySelectsAnExactStateSubset() {
        final List<BlockState> states = new ArrayList<>(wireStates().keySet());
        final JsonObject complete = CustomBlockStateDefinitions.condition(states);
        assertEquals(5, propertyPredicates(complete));
        assertFalse(matches(complete, states.get(0).withProperty("power", "16")));
        assertFalse(matches(complete, states.get(0).withProperty("north", "invalid")));
        final List<BlockState> selected = states.stream().filter(state -> Integer.parseInt(state.properties().get("power")) % 3 == 0
                && !state.properties().get("east").equals("none")).toList();
        final JsonObject condition = CustomBlockStateDefinitions.condition(selected);
        for (BlockState state : states) {
            assertTrue(matches(complete, state));
            assertEquals(selected.contains(state), matches(condition, state));
        }
        final List<BlockState> reversed = new ArrayList<>(selected);
        Collections.reverse(reversed);
        assertSameStructureAndOrder(condition, CustomBlockStateDefinitions.condition(reversed));
        assertEquals(5, propertyPredicates(condition));
        assertNull(CustomBlockStateDefinitions.condition(List.of()));
    }

    @Test
    void reservedCarrierBlocksListEveryStateWithTheEmptyModelForUnusedOnes() throws Exception {
        final Map<BlockState, Integer> states = new LinkedHashMap<>();
        for (int slot = 0; slot < 4; slot++) {
            states.put(new BlockState("test", "carrier", Map.of("slot", Integer.toString(slot))), 40000 + slot);
        }
        final BlockState stone = new BlockState("stone", Map.of());
        states.put(stone, 1);
        final var field = BedrockMappingData.class.getDeclaredField("reservedJavaBlocks");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        try {
            field.set(BedrockProtocol.MAPPINGS, new ReservedJavaBlocks(Map.of("test:carrier", 2000), states, "test:block/empty"));
            assertTrue(CustomBlockStateDefinitions.carrier(states.keySet().iterator().next()));
            assertFalse(CustomBlockStateDefinitions.carrier(stone));
            // A pack only replaces a reserved block's definition once one of its states shows a custom block.
            assertTrue(CustomBlockStateDefinitions.create(states, Map.of()).isEmpty());
            final Map<String, JsonObject> definitions = CustomBlockStateDefinitions.create(states, Map.of(40002, "viabedrock:block/custom/slot_40002"));
            assertEquals(List.of("test:carrier"), List.copyOf(definitions.keySet()));
            final JsonObject variants = definitions.get("test:carrier").getAsJsonObject("variants");
            assertEquals(4, variants.size());
            for (int slot = 0; slot < 4; slot++) {
                final String expected = slot == 2 ? "viabedrock:block/custom/slot_40002" : "test:block/empty";
                assertEquals(new AppliedModel(expected, 0), applied(variants.getAsJsonObject("slot=" + slot)));
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void waterloggedReservedStatesShowTheirDryCustomBlockWithoutBecomingCarriers() throws Exception {
        final Map<BlockState, Integer> states = new LinkedHashMap<>();
        for (int slot = 0; slot < 2; slot++) {
            for (final String water : List.of("false", "true")) {
                states.put(new BlockState("test", "carrier", Map.of("slot", Integer.toString(slot), "waterlogged", water)), 40000 + slot * 2 + (water.equals("true") ? 1 : 0));
            }
        }
        final var field = BedrockMappingData.class.getDeclaredField("reservedJavaBlocks");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        try {
            field.set(BedrockProtocol.MAPPINGS, new ReservedJavaBlocks(Map.of("test:carrier", 2000), states, "test:block/empty"));
            states.keySet().forEach(state -> assertEquals(state.hasProperty("waterlogged", "false"), CustomBlockStateDefinitions.carrier(state)));
            final JsonObject variants = CustomBlockStateDefinitions.create(states, Map.of(40002, "viabedrock:block/custom/slot_40002"))
                    .get("test:carrier").getAsJsonObject("variants");
            assertEquals(4, variants.size());
            for (final BlockState state : states.keySet()) {
                final var selected = variants.entrySet().stream().filter(entry -> matchesVariant(entry.getKey(), state)).toList();
                assertEquals(1, selected.size());
                final String expected = state.hasProperty("slot", "1") ? "viabedrock:block/custom/slot_40002" : "test:block/empty";
                assertEquals(new AppliedModel(expected, 0), applied(selected.get(0).getValue().getAsJsonObject()));
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void leavesOrdinaryNotesAndOtherBlocksUnassigned() {
        final BlockState ordinary = new BlockState("note_block", Map.of("instrument", "harp", "note", "0", "powered", "false"));
        final BlockState custom = ordinary.withProperty("note", "1");
        final BlockState stone = new BlockState("stone", Map.of());
        final JsonObject variants = CustomBlockStateDefinitions.create(Map.of(ordinary, 1, custom, 2, stone, 3), Map.of(2, "viabedrock:block/custom/slot_2"))
                .get("note_block").getAsJsonObject("variants");
        assertEquals(2, variants.size());
        for (BlockState state : List.of(ordinary, custom)) {
            final var selector = variants.entrySet().stream().filter(entry -> matchesVariant(entry.getKey(), state)).toList();
            assertEquals(1, selector.size());
            final String expected = state.equals(custom) ? "viabedrock:block/custom/slot_2" : "minecraft:block/note_block";
            assertEquals(new AppliedModel(expected, 0), applied(selector.get(0).getValue().getAsJsonObject()));
        }
        assertTrue(CustomBlockStateDefinitions.carrier(ordinary));
        assertTrue(CustomBlockStateDefinitions.carrier(wireStates().keySet().iterator().next()));
        assertFalse(CustomBlockStateDefinitions.carrier(stone));
    }

    @Test
    void reservesOnlyPoweredDoorsAndPreservesEveryUnassignedDoorVariant() {
        final Map<BlockState, Integer> states = new LinkedHashMap<>();
        for (String facing : List.of("east", "south", "west", "north")) {
            for (String half : List.of("lower", "upper")) {
                for (String hinge : List.of("left", "right")) {
                    for (String open : List.of("false", "true")) {
                        for (String powered : List.of("false", "true")) {
                            states.put(new BlockState("oak_door", Map.of("facing", facing, "half", half,
                                    "hinge", hinge, "open", open, "powered", powered)), states.size());
                        }
                    }
                }
            }
        }
        final Map<Integer, String> assignments = new LinkedHashMap<>();
        states.forEach((state, id) -> {
            assertEquals(state.hasProperty("powered", "true"), CustomBlockStateDefinitions.carrier(state));
            if (state.hasProperty("powered", "true") && id % 5 == 0) {
                assignments.put(id, "test:custom/" + id);
            }
        });
        assertTrue(CustomBlockStateDefinitions.create(states, Map.of()).isEmpty());
        final var variants = CustomBlockStateDefinitions.create(states, assignments).get("oak_door").getAsJsonObject("variants");
        assertEquals(states.size(), variants.size());
        states.forEach((state, id) -> {
            final var selected = variants.entrySet().stream().filter(entry -> matchesVariant(entry.getKey(), state)).toList();
            assertEquals(1, selected.size());
            final AppliedModel actual = applied(selected.getFirst().getValue().getAsJsonObject());
            if (assignments.containsKey(id)) {
                assertEquals(new AppliedModel(assignments.get(id), 0), actual);
            } else {
                final int facing = List.of("east", "south", "west", "north").indexOf(state.properties().get("facing")) * 90;
                final boolean open = state.hasProperty("open", "true");
                final boolean right = state.hasProperty("hinge", "right");
                assertEquals(Math.floorMod(facing + (open ? right ? -90 : 90 : 0), 360), actual.rotation());
                assertEquals("minecraft:block/oak_door_" + (state.hasProperty("half", "upper") ? "top" : "bottom")
                        + (right ? "_right" : "_left") + (open ? "_open" : ""), actual.name());
            }
        });
    }

    @Test
    void isolatesCustomMushroomStatesFromAllSixVanillaFaceLayers() {
        for (String name : List.of("mushroom_stem", "red_mushroom_block", "brown_mushroom_block")) {
            final Map<BlockState, Integer> states = new LinkedHashMap<>();
            final var directions = List.of("north", "east", "south", "west", "up", "down");
            for (int mask = 0; mask < 64; mask++) {
                final Map<String, String> faces = new LinkedHashMap<>();
                for (int index = 0; index < directions.size(); index++) {
                    faces.put(directions.get(index), Boolean.toString((mask & 1 << index) != 0));
                }
                states.put(new BlockState(name, faces), mask);
            }
            final var definition = CustomBlockStateDefinitions.create(states, Map.of(17, "test:custom")).get(name);
            states.forEach((state, id) -> {
                assertTrue(CustomBlockStateDefinitions.carrier(state));
                final var selected = models(definition, state);
                if (id == 17) {
                    assertEquals(List.of(new AppliedModel("test:custom", 0)), selected);
                } else {
                    assertEquals(6, selected.size());
                    assertEquals(Integer.bitCount(id), selected.stream().filter(model -> model.name().equals("minecraft:block/" + name)).count());
                }
            });
        }
    }

    private static Map<BlockState, Integer> wireStates() {
        final Map<BlockState, Integer> states = new LinkedHashMap<>();
        for (String north : List.of("none", "side", "up")) {
            for (String east : List.of("none", "side", "up")) {
                for (String south : List.of("none", "side", "up")) {
                    for (String west : List.of("none", "side", "up")) {
                        for (int power = 0; power < 16; power++) {
                            states.put(new BlockState("redstone_wire", Map.of("north", north, "east", east, "south", south, "west", west, "power", Integer.toString(power))), states.size());
                        }
                    }
                }
            }
        }
        return states;
    }

    private static List<AppliedModel> vanillaModels(final BlockState state) {
        final var properties = state.properties();
        final boolean north = !properties.get("north").equals("none");
        final boolean east = !properties.get("east").equals("none");
        final boolean south = !properties.get("south").equals("none");
        final boolean west = !properties.get("west").equals("none");
        final List<AppliedModel> result = new ArrayList<>();
        if (!(north || east || south || west) || (north || south) && (east || west)) {
            result.add(new AppliedModel("minecraft:block/redstone_dust_dot", 0));
        }
        if (north) {
            result.add(new AppliedModel("minecraft:block/redstone_dust_side0", 0));
        }
        if (south) {
            result.add(new AppliedModel("minecraft:block/redstone_dust_side_alt0", 0));
        }
        if (east) {
            result.add(new AppliedModel("minecraft:block/redstone_dust_side_alt1", 270));
        }
        if (west) {
            result.add(new AppliedModel("minecraft:block/redstone_dust_side1", 270));
        }
        final List<String> directions = List.of("north", "east", "south", "west");
        for (int direction = 0; direction < directions.size(); direction++) {
            if (properties.get(directions.get(direction)).equals("up")) {
                result.add(new AppliedModel("minecraft:block/redstone_dust_up", direction * 90));
            }
        }
        return result;
    }

    private static List<AppliedModel> models(final JsonObject definition, final BlockState state) {
        final List<AppliedModel> result = new ArrayList<>();
        for (JsonElement value : definition.getAsJsonArray("multipart")) {
            final JsonObject part = value.getAsJsonObject();
            if (matches(part.getAsJsonObject("when"), state)) {
                result.add(applied(part.getAsJsonObject("apply")));
            }
        }
        return result;
    }

    private static AppliedModel applied(final JsonObject model) {
        return new AppliedModel(model.get("model").getAsString(), model.has("y") ? model.get("y").getAsInt() : 0);
    }

    private static List<AppliedModel> sorted(final List<AppliedModel> models) {
        return models.stream().sorted(Comparator.comparing(AppliedModel::name).thenComparingInt(AppliedModel::rotation)).toList();
    }

    private static boolean matches(final JsonObject condition, final BlockState state) {
        for (var entry : condition.entrySet()) {
            if (entry.getKey().equals("AND") || entry.getKey().equals("OR")) {
                boolean matched = entry.getKey().equals("AND");
                for (JsonElement child : entry.getValue().getAsJsonArray()) {
                    if (entry.getKey().equals("AND")) {
                        matched &= matches(child.getAsJsonObject(), state);
                    } else {
                        matched |= matches(child.getAsJsonObject(), state);
                    }
                }
                if (!matched) {
                    return false;
                }
            } else if (!List.of(entry.getValue().getAsString().split("\\|", -1)).contains(state.properties().get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesVariant(final String selector, final BlockState state) {
        for (String property : selector.split(",")) {
            final String[] pair = property.split("=", 2);
            if (!pair[1].equals(state.properties().get(pair[0]))) {
                return false;
            }
        }
        return true;
    }

    private static int propertyPredicates(final JsonObject condition) {
        int count = 0;
        for (var entry : condition.entrySet()) {
            if (entry.getValue().isJsonArray()) {
                for (JsonElement child : entry.getValue().getAsJsonArray()) {
                    count += propertyPredicates(child.getAsJsonObject());
                }
            } else {
                count++;
            }
        }
        return count;
    }

    private static void assertSameStructureAndOrder(final JsonObject first, final JsonObject second) {
        assertEquals(first, second);
        assertEquals(new ArrayList<>(first.keySet()), new ArrayList<>(second.keySet()));
        for (String key : first.keySet()) {
            if (first.get(key).isJsonArray()) {
                final var left = first.getAsJsonArray(key);
                final var right = second.getAsJsonArray(key);
                for (int i = 0; i < left.size(); i++) {
                    assertSameStructureAndOrder(left.get(i).getAsJsonObject(), right.get(i).getAsJsonObject());
                }
            }
        }
    }

    private record AppliedModel(String name, int rotation) {
    }

}
