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
package net.raphimc.viabedrock.protocol.rewriter.item;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import java.util.Arrays;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class BundleItemRewriter implements ItemRewriter.NbtRewriter {

    // Java charges 1/16 for each nested bundle and permits at most one bundle's total weight.
    private static final int MAX_NESTING_DEPTH = 17;

    @Override
    public void toJava(final UserConnection user, final BedrockItem bedrockItem, final Item javaItem) {
        final FullContainerName containerName = BundleContainer.storageContainerName(bedrockItem);
        if (containerName == null) {
            return;
        }

        final BundleContainer bundleContainer = user.get(InventoryTracker.class).getDynamicContainer(containerName);
        if (bundleContainer == null) {
            return;
        }

        if (nestedBundleCount(user, bundleContainer, new HashSet<>(), new HashMap<>()) == null) {
            ViaBedrock.getPlatform().getLogger().warning(
                    "Cannot represent cyclic or over-capacity nested bundle contents: " + containerName);
            return;
        }
        final Item[] javaItems = Arrays.stream(bundleContainer.getJavaBundleItems())
                .filter(item -> !item.isEmpty()).toArray(Item[]::new);
        for (int i = 0; i < javaItems.length / 2; i++) {
            final Item temp = javaItems[i];
            javaItems[i] = javaItems[javaItems.length - i - 1];
            javaItems[javaItems.length - i - 1] = temp;
        }
        javaItem.dataContainer().set(VersionedTypes.V26_3.structuredDataKeys().bundleContents, javaItems);
    }

    private static Integer nestedBundleCount(final UserConnection user, final BundleContainer container,
                                             final Set<FullContainerName> path,
                                             final Map<FullContainerName, Integer> counts) {
        final FullContainerName name = container.getFullContainerName(0);
        final Integer cachedCount = counts.get(name);
        if (cachedCount != null) {
            return path.size() + cachedCount >= MAX_NESTING_DEPTH ? null : cachedCount;
        }
        if (path.size() >= MAX_NESTING_DEPTH || !path.add(name)) {
            return null;
        }
        try {
            long count = 0;
            for (final BedrockItem item : container.getItems()) {
                final BundleContainer nested = BundleContainer.fromItem(user, item);
                if (nested != null) {
                    final Integer nestedCount = nestedBundleCount(user, nested, path, counts);
                    if (nestedCount == null) {
                        return null;
                    }
                    // Count every occurrence, even when multiple slots share the same dynamic identity.
                    count += (1L + nestedCount) * item.amount();
                    if (count >= MAX_NESTING_DEPTH) {
                        return null;
                    }
                }
            }
            counts.put(name, (int) count);
            return (int) count;
        } finally {
            path.remove(name);
        }
    }

}
