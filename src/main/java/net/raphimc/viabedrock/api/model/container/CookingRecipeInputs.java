/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeMolangExpression;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/** Cooking descriptor visitation constructs default Items rather than retaining the declared auxiliary value. */
public final class CookingRecipeInputs {

    private CookingRecipeInputs() { }

    public static List<BedrockItem> expand(final UserConnection user, final ItemDescriptor descriptor) {
        final var items = user.get(ItemRewriter.class);
        final var registry = items.getItemRegistry();
        final List<? extends NativeItemDefinitions.Definition<?>> definitions;
        if (descriptor instanceof ItemDescriptor.ItemNameDescriptor named) {
            final var definition = registry.definition(named.fullName());
            if (definition == null) {
                return List.of();
            }
            final String association = registry.associatedBlock(definition);
            if (association != null && user.get(BlockStateRewriter.class).blockItemState(association, (short) named.auxValue()) == null) {
                return List.of();
            }
            definitions = List.of(definition);
        } else {
            final Predicate<Collection<String>> matches;
            if (descriptor instanceof ItemDescriptor.ItemTagDescriptor tagged) {
                matches = tags -> tags.contains(tagged.itemTag());
            } else if (descriptor instanceof ItemDescriptor.MolangDescriptor molang) {
                final var query = RecipeMolangExpression.compile(molang.tagExpression()).orElse(null);
                if (query == null) {
                    return List.of();
                }
                matches = query::matches;
            } else {
                return List.of();
            }
            definitions = registry.definitions().stream()
                    .filter(definition -> matches.test(registry.tags(definition))).toList();
        }
        final List<BedrockItem> result = new ArrayList<>();
        for (final var definition : definitions) {
            // Preserve the descriptor Item while the native definition constructor resolves its default association.
            final var input = items.createDefinitionItem(definition, 0, 1);
            if (!input.isEmpty()) {
                result.add(input);
            }
        }
        return List.copyOf(result);
    }

}
