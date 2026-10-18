/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NativeRecipeCounterTest {

    @Test
    void sharesOneDescriptorAcrossIngredientsAndRetainsTheFinalPartialRound() {
        final var recipe = recipe(3, false);
        final var item = new BedrockItem(1, (short) 0, (byte) 8);
        final var source = new NativeRecipeCounter.Source(ContainerEnumName.HotbarContainer, List.of(item));
        final var result = NativeRecipeCounter.count(recipe, List.of(source), ignored -> 1);
        assertEquals(2, result.count());
        assertEquals(List.of(3, 3, 2), result.rounds().get(0).stream().map(NativeRecipeCounter.IngredientCount::amount).toList());
        assertEquals(List.of(1, 1, 0), result.rounds().get(1).stream().map(NativeRecipeCounter.IngredientCount::amount).toList());
        assertEquals(List.of(new NativeRecipeCounter.Location(ContainerEnumName.HotbarContainer, 0)), result.rounds().get(0).get(2).sources());
        assertEquals(List.of(), result.rounds().get(1).get(2).sources());
    }

    @Test
    void snapshotsStackValuesAndDoesNotRequireNetworkIds() {
        final var item = new BedrockItem(1, (short) 0, (byte) 4);
        final var source = new NativeRecipeCounter.Source(ContainerEnumName.InventoryContainer, List.of(item));
        item.setAmount(0);
        source.items().getFirst().setAmount(0);
        assertEquals(4, NativeRecipeCounter.count(recipe(1, false), List.of(source), ignored -> 1).count());
    }

    @Test
    void requiresConcreteAdmissionOfAtLeastOneNonemptyIngredient() {
        assertThrows(IllegalArgumentException.class, () -> NativeRecipeCounter.count(recipe(0, true), List.of(), ignored -> 0));
        assertThrows(IllegalArgumentException.class, () -> NativeRecipeCounter.count(recipe(2, true), List.of(), ignored -> 0));
    }

    private static NativeRecipeCounter.Recipe recipe(final int count, final boolean empty) {
        return new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return count;
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return empty;
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return true;
            }
        };
    }

}
