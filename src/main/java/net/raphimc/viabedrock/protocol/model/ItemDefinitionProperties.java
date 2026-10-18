/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.api.model.container.NativeStoragePolicy;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/** Compiled state belongs to a constructed definition, independently of its network declarations. */
final class ItemDefinitionProperties {

    enum Kind {
        BUILTIN, LEGACY, COMPONENT, BLOCK, SLAB, DOOR
    }

    private final String identifier;
    private final Kind kind;
    private final BuiltinItemFactories.Definition builtin;
    private final String block;
    private final BaseGameVersion minimumBaseGameVersion;
    private final List<CompoundTag> updates = new ArrayList<>();
    private ItemStackingProperties stacking;
    private ItemStorageProperties storage = ItemStorageProperties.NONE;
    private ItemAirUseProperties airUse = ItemAirUseProperties.NONE;
    private ItemStoragePolicy storagePolicySource;
    private NativeStoragePolicy storagePolicy;
    private Integer storagePolicyVersion;
    private boolean storagePolicyAttempted;
    private ItemCookingProperties cooking;
    private ItemFoodProperties food = ItemFoodProperties.NONE;
    private ItemBlockPlacer blockPlacer;
    private Integer wearableSlot;
    private Boolean offhandComponent;
    private boolean offhand;
    private int category;
    private String description;
    private List<String> tags;

    ItemDefinitionProperties(final String identifier, final Kind kind, final BuiltinItemFactories.Definition builtin,
                             final String block, final boolean replacementBlockItem, final BaseGameVersion minimumBaseGameVersion) {
        this.identifier = identifier;
        this.kind = kind;
        this.builtin = builtin;
        this.block = block;
        if (kind == Kind.BUILTIN) {
            this.airUse = ItemAirUseProperties.builtinConstructor(identifier);
        }
        this.minimumBaseGameVersion = minimumBaseGameVersion;
        this.tags = switch (kind) {
            case BUILTIN, BLOCK, SLAB, DOOR -> BuiltinItemFactories.tags(identifier);
            case LEGACY, COMPONENT -> List.of();
        };
        this.stacking = builtin != null ? builtin.stacking()
                : kind == Kind.COMPONENT ? ComponentItemStackingProperties.DEFAULT : LegacyItemStackingProperties.DEFAULT;
        this.cooking = builtin != null ? builtin.cooking() : new ItemCookingProperties(false, block, false);
        this.blockPlacer = replacementBlockItem
                ? new ItemBlockPlacer(identifier, false, true, false) : ItemBlockPlacer.NONE;
        this.category = builtin != null ? builtin.creativeCategory() : 4;
        this.offhand = builtin != null && builtin.offhand();
        this.description = builtin != null ? builtin.componentDescription()
                : kind == Kind.COMPONENT ? ordinaryDescription(identifier) : null;
    }

    void read(final CompoundTag components, final Function<String, String> resolveBlock) {
        this.updates.add(components.copy());
        this.airUse = this.airUse.withComponentData(components, this.component());
        this.food = this.food.withComponentData(components, this.component());
        this.stacking = this.stacking.withComponentData(components);
        this.storage = this.storage.withComponentData(components);
        this.cooking = this.component() ? this.cooking.withComponentItemData(components, this.identifier, resolveBlock)
                : this.cooking.withLegacyItemData(components, resolveBlock);
        if (this.component()) {
            if (components.get("item_tags") instanceof ListTag<?> values) {
                final List<String> tags = new ArrayList<>();
                for (final var value : values) {
                    if (value instanceof StringTag tag && !tag.getValue().isEmpty()) {
                        tags.add(tag.getValue());
                    }
                }
                this.addTags(tags);
            }
            if (components.get("minecraft:wearable") instanceof CompoundTag wearable) {
                if (this.wearableSlot == null) {
                    this.wearableSlot = -1;
                }
                if (wearable.get("slot") instanceof StringTag slot) {
                    this.wearableSlot = switch (slot.getValue().toLowerCase(Locale.ROOT)) {
                        case "slot.weapon.mainhand" -> 0;
                        case "slot.weapon.offhand" -> 1;
                        case "slot.armor.head" -> 2;
                        case "slot.armor.chest" -> 3;
                        case "slot.armor.legs" -> 4;
                        case "slot.armor.feet" -> 5;
                        case "slot.armor.body" -> 6;
                        default -> this.wearableSlot;
                    };
                }
            }
            if (components.get("item_properties") instanceof CompoundTag properties) {
                this.offhand = properties.get("allow_off_hand") instanceof ByteTag value && value.asByte() != 0;
                this.category = properties.get("creative_category") instanceof IntTag value ? value.asInt() & 0xFF : 0;
            }
            if (components.get("minecraft:allow_off_hand") instanceof CompoundTag allowOffhand) {
                if (this.offhandComponent == null) {
                    this.offhandComponent = false;
                }
                if (allowOffhand.get("value") instanceof ByteTag value) {
                    this.offhandComponent = value.asByte() != 0;
                }
            }
            // Installed components finalize on every read, including updates that omit them.
            // The allow-offhand finalizer defers to an offhand wearable regardless of visit order.
            if (this.wearableSlot != null && this.wearableSlot == 1) {
                this.offhand = true;
            } else if (this.offhandComponent != null) {
                this.offhand = this.offhandComponent;
            }
            if (this.wearableSlot != null && this.wearableSlot > 1
                    && this.stacking instanceof ComponentItemStackingProperties properties && properties.componentMaximum() == null) {
                this.stacking = new ComponentItemStackingProperties(1, null, properties.stackedByData(), properties.damageable());
            }
            if (components.get("minecraft:block_placer") instanceof CompoundTag placer) {
                this.blockPlacer = this.blockPlacer.withNetworkData(placer, this.identifier, resolveBlock);
            }
        }
        if (this.kind == Kind.COMPONENT && components.get("minecraft:display_name") instanceof CompoundTag display
                && display.get("value") instanceof StringTag value) {
            this.description = value.getValue().isEmpty() ? ordinaryDescription(this.identifier) : value.getValue();
        }
    }

    BaseGameVersion minimumBaseGameVersion() {
        return this.minimumBaseGameVersion;
    }

    boolean component() {
        return this.builtin != null ? this.builtin.version() == ItemVersion.DataDriven : this.kind == Kind.COMPONENT;
    }

    List<String> tags() {
        return this.tags;
    }

    void addTags(final List<String> additions) {
        if (!additions.isEmpty()) {
            final var tags = new LinkedHashSet<>(this.tags);
            tags.addAll(additions);
            this.tags = List.copyOf(tags);
        }
    }

    BuiltinItemFactories.Definition builtin() {
        return this.builtin;
    }

    String block() {
        return this.block;
    }

    ItemAirUseProperties airUse() {
        return this.airUse;
    }

    ItemBlockPlacer blockPlacer() {
        return this.blockPlacer;
    }

    ItemFoodProperties food() {
        return this.food;
    }

    ItemCookingProperties cooking() {
        return this.cooking;
    }

    Integer armorSlot() {
        final boolean head = BuiltinItemFactories.headBlock(this.cooking.blockIdentifier());
        if (this.component() && this.wearableSlot != null) {
            return (this.wearableSlot >= 2 && this.wearableSlot <= 6) || head ? Integer.valueOf(this.wearableSlot - 2) : null;
        }
        if (this.builtin != null && this.builtin.armorSlot() != null) {
            return this.builtin.armorSlot();
        }
        if (head) {
            return this.builtin != null && this.builtin.slotFour() ? 4 : 0;
        }
        return null;
    }

    ItemStackingProperties stacking() {
        return this.stacking;
    }

    boolean offhand() {
        return this.offhand;
    }

    int category() {
        return this.category;
    }

    ItemStorageProperties storage() {
        return this.storage;
    }

    NativeStoragePolicy storagePolicy(final NativeRecipeDescriptor.Registry registry, final Integer molangVersion) {
        if (this.storagePolicySource != this.storage.policy()) {
            this.storagePolicySource = this.storage.policy();
            this.storagePolicy = null;
            this.storagePolicyVersion = null;
            this.storagePolicyAttempted = false;
        }
        if (this.storagePolicySource == null) {
            return null;
        }
        if (this.storagePolicy != null && this.storagePolicy.molangVersion() == null) {
            return this.storagePolicy;
        }
        if (this.storagePolicy != null && molangVersion == null) {
            return null;
        }
        if (!this.storagePolicyAttempted || !Objects.equals(this.storagePolicyVersion, molangVersion)) {
            this.storagePolicy = NativeStoragePolicy.bind(this.storagePolicySource, registry, molangVersion);
            this.storagePolicyVersion = molangVersion;
            this.storagePolicyAttempted = true;
        }
        return this.storagePolicy;
    }

    void category(final int category) {
        this.category = category & 0xFF;
    }

    String description() {
        return this.description;
    }

    List<CompoundTag> updates() {
        return this.updates.stream().map(CompoundTag::copy).toList();
    }

    BuiltinItemFactories.SecondaryDescription secondaryDescription() {
        return this.builtin != null ? this.builtin.secondaryDescription() : BuiltinItemFactories.SecondaryDescription.COMMON;
    }

    boolean writtenBook() {
        return this.builtin != null && this.identifier.equals("minecraft:written_book") && !this.component();
    }

    String ordinaryName(final Short auxiliary, final CompoundTag data, final ItemNameContext context) {
        if (this.description != null) {
            return this.description;
        }
        if (this.builtin != null) {
            return this.builtin.ordinaryName() != null
                    ? this.builtin.ordinaryName().key(this.identifier, auxiliary, data, context) : null;
        }
        if (this.block != null && (this.kind == Kind.BLOCK || this.kind == Kind.SLAB)) {
            return new BuiltinItemName.Block(BuiltinItemName.BlockKind.BLOCK, this.block, null, null)
                    .key(this.identifier, auxiliary, data, context);
        }
        return ordinaryDescription(this.identifier) + ".name";
    }

    private static String ordinaryDescription(final String identifier) {
        return "item." + Key.stripMinecraftNamespace(identifier);
    }

}
