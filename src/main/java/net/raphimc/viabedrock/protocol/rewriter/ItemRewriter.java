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
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.NumberTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.minecraft.item.data.AdventureModePredicate;
import com.viaversion.viaversion.api.minecraft.item.data.LodestoneTracker;
import com.viaversion.viaversion.api.type.OptionalType;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.ints.IntSortedSet;
import com.viaversion.viaversion.util.Key;

import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.chunk.blockstate.BuiltinBlockNames;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.model.NativeItemNames;
import net.raphimc.viabedrock.api.model.NativeItemHoverText;
import net.raphimc.viabedrock.protocol.model.NativeEquipmentHoverText;
import net.raphimc.viabedrock.api.model.container.NativeItemStackMatcher;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.api.model.NativeItemStacking;
import net.raphimc.viabedrock.api.model.NativeItemStackData;
import net.raphimc.viabedrock.api.model.NativeItemStorageData;
import net.raphimc.viabedrock.api.model.NativeBundleTooltipData;
import net.raphimc.viabedrock.api.model.NativeBundleTooltipItems;
import net.raphimc.viabedrock.api.model.NativeContainerMessage;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import com.viaversion.nbt.tag.ByteArrayTag;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.NativeStoragePolicy;
import net.raphimc.viabedrock.api.model.container.RecipeIngredientMatcher;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.resourcepack.definition.ItemDefinitions;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomItemTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.CreativeInventoryModel;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeModel;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeContext;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.SavedItemStack;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;
import net.raphimc.viabedrock.protocol.model.NativeRecipeRegistry;
import net.raphimc.viabedrock.protocol.model.ItemNameContext;
import net.raphimc.viabedrock.protocol.model.ItemDescriptionContext;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.model.ItemStackHeader;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeOutputKey;
import net.raphimc.viabedrock.protocol.model.ItemCookingProperties;
import net.raphimc.viabedrock.protocol.model.ItemCooldown;
import net.raphimc.viabedrock.protocol.model.ItemAnimationData;
import net.raphimc.viabedrock.protocol.model.ItemFoodProperties;
import net.raphimc.viabedrock.protocol.model.ItemArmorData;
import net.raphimc.viabedrock.protocol.model.ItemUseModifiers;
import net.raphimc.viabedrock.protocol.rewriter.item.AdventureModeBlocks;
import net.raphimc.viabedrock.protocol.rewriter.item.BundleItemRewriter;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomAttachableResourceRewriter;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomItemTextureResourceRewriter;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.MapTracker;
import net.raphimc.viabedrock.protocol.storage.PositionTrackingStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestResultType;
import net.raphimc.viabedrock.protocol.types.item.BedrockItemType;
import net.raphimc.viabedrock.protocol.types.item.BedrockRecipeResultType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackDescriptorType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.function.ToIntBiFunction;
import java.util.logging.Level;

public class ItemRewriter extends StoredObject implements NetworkItemStackContext {

    private final ItemRegistry registry;
    private int javaItemDepth;
    private final Map<String, ItemFoodProperties> foodProperties;

    private final Map<String, ItemAnimationData> animationData = new HashMap<>();
    private final Map<String, ItemArmorData> armorData = new HashMap<>();
    private final Map<String, ItemUseModifiers> useModifiers = new HashMap<>();

    private final Map<String, ItemCooldown> cooldowns = new HashMap<>(Map.of(
            "minecraft:ender_pearl", new ItemCooldown("ender_pearl", 1F),
            "minecraft:goat_horn", new ItemCooldown("goat_horn", 7F),
            "minecraft:shield", new ItemCooldown("shield", 5F)));

    private static final Map<String, NbtRewriter> ITEM_NBT_REWRITERS = new HashMap<>();

    private final Map<String, Integer> items;
    private final Set<String> componentItems;
    private final Int2ObjectMap<IntSortedSet> blockItemValidBlockStates;
    private final Type<BedrockItem> itemType;
    private final Type<BedrockItem> recipeResultType;
    private final Type<BedrockItem[]> recipeResultArrayType;
    private final Type<BedrockItem> optionalItemType;
    private final Type<BedrockItem[]> itemArrayType;
    private final Type<BedrockItem> newItemType;
    private final Type<BedrockItem> optionalNewItemType;
    private final Type<BedrockItem[]> newItemArrayType;
    private final Type<BedrockItem> stackRequestResultType;
    private volatile CreativeCatalog creativeCatalog = CreativeCatalog.empty();

    static {
        // TODO: Add missing item nbt rewriters
        ITEM_NBT_REWRITERS.put(CustomItemTags.BUNDLE, new BundleItemRewriter());
    }

    public ItemArmorData armorData(final BedrockItem item) {
        if (item.isEmpty()) {
            return ItemArmorData.NONE;
        }
        final String identifier = this.registry.identifier(item);
        return this.armorData.getOrDefault(identifier, ItemArmorData.vanilla(identifier));
    }

    public ItemFoodProperties foodProperties(final BedrockItem item) {
        if (item == null || item.isEmpty()) {
            return ItemFoodProperties.NONE;
        }
        final String identifier = this.registry.identifier(item);
        return identifier == null ? ItemFoodProperties.NONE : this.foodProperties.getOrDefault(identifier, ItemFoodProperties.NONE);
    }

    public ItemUseModifiers useModifiers(final BedrockItem item) {
        final String identifier = this.registry.identifier(item);
        if ("minecraft:shield".equals(identifier)) {
            // Bedrock shields use sneaking rather than ItemInUse slowdown.
            return ItemUseModifiers.NONE;
        }
        final ItemUseModifiers networkModifiers = this.useModifiers.get(identifier);
        if (networkModifiers != null) {
            return networkModifiers;
        }
        final ItemDefinitions.ItemDefinition definition = this.user().get(ResourcePackStorage.class).getItems().get(identifier);
        return definition != null && definition.useModifiers() != null ? definition.useModifiers() : ItemUseModifiers.DEFAULT;
    }

    public ItemRewriter(final UserConnection user, final ItemEntry[] itemEntries) {
        super(user);

        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);
        this.registry = new ItemRegistry(itemEntries, blockStateRewriter::registeredBlockIdentifier,
                user.get(GameSessionStorage.class).getBedrockBaseGameVersion());
        this.foodProperties = this.registry.foodProperties();
        this.items = this.registry.ids();
        this.componentItems = this.registry.componentItems();
        for (ItemEntry itemEntry : this.registry.registrations()) {
            if (itemEntry.componentData() != null
                    && itemEntry.componentData().get("components") instanceof CompoundTag components) {
                this.animationData.put(itemEntry.identifier(), ItemAnimationData.fromNetworkComponents(components));
                this.armorData.put(itemEntry.identifier(), ItemArmorData.fromNetworkComponents(components));
                this.useModifiers.put(itemEntry.identifier(), ItemUseModifiers.fromNetworkComponents(components));
                final ItemCooldown cooldown = ItemCooldown.fromNetworkComponents(components);
                if (cooldown != null) {
                    this.cooldowns.put(itemEntry.identifier(), cooldown);
                }
            }

        }
        final Set<String> blockItems =
                new HashSet<>(BedrockProtocol.MAPPINGS.getBedrockBlockItems());
        blockItems.removeIf(identifier -> !this.items.containsKey(identifier));

        this.blockItemValidBlockStates = new Int2ObjectOpenHashMap<>(blockItems.size());
        for (String identifier : blockItems) {
            IntSortedSet validBlockStates = blockStateRewriter.validBlockStates(identifier);
            if (validBlockStates == null) {
                final String[] components = identifier.split(":", 2);
                if (components[1].startsWith("item.")) {
                    validBlockStates =
                            blockStateRewriter.validBlockStates(
                                    components[0] + ':' + components[1].substring(5));
                }
            }
            if (validBlockStates != null) {
                this.blockItemValidBlockStates.put(
                        this.items.get(identifier).intValue(), validBlockStates);
            } else {
                Via.getPlatform()
                        .getLogger()
                        .log(Level.WARNING, "Missing block for block item: " + identifier);
            }
        }

        this.itemType =
                new BedrockItemType(
                        this.items.getOrDefault("minecraft:shield", 0),
                        false,
                        this);
        this.recipeResultType = new BedrockRecipeResultType(this.items.getOrDefault("minecraft:shield", 0), this::createRecipeResult);
        this.recipeResultArrayType = new ArrayType<>(this.recipeResultType, BedrockTypes.UNSIGNED_VAR_INT);
        this.optionalItemType = new OptionalType<>(this.itemType);
        this.itemArrayType = new ArrayType<>(this.itemType, BedrockTypes.UNSIGNED_VAR_INT);
        this.newItemType =
                new NetworkItemStackDescriptorType(
                        this.items.getOrDefault("minecraft:shield", 0),
                        false,
                        this);
        this.optionalNewItemType = new OptionalType<>(this.newItemType);
        this.newItemArrayType = new ArrayType<>(this.newItemType, BedrockTypes.UNSIGNED_VAR_INT);
        this.stackRequestResultType = new ItemStackRequestResultType(
                id -> this.registry.identifier(id), this.items.getOrDefault("minecraft:shield", 0));
    }

    public Item javaItem(final BedrockItem bedrockItem) {
        this.javaItemDepth++;
        try {
            return this.convertJavaItem(bedrockItem);
        } finally {
            this.javaItemDepth--;
        }
    }

    private Item convertJavaItem(final BedrockItem bedrockItem) {
        if (bedrockItem.isEmpty()) {
            return StructuredItem.empty();
        }

        final String identifier = this.registry.identifier(bedrockItem);
        if (identifier == null) {
            ViaBedrock.getPlatform()
                    .getLogger()
                    .log(
                            Level.WARNING,
                            "Missing item identifier for id: " + bedrockItem.identifier());
            return StructuredItem.empty();
        }

        final NativeItemStackData nativeStack = NativeItemStackData.fromItem(bedrockItem);
        final BedrockMappingData.JavaItemMapping javaItemMapping;
        final Map<BlockState, BedrockMappingData.JavaItemMapping> blockItemMappings =
                BedrockProtocol.MAPPINGS.getBedrockToJavaBlockItems().get(identifier);
        if (blockItemMappings != null) {
            final BlockState displayState;
            if (bedrockItem.hasBlockState()) {
                displayState = this.user().get(BlockStateRewriter.class).blockState(bedrockItem.blockRuntimeId());
            } else {
                final IntSortedSet validBlockStates = this.blockItemValidBlockStates.get(bedrockItem.identifier());
                displayState = validBlockStates != null && !validBlockStates.isEmpty()
                        ? this.user().get(BlockStateRewriter.class).blockState(validBlockStates.firstInt()) : null;
            }
            javaItemMapping = displayState != null ? blockItemMappings.get(displayState) : null;
        } else {
            final int meta = bedrockItem.data() & 0xFFFF;
            final String newIdentifier =
                    BedrockProtocol.MAPPINGS
                            .getBedrockItemUpgrader()
                            .upgradeMetaItem(identifier, meta);
            if (newIdentifier != null) {
                final Map<BlockState, BedrockMappingData.JavaItemMapping> newBlockItemMappings =
                        BedrockProtocol.MAPPINGS.getBedrockToJavaBlockItems().get(newIdentifier);
                if (newBlockItemMappings != null) {
                    final IntSortedSet validBlockStates = this.blockItemValidBlockStates.get(bedrockItem.identifier());
                    javaItemMapping = validBlockStates != null && !validBlockStates.isEmpty()
                            ? newBlockItemMappings.get(this.user().get(BlockStateRewriter.class).blockState(validBlockStates.firstInt())) : null;
                } else {
                    javaItemMapping = null;
                }
            } else {
                final Map<Integer, BedrockMappingData.JavaItemMapping> metaItemMappings =
                        BedrockProtocol.MAPPINGS.getBedrockToJavaMetaItems().get(identifier);
                if (metaItemMappings != null) {
                    if (!metaItemMappings.containsKey(meta)) {
                        if ((metaItemMappings.size() != 1 || meta != 0)
                                && !ItemDataRewriter.hasNativeAuxiliaryValue(identifier, meta)) {
                            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing meta: " + meta + " for item: " + identifier);
                        }
                        javaItemMapping = metaItemMappings.get(null);
                    } else {
                        javaItemMapping = metaItemMappings.get(meta);
                    }
                } else {
                    javaItemMapping = null;
                }
            }
        }

        final String ordinaryNameKey = this.registry.ordinaryNameKey(identifier, bedrockItem.data(), bedrockItem.tag(),
                this.itemNameContext());
        final Item javaItem;
        if (javaItemMapping != null) {
            final StructuredDataContainer data = ProtocolConstants.createStructuredDataContainer();
            if (javaItemMapping.overrideTag() != null) {
                ItemDataRewriter.applyJavaOverride(javaItemMapping.overrideTag(), data, BedrockProtocol.MAPPINGS.getJavaRegistries());
            }
            if (javaItemMapping.name() != null && ordinaryNameKey == null) {
                final ResourcePackStorage resourcePackStorage = this.user().get(ResourcePackStorage.class);
                data.set(StructuredDataKey.ITEM_NAME, TextUtil.stringToNbt(resourcePackStorage.getTexts().get(javaItemMapping.name())));
                data.set(StructuredDataKey.LORE, new Tag[]{TextUtil.stringToNbt("§7[ViaBedrock] Mapped item: " + identifier)});
            }
            javaItem = new StructuredItem(javaItemMapping.id(), bedrockItem.amount(), data);
        } else {
            final ResourcePackStorage resourcePackStorage =
                    this.user().get(ResourcePackStorage.class);
            final ItemDefinitions.ItemDefinition itemDefinition =
                    resourcePackStorage.getItems().get(identifier);
            final StructuredDataContainer data = ProtocolConstants.createStructuredDataContainer();

            if (itemDefinition != null) {
                if (ordinaryNameKey == null) {
                    if (itemDefinition.displayNameComponent() != null) {
                        data.set(StructuredDataKey.ITEM_NAME, TextUtil.stringToNbt(resourcePackStorage.getTexts().translate(itemDefinition.displayNameComponent())));
                    } else if (this.componentItems.contains(identifier)) {
                        data.set(StructuredDataKey.ITEM_NAME, TextUtil.stringToNbt(resourcePackStorage.getTexts().get("item." + Key.stripMinecraftNamespace(identifier))));
                    } else {
                        data.set(StructuredDataKey.ITEM_NAME, TextUtil.stringToNbt(resourcePackStorage.getTexts().get("item." + Key.stripMinecraftNamespace(identifier) + ".name")));
                    }
                }

                if (itemDefinition.iconComponent() != null && resourcePackStorage.isLoadedOnJavaClient()) {
                    data.set(StructuredDataKey.ITEM_MODEL, CustomItemTextureResourceRewriter.getItemModel(resourcePackStorage, itemDefinition.iconComponent()));
                    data.set(StructuredDataKey.CUSTOM_MODEL_DATA1_21_4, CustomItemTextureResourceRewriter.getCustomModelData("0"));
                } else {
                    data.set(
                            StructuredDataKey.LORE,
                            new Tag[] {
                                TextUtil.stringToNbt("§7[ViaBedrock] Custom item: " + identifier)
                            });
                }
            } else if (ordinaryNameKey == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing bedrock -> java item mapping for " + identifier);
                data.set(StructuredDataKey.ITEM_NAME, TextUtil.stringToNbt("§cMissing item: " + identifier));
            }
            javaItem =
                    new StructuredItem(
                            BedrockProtocol.MAPPINGS.getJavaItems().get("minecraft:paper"),
                            bedrockItem.amount(),
                            data);
        }

        if (ordinaryNameKey != null) {
            final var texts = this.user().get(ResourcePackStorage.class).getTexts();
            final String ordinaryName = NativeItemNames.ordinary(bedrockItem.tag(), () -> texts.translate(ordinaryNameKey),
                    texts::translate, (key, arguments) -> texts.translate(key, arguments.toArray()));
            javaItem.dataContainer().set(StructuredDataKey.ITEM_NAME,
                    TextUtil.stringToNbt(ordinaryName));
        }

        ItemCooldown cooldown = this.cooldowns.get(identifier);
        if (cooldown == null) {
            final ItemDefinitions.ItemDefinition definition = this.user().get(ResourcePackStorage.class).getItems().get(identifier);
            if (definition != null) {
                cooldown = definition.cooldown();
            }
        }
        if (cooldown != null) {
            javaItem.dataContainer().set(StructuredDataKey.USE_COOLDOWN, cooldown.javaComponent());
        }

        final CompoundTag bedrockTag = bedrockItem.tag();
        if (bedrockTag != null) {
            if (identifier.equals("minecraft:filled_map")
                    && bedrockTag.get("map_uuid") instanceof NumberTag mapUuid) {
                javaItem.dataContainer()
                        .set(
                                StructuredDataKey.MAP_ID,
                                this.user().get(MapTracker.class).itemJavaId(mapUuid.asLong()));
            }
            final String customName = this.registry.customName(identifier, bedrockTag);
            if (customName != null) {
                javaItem.dataContainer().set(StructuredDataKey.CUSTOM_NAME, TextUtil.stringToNbt(customName));
            }
        }
        if (identifier.equals("minecraft:lodestone_compass")) {
            final PositionTrackingStorage tracking = this.user().get(PositionTrackingStorage.class);
            if (tracking != null) {
                final Integer handle = PositionTrackingStorage.trackingHandle(bedrockTag);
                // A compass without a handle has no lodestone. Java would otherwise point it at the world spawn.
                javaItem.dataContainer().set(StructuredDataKey.LODESTONE_TRACKER,
                        handle != null ? tracking.tracker(handle) : new LodestoneTracker(null, true));
            }
        }

        final BlockStateRewriter blocks = this.user().get(BlockStateRewriter.class);
        final AdventureModePredicate canPlaceOn = AdventureModeBlocks.predicate(bedrockItem.canPlace(), blocks::restrictionBlocks, blocks::javaBlockIds);
        if (canPlaceOn != null) {
            javaItem.dataContainer().set(StructuredDataKey.CAN_PLACE_ON1_20_5, canPlaceOn);
        }
        final AdventureModePredicate canBreak = AdventureModeBlocks.predicate(bedrockItem.canBreak(), blocks::restrictionBlocks, blocks::javaBlockIds);
        if (canBreak != null) {
            javaItem.dataContainer().set(StructuredDataKey.CAN_BREAK1_20_5, canBreak);
        }

        ItemDataRewriter.handleItem(this.user(), identifier, bedrockItem, bedrockTag, javaItem);

        final String tag = BedrockProtocol.MAPPINGS.getBedrockCustomItemTags().get(identifier);
        if (ITEM_NBT_REWRITERS.containsKey(tag)) {
            ITEM_NBT_REWRITERS.get(tag).toJava(this.user(), bedrockItem, javaItem);
        }

        javaItem.dataContainer().set(StructuredDataKey.MAX_STACK_SIZE, Math.max(1, Math.min(99, this.maxStackSize(bedrockItem))));

        final ItemAnimationData animation = this.animationData.getOrDefault(identifier, ItemAnimationData.EMPTY);
        javaItem.dataContainer().set(StructuredDataKey.USE_EFFECTS, this.useModifiers(bedrockItem).javaComponent());
        final ItemFoodProperties food = this.foodProperties(bedrockItem);
        if (food.food()) {
            javaItem.dataContainer().set(StructuredDataKey.FOOD1_21_2, food.javaComponent());
            if (this.componentItems.contains(identifier)) {
                javaItem.dataContainer().set(StructuredDataKey.CONSUMABLE26_3, food.javaConsumable(animation.useDurationTicks()));
            }
        }

        CustomAttachableResourceRewriter.applyItemModel(this.user().get(ResourcePackStorage.class), identifier, javaItem);
        javaItem.dataContainer().set(StructuredDataKey.CUSTOM_DATA,
                ItemDataRewriter.withBedrockItemData(javaItem.dataContainer().get(StructuredDataKey.CUSTOM_DATA),
                        identifier, new ItemAnimationData(animation.useDurationTicks(), this.registry.tags(bedrockItem),
                                animation.swingDurationTicks(), animation.kineticWeapon(), animation.wearableArmor()), nativeStack,
                        this.registry.airUseProperties(bedrockItem).retainsAirUse(),
                        this.registry.airUseProperties(bedrockItem).releaseOnStop()));
        javaItem.dataContainer().get(StructuredDataKey.CUSTOM_DATA).remove(NativeItemHoverText.RETAINED_TEXT_TAG);
        final String hover = this.itemHoverText(bedrockItem);
        if (hover != null) {
            javaItem.dataContainer().get(StructuredDataKey.CUSTOM_DATA).putString(NativeItemHoverText.RETAINED_TEXT_TAG, hover);
        }
        if (this.registry.storageProperties(bedrockItem).storage()) {
            final var storageSource = new NativeItemStorageData.Source() {
                @Override
                public ItemStorageProperties properties(final BedrockItem item) {
                    return ItemRewriter.this.registry.storageProperties(item);
                }

                @Override
                public BedrockItem[] contents(final int identity) {
                    final var container = ItemRewriter.this.user().get(InventoryTracker.class).getDynamicContainer(
                            new FullContainerName(
                                    ContainerEnumName.DynamicContainer, identity));
                    return container != null ? container.getItems() : null;
                }

                @Override
                public int maximum(final BedrockItem item) {
                    return ItemRewriter.this.maxStackSize(item);
                }
            };
            final var storage = NativeItemStorageData.resolve(bedrockItem, storageSource);
            javaItem.dataContainer().get(StructuredDataKey.CUSTOM_DATA).put(NativeItemStorageData.TAG,
                    storage != null ? storage.toTag() : new CompoundTag());
            final var tooltip = NativeBundleTooltipData.resolve(bedrockItem, this.registry.storageProperties(bedrockItem), storageSource::contents);
            final var texts = this.user().get(ResourcePackStorage.class).getTexts();
            final var tooltipTag = tooltip != null ? tooltip.withPresentation(this.itemPrimaryName(bedrockItem),
                    NativeItemNames.bundleEmptyDescription(identifier, texts::translate)).toTag() : new CompoundTag();
            final var channels = this.user().get(ChannelStorage.class);
            if (tooltip != null && this.javaItemDepth == 1 && channels != null && channels.hasChannel(NativeContainerMessage.CHANNEL)) {
                // Only outer stacks carry a physical table. Nested Java components and cell previews cannot recursively duplicate it.
                try {
                    final var contents = storageSource.contents(tooltip.identity());
                    final Map<Integer, NativeBundleTooltipItems.Preview> previews = new HashMap<>();
                    for (int slot = 0; slot < contents.length; slot++) {
                        if (!contents[slot].isEmpty()) {
                            previews.put(slot, new NativeBundleTooltipItems.Preview(this.itemPrimaryName(contents[slot]), this.javaItem(contents[slot])));
                        }
                    }
                    final var preview = new NativeBundleTooltipItems(tooltip.identity(), contents.length, previews);
                    if (!preview.matches(tooltip)) {
                        throw new IllegalArgumentException("Native bundle previews differ from the source snapshot");
                    }
                    tooltipTag.put(NativeBundleTooltipItems.TAG, new ByteArrayTag(preview.encode()));
                } catch (final IllegalArgumentException unsupported) {
                    // Keep the source snapshot, but do not substitute incomplete Java bundle contents.
                    tooltipTag.put(NativeBundleTooltipItems.TAG, new ByteArrayTag(new byte[0]));
                }
            }
            javaItem.dataContainer().get(StructuredDataKey.CUSTOM_DATA).put(NativeBundleTooltipData.TAG, tooltipTag);
        }
        return javaItem;
    }

    public CompoundTag javaItem(final CompoundTag bedrockTag) {
        final Item javaItem = this.javaItemStack(bedrockTag);
        if (javaItem == null) {
            return null;
        }
        final CompoundTag javaTag = new CompoundTag();
        final String javaId =
                BedrockProtocol.MAPPINGS.getJavaItems().inverse().get(javaItem.identifier());
        javaTag.put("id", new StringTag(javaId));
        javaTag.put("count", new IntTag(javaItem.amount()));
        if (javaItem.tag() != null) {
            javaTag.put("components", javaItem.tag());
        }
        return javaTag;
    }

    public Item javaItemStack(final CompoundTag bedrockTag) {
        if (bedrockTag == null) {
            return null;
        }

        final BedrockItem item = this.bedrockItemStack(bedrockTag);
        return item.isEmpty() ? null : this.javaItem(item);
    }

    public BedrockItem bedrockItemStack(final CompoundTag bedrockTag) {
        return SavedItemStack.read(bedrockTag, this.savedItemContext(), SavedItemStack.Target.ITEM_STACK);
    }

    public BedrockItem bedrockItemInstance(final CompoundTag bedrockTag) {
        return SavedItemStack.read(bedrockTag, this.savedItemContext(), SavedItemStack.Target.ITEM_INSTANCE);
    }

    private SavedItemStack.Context savedItemContext() {
        final var blocks = this.user().get(BlockStateRewriter.class);
        return new SavedItemStack.Context() {
            @Override
            public ItemRegistry registry() {
                return ItemRewriter.this.registry;
            }

            @Override
            public ItemStackHeader.Block associatedBlock(final NativeItemDefinitions.Definition<?> definition, final short auxiliary) {
                return ItemRewriter.this.associatedBlock(blocks, definition, auxiliary);
            }

            @Override
            public ItemStackHeader.Block serializedBlock(final CompoundTag block) {
                if (!(block.get("name") instanceof StringTag name) || blocks.registeredBlockIdentifier(name.getValue()) == null) {
                    return null;
                }
                return ItemRewriter.this.stackBlock(blocks, blocks.bedrockId(block));
            }

            @Override
            public String blockIdentifier(final ItemStackHeader.Block block) {
                return ((BedrockBlockState) blocks.blockState(block.runtimeId())).namespacedIdentifier();
            }

            @Override
            public boolean isBlockGroup(final String identifier) {
                return blocks.isRestrictionGroup(identifier);
            }
        };
    }

    /** Resolve primary text through the selected definition and current language sources. */
    public String itemPrimaryName(final BedrockItem item) {
        return this.registry.primaryName(item, this.itemNameContext(),
                (key, arguments) -> this.user().get(ResourcePackStorage.class).getTexts().translate(key, arguments.toArray()));
    }

    /** Resolve retained hover text once, before Java tooltip conversion changes its contents. */
    public String itemHoverText(final BedrockItem item) {
        if (item.isEmpty()) {
            return "";
        }
        final String identifier = this.itemIdentifier(item);
        final String text;
        if (identifier == null) {
            text = NativeItemHoverText.custom(false, item.tag());
        } else if (this.componentItems.contains(identifier)) {
            text = NativeItemHoverText.custom(item.isEmpty(), item.tag());
        } else {
            text = NativeEquipmentHoverText.describe(item.isEmpty(), identifier, item.tag(),
                    key -> this.user().get(ResourcePackStorage.class).getTexts().translate(key));
        }
        // The native builder adds these sections only while the showTags game rule is a true Bool.
        if (text == null || text.isEmpty() || isEmpty(item.canBreak()) && isEmpty(item.canPlace())
                || !Boolean.TRUE.equals(this.user().get(GameRulesStorage.class).getGameRule("showTags"))) {
            return text;
        }
        final List<String> canBreak = this.blockNameKeys(item.canBreak());
        final List<String> canPlace = this.blockNameKeys(item.canPlace());
        if (canBreak == null || canPlace == null) {
            return null;
        }
        return NativeItemHoverText.withBlockLists(text, canBreak, canPlace,
                key -> this.user().get(ResourcePackStorage.class).getTexts().translate(key));
    }

    private static boolean isEmpty(final String[] values) {
        return values == null || values.length == 0;
    }

    /** Compiled name keys of the Blocks a stack's adventure list resolves to; null when a Block has no built-in name. */
    private List<String> blockNameKeys(final String[] identifiers) {
        if (isEmpty(identifiers)) {
            return List.of();
        }
        final List<String> keys = new ArrayList<>();
        for (final String block : this.user().get(BlockStateRewriter.class).restrictionBlocks(identifiers)) {
            final String key = BuiltinBlockNames.get(block);
            if (key == null) {
                return null;
            }
            keys.add(key);
        }
        return keys;
    }

    /** The native label flag follows raw game type and level default, independently of Instabuild. */
    public String itemSecondaryDescription(final BedrockItem item) {
        final GameType raw = this.user().get(EntityTracker.class).getClientPlayer().gameType();
        final boolean creative;
        if (raw == GameType.Undefined) {
            creative = false;
        } else {
            final GameType fallback = this.user().get(GameSessionStorage.class).getLevelGameType();
            creative = raw == GameType.Creative || raw == GameType.Default && fallback == GameType.Creative;
        }
        return this.itemSecondaryDescription(item, creative);
    }

    public String itemSecondaryDescription(final BedrockItem item, final boolean creative) {
        return this.registry.secondaryDescription(item, creative, new ItemDescriptionContext(
                key -> this.user().get(ResourcePackStorage.class).getTexts().translate(key),
                () -> this.user().get(GameSessionStorage.class).getBedrockBaseGameVersion(),
                stack -> this.stackingAuxiliary(stack), this::bedrockItemStack, this::itemPrimaryName,
                (key, value) -> this.user().get(ResourcePackStorage.class).getTexts().formatInteger(key, value)));
    }

    private ItemNameContext itemNameContext() {
        return new ItemNameContext((block, metadata) -> this.user().get(BlockStateRewriter.class).blockItemNameKey(block, metadata),
                key -> this.user().get(ResourcePackStorage.class).getTexts().translate(key),
                () -> this.user().get(GameSessionStorage.class).getBedrockBaseGameVersion());
    }

    public Item[] javaItems(final BedrockItem[] bedrockItems) {
        final Item[] javaItems = new Item[bedrockItems.length];
        for (int i = 0; i < bedrockItems.length; i++) {
            javaItems[i] = this.javaItem(bedrockItems[i]);
        }
        return javaItems;
    }

    public BedrockItem bedrockItem(final Item javaItem) {
        throw new UnsupportedOperationException(
                "Translating Java items to Bedrock is not yet supported");
    }

    public CreativeCatalog creativeCatalog() {
        return this.creativeCatalog;
    }

    public CreativeCatalog.CollectionSource creativeCollectionSource(
            final ToIntFunction<BedrockItem> evaluation) {
        return this.creativeCatalog.collectionSource(evaluation, this::matchesStackIdentity);
    }

    public CreativeInventoryModel creativeInventoryModel(final ToIntBiFunction<CreativeInventoryModel.View, BedrockItem> evaluation) {
        return new CreativeInventoryModel(this.creativeCatalog, evaluation, this::matchesStackIdentity);
    }

    public PlayerRecipeModel playerRecipeModel(final Container owner, final boolean filtering, final boolean includeCursor, final byte[] query) {
        return new PlayerRecipeModel(this, this.user().get(CraftingDataTracker.class), owner, filtering, includeCursor, query);
    }

    public PlayerRecipeModel playerRecipeModel(final PlayerRecipeContext context, final boolean filtering,
                                               final boolean includeCursor, final byte[] query) {
        return new PlayerRecipeModel(this, this.user().get(CraftingDataTracker.class), context, filtering, includeCursor, query);
    }

    public void setCreativeCatalog(final List<CreativeCatalog.Group> groups,
                                   final List<CreativeCatalog.Entry> entries) {
        this.creativeCatalog = new CreativeCatalog(groups, entries, this.registry);
    }

    public BedrockItem[] bedrockItems(final Item[] javaItems) {
        final BedrockItem[] bedrockItems = new BedrockItem[javaItems.length];
        for (int i = 0; i < javaItems.length; i++) {
            bedrockItems[i] = this.bedrockItem(javaItems[i]);
        }
        return bedrockItems;
    }

    public Map<String, Integer> getItems() {
        return this.items;
    }

    public String itemIdentifier(final int id) {
        return this.registry.identifier(id);
    }

    public String itemIdentifier(final BedrockItem item) {
        return this.registry.identifier(item);
    }

    public boolean isBundle(final BedrockItem item) {
        return item != null && !item.isEmpty() && CustomItemTags.BUNDLE.equals(
                BedrockProtocol.MAPPINGS.getBedrockCustomItemTags().get(this.registry.identifier(item)));
    }

    @Override
    public BedrockItem createNetworkItem(final int identifier, final short metadata, final byte amount, final int runtimeId) {
        final BlockStateRewriter blocks = this.user().get(BlockStateRewriter.class);
        final ItemStackHeader.Block runtime = runtimeId != 0 && blocks.blockState(runtimeId) != null
                ? this.stackBlock(blocks, runtimeId) : null;
        return this.registry.createNetworkItem(identifier, metadata, amount, runtime,
                (definition, auxiliary) -> this.associatedBlock(blocks, definition, auxiliary));
    }

    public BedrockItem createRecipeResult(final int identifier, final short metadata, final byte amount, final int runtimeId) {
        final BlockStateRewriter blocks = this.user().get(BlockStateRewriter.class);
        final ItemStackHeader.Block runtime = runtimeId != 0 && blocks.blockState(runtimeId) != null
                ? this.stackBlock(blocks, runtimeId) : null;
        return this.registry.createRecipeResult(identifier, metadata, amount, runtime,
                (definition, auxiliary) -> this.associatedBlock(blocks, definition, auxiliary));
    }

    public BedrockItem createDefinitionItem(final NativeItemDefinitions.Definition<?> definition, final int metadata, final int amount) {
        final var blocks = this.user().get(BlockStateRewriter.class);
        return this.registry.createDefinitionItem(definition, metadata, amount,
                (selected, auxiliary) -> this.associatedBlock(blocks, selected, auxiliary));
    }

    /** The native preview constructor chooses an actual Block before the ordinary Item branch. */
    public BedrockItem createRecipePreview(final ItemRecipeDescriptor descriptor, final int amount) {
        final var blocks = this.user().get(BlockStateRewriter.class);
        final var block = this.associatedBlock(blocks, descriptor.definition(), descriptor.metadata());
        if (block == null) {
            return this.createDefinitionItem(descriptor.definition(), descriptor.metadata(), amount);
        }
        return block.numericItemId() == null ? BedrockItem.empty()
                : this.registry.createNetworkItem(block.numericItemId(), (short) 0, (byte) Math.max(0, amount), block,
                        (definition, auxiliary) -> this.associatedBlock(blocks, definition, auxiliary));
    }

    public BedrockItem createNamedItem(final String name, final int metadata, final int amount) {
        final var blocks = this.user().get(BlockStateRewriter.class);
        return this.registry.createNamedItem(name, metadata, amount,
                (selected, auxiliary) -> this.associatedBlock(blocks, selected, auxiliary));
    }

    private ItemStackHeader.Block associatedBlock(final BlockStateRewriter blocks, final NativeItemDefinitions.Definition<?> definition,
                                                  final short auxiliary) {
        final String associatedName = this.registry.associatedBlock(definition);
        if (associatedName == null) {
            return null;
        }
        final var state = blocks.blockItemState(associatedName, auxiliary);
        if (state == null) {
            throw new IllegalArgumentException("Missing native auxiliary conversion for associated block " + associatedName);
        }
        return this.stackBlock(blocks, blocks.registeredRuntimeId(state));
    }

    private ItemStackHeader.Block stackBlock(final BlockStateRewriter blocks, final int runtimeId) {
        final var descriptor = blocks.blockItemRecipeDescriptor(runtimeId);
        return new ItemStackHeader.Block(runtimeId, blocks.blockItemNumericId(runtimeId),
                descriptor != null ? descriptor.auxiliary() : null);
    }

    @Override
    public ItemRecipeKey recipeKey(final BedrockItem item) {
        return this.registry.recipeKey(item, item != null && item.hasBlockState()
                ? this.user().get(BlockStateRewriter.class).blockItemRecipeDescriptor(item.blockRuntimeId()) : null);
    }

    public ItemRecipeDescriptor recipeDescriptor(final BedrockItem item) {
        return this.registry.recipeDescriptor(item, item != null && item.hasBlockState()
                ? this.user().get(BlockStateRewriter.class).blockItemRecipeDescriptor(item.blockRuntimeId()) : null);
    }

    public NativeRecipeCounter.Result countRecipeInputs(final NativeRecipeCounter.Recipe recipe,
                                                        final Container owner, final boolean includeCursor) {
        return NativeRecipeCounter.count(recipe,
                this.user().get(InventoryTracker.class).craftingSources(owner, includeCursor),
                item -> {
                    final ItemRecipeKey key = this.recipeKey(item);
                    return key != null ? key.descriptorHash() : 0;
                });
    }

    /** The recipe owner supplies a lazy output lookup and its retained selected stack. */
    public int playerRecipeAvailability(final Supplier<List<NativeRecipeCounter.Candidate>> candidates,
                                        final BedrockItem output, final BedrockItem selectedOutput,
                                        final Container owner, final boolean filtering, final boolean includeCursor) {
        return this.playerRecipeAvailability(candidates, output, selectedOutput,
                PlayerRecipeContext.forContainer(this.user(), owner), filtering, includeCursor);
    }

    public int playerRecipeAvailability(final Supplier<List<NativeRecipeCounter.Candidate>> candidates,
                                        final BedrockItem output, final BedrockItem selectedOutput,
                                        final PlayerRecipeContext owner, final boolean filtering, final boolean includeCursor) {
        if (!this.isValidRecipeOutput(output)) {
            return 3;
        }
        return NativeRecipeCounter.availability(true, owner.workbench(), filtering,
                candidates.get(), () -> owner.sources(includeCursor),
                item -> {
                    final ItemRecipeKey key = this.recipeKey(item);
                    return key != null ? key.descriptorHash() : 0;
                }, () -> this.matchesStackQuery(selectedOutput, output));
    }

    public boolean isValidRecipeOutput(final BedrockItem output) {
        return !this.registry.isEmpty(output);
    }

    /** Count already resolved ordinary descriptors. Wire names, tags and Molang need their own resolution. */
    public NativeRecipeCounter.Result countResolvedRecipeInputs(final List<ItemRecipeKey> ingredients,
                                                                final Container owner, final boolean includeCursor) {
        // Null entries retain empty ingredient positions.
        final List<ItemRecipeKey> snapshot = Collections.unmodifiableList(new ArrayList<>(ingredients));
        return this.countRecipeInputs(new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return snapshot.size();
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return snapshot.get(index) == null;
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return ItemRewriter.this.matchesResolvedRecipeIngredient(snapshot.get(index), item);
            }
        }, owner, includeCursor);
    }

    public boolean matchesResolvedRecipeIngredient(final ItemRecipeKey ingredient, final BedrockItem source) {
        final var definition = ingredient != null ? this.registry.definition((short) ingredient.identifier()) : null;
        final String association = definition != null
                ? this.registry.associatedBlock(definition) : null;
        return RecipeIngredientMatcher.matches(ingredient, source, this::recipeKey, auxiliary -> association != null
                ? this.user().get(BlockStateRewriter.class).blockItemState(association, (short) auxiliary) : null);
    }

    /** The caller supplies the complete native registry context, including complex alias membership. */
    public NativeRecipeCounter.Result countResolvedRecipeInputs(final List<NativeRecipeDescriptor> ingredients,
                                                                final NativeRecipeDescriptor.Registry registry,
                                                                final Container owner, final boolean includeCursor) {
        final List<NativeRecipeDescriptor> snapshot = List.copyOf(ingredients);
        return this.countRecipeInputs(new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return snapshot.size();
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return snapshot.get(index).isEmpty(registry);
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return snapshot.get(index).matchesSource(item, registry, ItemRewriter.this::recipeDescriptor);
            }
        }, owner, includeCursor);
    }

    public boolean matchesRecipeItem(final String identifier, final int metadata, final BedrockItem item) {
        if (item == null) {
            return false;
        }
        final var context = new NativeRecipeRegistry(this.registry, this.user().get(BlockStateRewriter.class));
        return NativeRecipeDescriptor.resolveName(identifier, metadata, context).matchesStack(item, context, this::recipeDescriptor);
    }

    public boolean matchesRecipeTag(final String name, final BedrockItem item) {
        if (item == null || item.isEmpty()) {
            return false;
        }
        final var context = new NativeRecipeRegistry(this.registry, this.user().get(BlockStateRewriter.class));
        return NativeRecipeDescriptor.resolveTag(name, context).matchesStack(item, context, this::recipeDescriptor);
    }

    public boolean matchesRecipeMolang(final String expression, final BedrockItem item) {
        if (item == null || item.isEmpty()) {
            return false;
        }
        final var context = new NativeRecipeRegistry(this.registry, this.user().get(BlockStateRewriter.class));
        return NativeRecipeDescriptor.resolveMolang(expression).matchesStack(item, context, this::recipeDescriptor);
    }

    /** Compare an already constructed recipe input through its concrete descriptor. */
    public boolean matchesRecipeStack(final BedrockItem queryItem, final BedrockItem candidateItem) {
        final ItemRecipeKey query = this.recipeKey(queryItem);
        final ItemRecipeKey candidate = this.recipeKey(candidateItem);
        if (query == null || candidate == null) {
            return false;
        }
        final var definition = this.registry.definition((short) query.identifier());
        final String association = definition != null
                ? this.registry.associatedBlock(definition) : null;
        final BlockStateRewriter blocks = this.user().get(BlockStateRewriter.class);
        return query.matches(candidate, auxiliary -> association != null
                ? blocks.blockItemState(association, (short) auxiliary) : null);
    }

    public ItemRegistry getItemRegistry() {
        return this.registry;
    }

    public NativeStoragePolicy nativeStoragePolicy(final BedrockItem item) {
        return this.registry.storagePolicy(item, new NativeRecipeRegistry(this.registry, this.user().get(BlockStateRewriter.class)), null);
    }

    /** Match network-loaded stack queries while their connection registry remains current. */
    public boolean matchesStackQuery(final BedrockItem query, final BedrockItem candidate) {
        if (!this.registry.sameItem(query, candidate)) {
            return false;
        }
        final var blocks = this.user().get(BlockStateRewriter.class);
        return NativeItemStackMatcher.matches(query, candidate, blocks::blockState, blocks::restrictionBlocks);
    }

    /** Catalog identity ignores root quantity; zero-quantity native group icons still have a definition. */
    public boolean matchesStackIdentity(final BedrockItem query, final BedrockItem candidate) {
        if (!this.registry.sameItem(query, candidate)) {
            return false;
        }
        final var blocks = this.user().get(BlockStateRewriter.class);
        return NativeItemStackMatcher.matchesIdentity(query, candidate, blocks::blockState, blocks::restrictionBlocks);
    }

    /** Output lookup compares the exact defined Item and selected auxiliary before stack identity. */
    public RecipeOutputKey recipeOutputKey(final BedrockItem item) {
        final var definition = this.registry.definition(item);
        if (definition == null) {
            return null;
        }
        final Short auxiliary = this.stackingAuxiliary(item);
        return auxiliary != null ? new RecipeOutputKey(definition, auxiliary) : null;
    }

    /** Registration reconstructs a count-one key, including associated-block resolution and metadata normalization. */
    public RecipeOutputKey recipeOutputRegistrationKey(final BedrockItem output) {
        final RecipeOutputKey key = this.recipeOutputKey(output);
        return key != null ? this.recipeOutputKey(this.createDefinitionItem(this.registry.definition(output), key.metadata(), 1)) : null;
    }

    public boolean canMerge(final BedrockItem source, final BedrockItem destination) {
        if (destination == null || destination.isEmpty() || !this.registry.sameDefinition(source, destination)) {
            return false;
        }
        final var properties = this.registry.stackingProperties(destination);
        return NativeItemStacking.canMerge(source, destination, properties,
                this::stackingAuxiliary, this.user().get(BlockStateRewriter.class)::restrictionBlocks);
    }

    private Short stackingAuxiliary(final BedrockItem item) {
        if (!item.hasBlockState() || item.data() == Short.MAX_VALUE) {
            return item.data();
        }
        final var block = this.user().get(BlockStateRewriter.class).blockItemRecipeDescriptor(item.blockRuntimeId());
        return block == null ? null : block.auxiliary();
    }

    public int maxStackSize(final BedrockItem item) {
        if (item == null || item.isEmpty()) {
            return 64;
        }
        final var properties = this.registry.stackingProperties(item);
        return properties == null ? 0 : properties.maximum();
    }

    public ItemCookingProperties cookingProperties(final BedrockItem item) {
        if (item == null || item.isEmpty()) {
            return ItemCookingProperties.NONE;
        }
        return this.registry.cookingProperties(item);
    }

    public Set<String> getComponentItems() {
        return this.componentItems;
    }

    public Type<BedrockItem> itemType() {
        return this.itemType;
    }

    public Type<BedrockItem> recipeResultType() {
        return this.recipeResultType;
    }

    public Type<BedrockItem[]> recipeResultArrayType() {
        return this.recipeResultArrayType;
    }

    public Type<BedrockItem> optionalItemType() {
        return this.optionalItemType;
    }

    public Type<BedrockItem[]> itemArrayType() {
        return this.itemArrayType;
    }

    public Type<BedrockItem> newItemType() {
        return this.newItemType;
    }

    public Type<BedrockItem> optionalNewItemType() {
        return this.optionalNewItemType;
    }

    public Type<BedrockItem[]> newItemArrayType() {
        return this.newItemArrayType;
    }

    public Type<BedrockItem> stackRequestResultType() {
        return this.stackRequestResultType;
    }

    public interface NbtRewriter {

        void toJava(final UserConnection user, final BedrockItem bedrockItem, final Item javaItem);
    }

}
