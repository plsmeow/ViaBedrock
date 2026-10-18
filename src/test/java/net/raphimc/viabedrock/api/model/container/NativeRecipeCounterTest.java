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
    void selectionPrefersMoreAvailableCraftsThenPartialIngredientsAndKeepsTiesInOwnerOrder() {
        final var sources = List.of(new NativeRecipeCounter.Source(ContainerEnumName.HotbarContainer,
                List.of(new BedrockItem(1, (short) 0, (byte) 6))));
        final var twoPositions = new NativeRecipeCounter.Candidate(0, false, recipe(2, false));
        final var onePosition = new NativeRecipeCounter.Candidate(0, false, recipe(1, false));
        assertEquals(1, NativeRecipeCounter.select(List.of(twoPositions, onePosition), false, sources, BedrockItem::identifier));
        assertEquals(0, NativeRecipeCounter.select(List.of(onePosition, onePosition), false, sources, BedrockItem::identifier));
        final var unavailable = new NativeRecipeCounter.Candidate(0, false, new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return 2;
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return false;
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return index == 0;
            }

        });
        final var none = new NativeRecipeCounter.Candidate(0, false, new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return 1;
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return false;
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return false;
            }

        });
        assertEquals(1, NativeRecipeCounter.select(List.of(none, unavailable), false, sources, BedrockItem::identifier));
        final var large = new NativeRecipeCounter.Candidate(0, true, recipe(1, false));
        assertEquals(0, NativeRecipeCounter.select(List.of(unavailable, large), false, sources, BedrockItem::identifier));
        assertEquals(1, NativeRecipeCounter.select(List.of(unavailable, large), true, sources, BedrockItem::identifier));
        assertEquals(6, sources.getFirst().items().getFirst().amount());
    }

    @Test
    void selectionSkipsPlaceholderRecipesWithoutNonemptyIngredients() {
        final var placeholder = new NativeRecipeCounter.Candidate(0, false, recipe(2, true));
        final var valid = new NativeRecipeCounter.Candidate(0, false, recipe(1, false));
        assertEquals(1, NativeRecipeCounter.select(List.of(placeholder, valid), false, List.of(), BedrockItem::identifier));
        assertEquals(-1, NativeRecipeCounter.select(List.of(placeholder), false, List.of(), BedrockItem::identifier));
    }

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

    @Test
    void candidatePrioritySpendsSharedDescriptorsBeforeLaterOutputRecipes() {
        final var sources = List.of(new NativeRecipeCounter.Source(ContainerEnumName.HotbarContainer,
                List.of(new BedrockItem(1, (short) 0, (byte) 5), new BedrockItem(2, (short) 0, (byte) 3))));
        final var any = new NativeRecipeCounter.Candidate(10, false, recipe(1, false));
        final var specific = new NativeRecipeCounter.Candidate(0, false, new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return 1;
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return false;
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return item.identifier() == 1;
            }
        });
        final var quantity = NativeRecipeCounter.quantity(List.of(
                new NativeRecipeCounter.Production(any, 1), new NativeRecipeCounter.Production(specific, 4)), sources, BedrockItem::identifier);
        assertEquals(new NativeRecipeCounter.Quantity(23, 8), quantity);
        assertEquals(5, sources.getFirst().items().getFirst().amount());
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
