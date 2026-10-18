/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2025 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.protocol.model.recipe;

import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ShapedRecipe extends Recipe {

    private final int width;
    private final int height;
    private final List<ItemDescriptor> ingredients;
    private final List<BedrockItem> results;
    private final boolean mirrored;

    public ShapedRecipe(
            final String uniqueId,
            final UUID recipeId,
            final String recipeTag,
            final int priority,
            final ItemDescriptor[][] pattern,
            final List<BedrockItem> results,
            final boolean mirrored) {
        this(uniqueId, recipeId, recipeTag, priority,
                pattern.length == 0 ? 0 : pattern[0].length, pattern.length,
                flatten(pattern), results, mirrored);
    }

    public ShapedRecipe(
            final String uniqueId,
            final UUID recipeId,
            final String recipeTag,
            final int priority,
            final int width,
            final int height,
            final List<ItemDescriptor> ingredients,
            final List<BedrockItem> results,
            final boolean mirrored) {
        super(uniqueId, recipeId, recipeTag, priority);
        if (!validDimensions(width, height, ingredients.size())) {
            throw new IllegalArgumentException("Shaped recipe dimensions do not match its ingredients");
        }
        this.width = width;
        this.height = height;
        this.ingredients = List.copyOf(ingredients);
        this.results = results.stream().map(BedrockItem::copy).toList();
        this.mirrored = mirrored;
    }

    public static boolean validDimensions(final int width, final int height, final long ingredientCount) {
        return width >= 0 && height >= 0 && (long) width * height == ingredientCount;
    }

    public int getWidth() {
        return this.width;
    }

    public int getHeight() {
        return this.height;
    }

    public List<ItemDescriptor> getIngredients() {
        return this.ingredients;
    }

    private static List<ItemDescriptor> flatten(final ItemDescriptor[][] pattern) {
        final List<ItemDescriptor> ingredients = new ArrayList<>();
        final int width = pattern.length == 0 ? 0 : pattern[0].length;
        for (final ItemDescriptor[] row : pattern) {
            if (row.length != width) {
                throw new IllegalArgumentException("Shaped recipe rows have different widths");
            }
            ingredients.addAll(List.of(row));
        }
        return ingredients;
    }

    public List<BedrockItem> getResults() {
        return this.results.stream().map(BedrockItem::copy).toList();
    }

    public boolean isMirrored() {
        return this.mirrored;
    }

    @Override
    public String toString() {
        return "ShapedRecipe{"
                + "width=" + this.width
                + ", height=" + this.height
                + ", ingredients=" + this.ingredients
                + ", results="
                + this.results
                + ", mirrored="
                + this.mirrored
                + "} "
                + super.toString();
    }

}
