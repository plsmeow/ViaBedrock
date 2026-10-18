/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.StringTag;

import java.util.function.Function;

/** Item traits used by Bedrock's cooking recipe categories, independently of Java item types. */
public record ItemCookingProperties(boolean food, String blockIdentifier, boolean replacementBlockItem) {

    public static final ItemCookingProperties NONE = new ItemCookingProperties(false, null, false);

    /** Apply compiled component data to an existing ComponentItem, retaining omitted components. */
    public ItemCookingProperties withComponentItemData(final CompoundTag components, final String identifier, final Function<String, String> resolveBlock) {
        String blockIdentifier = this.blockIdentifier;
        if (components.get("item_properties") instanceof CompoundTag properties && properties.contains("block")) {
            blockIdentifier = properties.get("block") instanceof StringTag block
                    && !block.getValue().isEmpty() ? resolveBlock.apply(block.getValue()) : null;
        }
        boolean replacement = this.replacementBlockItem;
        if (components.get("minecraft:block_placer") instanceof CompoundTag placer && placer.get("block") instanceof StringTag block) {
            // The required block must deserialize before flags update. Native binding then checks the owning Item name.
            final boolean validSelectors = ItemBlockPlacer.validSelectors(placer);
            final boolean flag = validSelectors
                    ? placer.get("replaceBlockItem") instanceof ByteTag value && value.asByte() != 0
                    : this.replacementBlockItem;
            replacement = flag && identifier.equals(resolveBlock.apply(block.getValue()));
        }
        return new ItemCookingProperties(this.food || components.get("minecraft:food") instanceof CompoundTag,
                blockIdentifier, replacement);
    }

    /** Base Item uses a direct block name; ComponentItem placement properties do not apply. */
    public ItemCookingProperties withLegacyItemData(final CompoundTag components, final Function<String, String> resolveBlock) {
        String blockIdentifier = this.blockIdentifier;
        if (components.contains("minecraft:block")) {
            blockIdentifier = components.get("minecraft:block") instanceof StringTag block
                    && !block.getValue().isEmpty() ? resolveBlock.apply(block.getValue()) : null;
        }
        return new ItemCookingProperties(this.food || components.get("minecraft:food") instanceof CompoundTag,
                blockIdentifier, this.replacementBlockItem);
    }

    public Category category() {
        return this.food ? Category.FOOD : this.blockIdentifier != null || this.replacementBlockItem ? Category.BLOCKS : Category.ITEMS;
    }

    public enum Category {
        FOOD, BLOCKS, ITEMS
    }

}
