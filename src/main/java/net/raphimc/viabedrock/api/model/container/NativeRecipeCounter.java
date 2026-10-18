/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import net.raphimc.viabedrock.api.util.NativeSort;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/** Native ingredient availability rounds, independent of placement and stack request authority. */
public final class NativeRecipeCounter {

    private NativeRecipeCounter() { }

    /**
     * Recipes must have at least one nonempty ingredient. The original counter does not
     * terminate for an empty recipe; admission belongs to the concrete recipe owner.
     */
    public static Result count(final Recipe recipe, final List<Source> sources,
                               final ToIntFunction<BedrockItem> descriptorHash) {
        return count(recipe, recipe.ingredientCount(), sources, descriptorHash);
    }

    private static Result count(final Recipe recipe, final int ingredientCount, final List<Source> sources,
                                final ToIntFunction<BedrockItem> descriptorHash) {
        final Map<Integer, Group> byHash = new HashMap<>();
        final List<Group> groups = new ArrayList<>();
        for (final Source source : sources) {
            for (int slot = 0; slot < source.items.size(); slot++) {
                final BedrockItem item = source.items.get(slot);
                if (item.amount() == 0) {
                    continue;
                }
                final int hash = descriptorHash.applyAsInt(item);
                Group group = byHash.get(hash);
                if (group == null) {
                    group = new Group();
                    for (int index = 0; index < ingredientCount; index++) {
                        if (recipe.matchesIngredient(index, item)) {
                            group.ingredients.add(index);
                        }
                    }
                    byHash.put(hash, group);
                    groups.add(group);
                }
                // Even an empty match set is cached for all later stacks with this hash.
                if (!group.ingredients.isEmpty()) {
                    group.amount += item.amount();
                    group.sources.add(new Location(source.collection, slot));
                }
            }
        }
        final List<Group> ordered = NativeSort.sorted(groups, Comparator
                .comparingInt((Group group) -> group.ingredients.size())
                .thenComparing((first, second) -> Integer.compare(second.amount, first.amount)));

        int count = 0;
        final List<List<IngredientCount>> rounds = new ArrayList<>();
        while (true) {
            final int[] amounts = new int[ingredientCount];
            final Group[] choices = new Group[ingredientCount];
            final List<List<Location>> locations = new ArrayList<>(ingredientCount);
            for (int index = 0; index < ingredientCount; index++) {
                locations.add(new ArrayList<>());
            }
            for (final Group group : ordered) {
                if (group.amount <= 0) {
                    continue;
                }
                final List<Integer> open = group.ingredients.stream()
                        .filter(index -> amounts[index] == 0).toList();
                if (open.isEmpty()) {
                    continue;
                }
                final int quotient = group.amount / open.size();
                int remainder = group.amount % open.size();
                for (final int index : open) {
                    final int assigned = quotient + (remainder > 0 ? 1 : 0);
                    if (remainder > 0) {
                        remainder--;
                    }
                    choices[index] = group;
                    amounts[index] += assigned;
                    if (assigned != 0) {
                        locations.get(index).addAll(group.sources);
                    }
                }
            }
            int minimum = Integer.MAX_VALUE;
            boolean anyActive = false;
            final List<IngredientCount> round = new ArrayList<>(ingredientCount);
            for (int index = 0; index < ingredientCount; index++) {
                round.add(new IngredientCount(amounts[index], locations.get(index)));
                if (!recipe.emptyIngredient(index)) {
                    anyActive = true;
                    minimum = Math.min(minimum, amounts[index]);
                }
            }
            if (!anyActive) {
                throw new IllegalArgumentException("Native recipe counting requires a nonempty ingredient");
            }
            rounds.add(round);
            if (minimum <= 0) {
                return new Result(count, rounds);
            }
            count += minimum;
            for (int index = 0; index < ingredientCount; index++) {
                if (!recipe.emptyIngredient(index)) {
                    choices[index].amount -= minimum;
                }
            }
        }
    }

    /**
     * Evaluate admitted output candidates, independently of placement capacity and authority.
     * Capture sources separately for each eligible candidate, as the native counter does.
     */
    public static int availability(final boolean validOutput, final boolean workbench, final boolean filtering,
                                   final List<Candidate> candidates, final Supplier<List<Source>> sources,
                                   final ToIntFunction<BedrockItem> descriptorHash, final BooleanSupplier selectedOutput) {
        if (!validOutput) {
            return 3;
        }
        boolean partial = false;
        for (final Candidate candidate : NativeSort.sorted(candidates, Comparator.comparingInt(Candidate::priority))) {
            if (candidate.requiresCraftingTable && !workbench) {
                continue;
            }
            final int ingredientCount = candidate.recipe.ingredientCount();
            if (!hasIngredient(candidate.recipe, ingredientCount)) {
                continue;
            }
            final Result result = count(candidate.recipe, ingredientCount, sources.get(), descriptorHash);
            if (result.count > 0) {
                return filtering ? 0 : 1;
            }
            final List<IngredientCount> firstRound = result.rounds.getFirst();
            for (int index = 0; index < firstRound.size(); index++) {
                if (!candidate.recipe.emptyIngredient(index) && firstRound.get(index).amount > 0) {
                    partial = true;
                    break;
                }
            }
        }
        return partial || selectedOutput.getAsBoolean() ? 2 : 3;
    }

    /** Candidate order is already the recipe owner's native priority order. */
    public static int select(final List<Candidate> candidates, final boolean workbench, final List<Source> sources,
                             final ToIntFunction<BedrockItem> descriptorHash) {
        int bestCount = -1;
        int bestPartial = -1;
        int counted = -1;
        int partial = -1;
        for (int index = 0; index < candidates.size(); index++) {
            final var candidate = candidates.get(index);
            if (candidate.requiresCraftingTable && !workbench) {
                continue;
            }
            final int ingredientCount = candidate.recipe.ingredientCount();
            if (!hasIngredient(candidate.recipe, ingredientCount)) {
                continue;
            }
            final var round = count(candidate.recipe, ingredientCount, sources, descriptorHash).rounds.getFirst();
            int minimum = Integer.MAX_VALUE;
            int matched = 0;
            for (int position = 0; position < round.size(); position++) {
                if (!candidate.recipe.emptyIngredient(position)) {
                    minimum = Math.min(minimum, round.get(position).amount);
                    if (round.get(position).amount > 0) {
                        matched++;
                    }
                }
            }
            if (minimum > bestCount) {
                bestCount = minimum;
                counted = index;
            }
            if (matched > bestPartial) {
                bestPartial = matched;
                partial = index;
            }
        }
        return bestCount > 0 ? counted : partial;
    }

    private static boolean hasIngredient(final Recipe recipe, final int ingredientCount) {
        for (int position = 0; position < ingredientCount; position++) {
            if (!recipe.emptyIngredient(position)) {
                return true;
            }
        }
        return false;
    }

    /** Count outputs across candidates without spending the same source descriptor twice. */
    public static Quantity quantity(final List<Production> candidates,
                                    final List<Source> sources, final ToIntFunction<BedrockItem> descriptorHash) {
        final Map<Location, BedrockItem> stacks = new HashMap<>();
        final Map<Integer, Integer> available = new HashMap<>();
        for (final Source source : sources) {
            for (int slot = 0; slot < source.items.size(); slot++) {
                final BedrockItem item = source.items.get(slot);
                stacks.put(new Location(source.collection, slot), item);
                if (item.amount() != 0 && RecipeIngredientMatcher.eligible(item)) {
                    available.merge(descriptorHash.applyAsInt(item), item.amount(), Integer::sum);
                }
            }
        }
        final Map<Integer, Integer> spent = new HashMap<>();
        int outputCount = 0;
        int craftCount = 0;
        for (final Production production : NativeSort.sorted(candidates,
                Comparator.comparingInt(value -> value.candidate.priority))) {
            final Candidate candidate = production.candidate;
            final int ingredientCount = candidate.recipe.ingredientCount();
            if (!hasIngredient(candidate.recipe, ingredientCount)) {
                continue;
            }
            for (final List<IngredientCount> round : count(candidate.recipe, ingredientCount, sources, descriptorHash).rounds) {
                int crafts = Integer.MAX_VALUE;
                final Map<Integer, Integer> positions = new HashMap<>();
                final Map<Integer, Integer> consumption = new HashMap<>();
                for (int index = 0; index < round.size(); index++) {
                    if (candidate.recipe.emptyIngredient(index)) {
                        continue;
                    }
                    final IngredientCount ingredient = round.get(index);
                    crafts = Math.min(crafts, ingredient.amount);
                    if (ingredient.amount <= 0 || ingredient.sources.isEmpty()) {
                        crafts = 0;
                        break;
                    }
                    final BedrockItem item = Objects.requireNonNull(stacks.get(ingredient.sources.getFirst()));
                    final int hash = descriptorHash.applyAsInt(item);
                    positions.merge(hash, 1, Integer::sum);
                    consumption.merge(hash, candidate.recipe.ingredientAmount(index), Integer::sum);
                }
                if (crafts <= 0 || positions.isEmpty()) {
                    continue;
                }
                for (final var entry : positions.entrySet()) {
                    final int remaining = available.getOrDefault(entry.getKey(), 0) - spent.getOrDefault(entry.getKey(), 0);
                    crafts = Math.min(crafts, Math.max(0, remaining) / entry.getValue());
                }
                if (crafts == 0) {
                    continue;
                }
                outputCount += crafts * production.outputAmount;
                craftCount += crafts;
                for (final var entry : consumption.entrySet()) {
                    spent.merge(entry.getKey(), crafts * entry.getValue(), Integer::sum);
                }
            }
        }
        return new Quantity(outputCount, craftCount);
    }

    public record Production(Candidate candidate, int outputAmount) {
        public Production {
            Objects.requireNonNull(candidate);
            if (outputAmount <= 0 || outputAmount > 255) {
                throw new IllegalArgumentException("Invalid native recipe output count");
            }
        }
    }

    public record Quantity(int outputCount, int craftCount) { }

    /** Output lookup owns candidate admission, concrete grid requirements and priority. */
    public record Candidate(int priority, boolean requiresCraftingTable, Recipe recipe) {
        public Candidate {
            Objects.requireNonNull(recipe);
        }
    }

    /** The concrete recipe owns descriptor emptiness and ingredient matching. */
    public interface Recipe {
        int ingredientCount();

        boolean emptyIngredient(int index);

        boolean matchesIngredient(int index, BedrockItem item);

        default int ingredientAmount(final int index) {
            return 1;
        }
    }

    /** A captured native collection. Slots in results are relative to this collection. */
    public record Source(ContainerEnumName collection, List<BedrockItem> items) {
        public Source {
            Objects.requireNonNull(collection);
            items = items.stream().map(BedrockItem::copy).toList();
        }

        @Override
        public List<BedrockItem> items() {
            return this.items.stream().map(BedrockItem::copy).toList();
        }
    }

    public record Location(ContainerEnumName collection, int slot) { }

    public record IngredientCount(int amount, List<Location> sources) {
        public IngredientCount {
            sources = List.copyOf(sources);
        }
    }

    public record Result(int count, List<List<IngredientCount>> rounds) {
        public Result {
            rounds = rounds.stream().map(List::copyOf).toList();
        }
    }

    private static final class Group {
        private final List<Integer> ingredients = new ArrayList<>();
        private final List<Location> sources = new ArrayList<>();
        private int amount;
    }

}
