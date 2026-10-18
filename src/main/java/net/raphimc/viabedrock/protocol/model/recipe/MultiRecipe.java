/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model.recipe;

import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/** A server-enabled dynamic recipe whose inputs and result depend on item data. */
public final class MultiRecipe extends Recipe {

    // Protocol 2193 dispatches these UUIDs to built-in dynamic recipe factories.
    // Their registration identities use the factory name and crafting station.
    private static final Map<UUID, Identity> IDENTITIES = Map.ofEntries(
            identity("00000000-0000-0000-0000-000000000001", "RepairItemRecipe", "crafting_table"),
            identity("85939755-ba10-4d9d-a4cc-efb7a8e943c4", "MapCloningRecipe", "crafting_table"),
            identity("442d85ed-8272-4543-a6f1-418f90ded05d", "MapCloningRecipe", "cartography_table"),
            identity("d392b075-4ba1-40ae-8789-af868d56f6ce", "MapExtendingRecipe", "crafting_table"),
            identity("8b36268c-1829-483c-a0f1-993b7156a8f2", "MapExtendingRecipe", "cartography_table"),
            identity("602234e4-cac1-4353-8bb7-b1ebff70024b", "MapLockingRecipe", "cartography_table"),
            identity("aecd2294-4b94-434b-8667-4499bb2c9327", "MapUpgradingRecipe", "crafting_table"),
            identity("98c84b38-1085-46bd-b1ce-dd38c159e6cc", "MapUpgradingRecipe", "cartography_table"),
            identity("d1ca6b84-338e-4f2f-9c6b-76cc8b4bd98d", "BookCloningRecipe", "crafting_table"),
            identity("b5c5d105-75a2-4076-af2b-923ea2bf4bf0", "BannerDuplicateRecipe", "crafting_table"),
            identity("d81aaeaf-e172-4440-9225-868df030d27b", "BannerAddPatternRecipe", "crafting_table"),
            identity("00000000-0000-0000-0000-000000000002", "FireworksRecipe", "crafting_table"),
            identity("685a742a-c42e-4a4e-88ea-5eb83fc98e5b", "DecoratedPotRecipe", "crafting_table"),
            identity("00000000-0000-0000-0000-0000000000c8", "ShieldRecipe", "crafting_table"));

    public MultiRecipe(final UUID recipeId) {
        this(recipeId, requireIdentity(recipeId));
    }

    private MultiRecipe(final UUID recipeId, final Identity identity) {
        super(identity.name(), recipeId, identity.station(), 0);
    }

    public static @Nullable MultiRecipe fromUuid(final UUID recipeId) {
        final Identity identity = IDENTITIES.get(recipeId);
        return identity == null ? null : new MultiRecipe(recipeId, identity);
    }

    private static Identity requireIdentity(final UUID recipeId) {
        final Identity identity = IDENTITIES.get(recipeId);
        if (identity == null) {
            throw new IllegalArgumentException("Unsupported dynamic recipe: " + recipeId);
        }
        return identity;
    }

    private static Map.Entry<UUID, Identity> identity(final String id, final String name, final String station) {
        return Map.entry(UUID.fromString(id), new Identity(name, station));
    }

    private record Identity(String name, String station) { }

}
