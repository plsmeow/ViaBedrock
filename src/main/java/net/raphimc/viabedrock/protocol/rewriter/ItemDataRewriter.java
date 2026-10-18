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

import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.api.minecraft.item.data.BlockStateProperties;
import com.viaversion.viaversion.api.minecraft.item.data.BannerPatternLayer;
import net.raphimc.viabedrock.protocol.data.enums.DyeColor;
import net.raphimc.viabedrock.protocol.data.generated.java.RegistryKeys;
import com.viaversion.viaversion.api.minecraft.item.data.DyedColor;
import com.viaversion.viaversion.api.minecraft.item.data.Enchantments;
import com.viaversion.viaversion.api.minecraft.item.data.EnumTypes;
import com.viaversion.viaversion.api.minecraft.item.data.FilterableComponent;
import com.viaversion.viaversion.api.minecraft.item.data.FilterableString;
import com.viaversion.viaversion.api.minecraft.item.data.Instrument1_21_2;
import com.viaversion.viaversion.api.minecraft.item.data.PotionContents;
import com.viaversion.viaversion.api.minecraft.item.data.PotionEffect;
import com.viaversion.viaversion.api.minecraft.item.data.PotionEffectData;
import com.viaversion.viaversion.api.minecraft.item.data.WritableBook;
import com.viaversion.viaversion.api.minecraft.item.data.WrittenBook;
import com.viaversion.viaversion.api.minecraft.item.data.trim.ArmorTrim26_3;
import com.viaversion.viaversion.util.Key;
import com.viaversion.viaversion.libs.mcstructs.text.utils.TextUtils;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.util.RegistryUtil;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.Enchant_Type;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FireworkData;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.model.ItemAnimationData;
import net.raphimc.viabedrock.api.model.NativeItemStackData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Level;

public final class ItemDataRewriter {

    public static final String BEDROCK_STACK_TAG = "viabedrock:item_stack";
    public static final String BEDROCK_IDENTIFIER_TAG = "viabedrock:item_identifier";
    public static final String BEDROCK_ANIMATION_TAG = "viabedrock:item_animation";
    public static final String BEDROCK_USE_DURATION_TAG = "viabedrock:item_use_duration";
    public static final String BEDROCK_AIR_USE_TAG = "viabedrock:item_air_use";
    public static final String BEDROCK_USE_RELEASE_TAG = "viabedrock:item_use_release";

    private static final Set<String> DYED_LEATHER_ARMOR_ITEMS = Set.of(
            "minecraft:leather_helmet", "minecraft:leather_chestplate",
            "minecraft:leather_leggings", "minecraft:leather_boots");

    static void applyJavaOverride(final CompoundTag override, final StructuredDataContainer data, final CompoundTag registries) {
        final PotionContents potionContents = potionContents(override);
        if (potionContents != null) {
            data.set(StructuredDataKey.POTION_CONTENTS1_21_2, potionContents);
        }

        final BlockStateProperties blockState = blockStateProperties(override.getCompoundTag("BlockStateTag"));
        if (blockState != null) {
            data.set(StructuredDataKey.BLOCK_STATE, blockState);
        }

        if (override.get("instrument") instanceof StringTag instrument) {
            final CompoundTag instrumentRegistry = registries.getCompoundTag("minecraft:instrument");
            final int instrumentId = registryIndex(instrumentRegistry, instrument.getValue());
            if (instrumentId >= 0) {
                data.set(StructuredDataKey.INSTRUMENT26_1, Holder.<Instrument1_21_2>of(instrumentId));
            }
        }
    }

    static Tag[] itemLore(final CompoundTag display) {
        return itemLore(display, Function.identity());
    }

    static Tag[] itemLore(final CompoundTag display, final Function<String, String> translator) {
        if (!(display.get("Lore") instanceof ListTag<?> lore)) {
            return null;
        }
        final List<Tag> lines = new ArrayList<>();
        for (final Tag entry : lore) {
            final String text = entry instanceof StringTag value ? TextUtil.resolveRawText(value.getValue(), translator) : "";
            // Each native entry starts purple and italic. Split after parsing so
            // formatting carries across embedded LF without leaking to the next entry.
            for (final var line : TextUtils.split(TextUtil.stringToTextComponent("§5§o" + text), "\n", false)) {
                lines.add(TextUtil.textComponentToNbt(line));
            }
        }
        return lines.toArray(Tag[]::new);
    }

    static PotionContents potionContents(final CompoundTag override) {
        Integer potion = null;
        if (override.get("Potion") instanceof StringTag potionTag) {
            final int id = enumIndex(EnumTypes.POTION.keys(), potionTag.getValue());
            if (id >= 0) {
                potion = id;
            }
        }

        final Integer customColor = override.get("CustomPotionColor") instanceof NumberTag color ? color.asInt() : null;
        final List<PotionEffect> effects = new ArrayList<>();
        if (override.get("custom_potion_effects") instanceof ListTag<?> customEffects) {
            for (Tag effectTag : customEffects) {
                if (!(effectTag instanceof CompoundTag effect) || !(effect.get("id") instanceof StringTag idTag)) {
                    continue;
                }
                final int effectId = enumIndex(EnumTypes.MOB_EFFECT.keys(), idTag.getValue());
                if (effectId < 0) {
                    continue;
                }
                final int amplifier = effect.get("amplifier") instanceof NumberTag value ? value.asInt() : 0;
                final int duration = effect.get("duration") instanceof NumberTag value ? value.asInt() : 0;
                final boolean ambient = effect.get("ambient") instanceof NumberTag value && value.asByte() != 0;
                final boolean showParticles = !(effect.get("show_particles") instanceof NumberTag value) || value.asByte() != 0;
                final boolean showIcon = !(effect.get("show_icon") instanceof NumberTag value) || value.asByte() != 0;
                effects.add(new PotionEffect(effectId, new PotionEffectData(amplifier, duration, ambient, showParticles, showIcon, null)));
            }
        }

        return potion == null && customColor == null && effects.isEmpty()
                ? null : new PotionContents(potion, customColor, effects.toArray(PotionEffect[]::new));
    }

    static BlockStateProperties blockStateProperties(final CompoundTag blockState) {
        if (blockState == null || blockState.isEmpty()) {
            return null;
        }
        final Map<String, String> properties = new HashMap<>();
        for (Map.Entry<String, Tag> entry : blockState.entrySet()) {
            if (entry.getValue() instanceof StringTag string) {
                properties.put(entry.getKey(), string.getValue());
            } else if (entry.getValue() instanceof NumberTag number) {
                properties.put(entry.getKey(), Integer.toString(number.asInt()));
            }
        }
        return properties.isEmpty() ? null : new BlockStateProperties(properties);
    }

    static int registryIndex(final CompoundTag registry, final String identifier) {
        if (registry == null) {
            return -1;
        }
        int index = 0;
        for (String key : registry.keySet()) {
            if (Key.of(key).equals(Key.of(identifier))) {
                return index;
            }
            index++;
        }
        return -1;
    }

    private static int enumIndex(final Key[] keys, final String identifier) {
        final Key key = Key.of(identifier);
        for (int index = 0; index < keys.length; index++) {
            if (keys[index].equals(key)) {
                return index;
            }
        }
        return -1;
    }

    static WritableBook writableBook(final CompoundTag bedrockTag) {
        if (!(bedrockTag.get("pages") instanceof ListTag<?> pages)) {
            return null;
        }
        final FilterableString[] javaPages = new FilterableString[Math.min(pages.size(), 100)];
        for (int index = 0; index < javaPages.length; index++) {
            final Tag page = pages.get(index);
            final String text = page instanceof CompoundTag content ? content.getString("text", "") : "";
            javaPages[index] = new FilterableString(text, null);
        }
        return new WritableBook(javaPages);
    }

    static WrittenBook writtenBook(final CompoundTag bedrockTag) {
        if (!(bedrockTag.get("pages") instanceof ListTag<?> pages)) {
            return null;
        }
        final FilterableComponent[] javaPages = new FilterableComponent[Math.min(pages.size(), 100)];
        for (int index = 0; index < javaPages.length; index++) {
            final Tag page = pages.get(index);
            final String text = page instanceof CompoundTag content ? content.getString("text", "") : "";
            javaPages[index] = new FilterableComponent(TextUtil.stringToNbt(text), null);
        }
        final FilterableString title = new FilterableString(bedrockTag.getString("title", ""), null);
        final int generation = bedrockTag.get("generation") instanceof NumberTag value
                ? Math.max(0, Math.min(value.asInt(), 3)) : 0;
        return new WrittenBook(title, bedrockTag.getString("author", ""), generation, javaPages, true);
    }

    static Item[] chargedProjectiles(final CompoundTag bedrockTag, final Function<CompoundTag, Item> convert) {
        final CompoundTag charged = bedrockTag == null ? null : bedrockTag.getCompoundTag("chargedItem");
        if (charged == null || charged.getByte("Count") == 0) {
            return new Item[0];
        }
        // Native stores one arrow or offhand rocket. Only these ammunition types
        // reach the nested item converter; charged crossbows cannot recurse.
        final String identifier = charged.getString("Name", "");
        if (!identifier.equals("minecraft:arrow") && !identifier.equals("minecraft:firework_rocket")) {
            return new Item[0];
        }
        final Item projectile = convert.apply(charged);
        return projectile == null || projectile.isEmpty() ? new Item[0] : new Item[]{projectile};
    }

    /** Auxiliary variants translated by native item data rather than legacy mapping overrides. */
    static boolean hasNativeAuxiliaryValue(final String identifier, final int value) {
        return switch (identifier) {
            case "minecraft:ominous_bottle" -> value >= 0 && value <= 4;
            // Native recipes select the server-applied food effect. Its identity is kept in the stack snapshot.
            case "minecraft:suspicious_stew" -> value >= 0 && value <= 12;
            // The explosion component carries the actual colors; this value is the native creative color index.
            case "minecraft:firework_star" -> value >= 0 && value <= 15;
            // Native item_aliases map legacy dye index 3 to cocoa beans; Geyser servers send that value.
            case "minecraft:cocoa_beans" -> value == 3;
            default -> false;
        };
    }

    /**
     * Native ArmorTrim reads the string Pattern and Material ids from the stack's Trim compound. Vanilla Bedrock
     * ids match the Java registry keys; an id without a Java entry stays native-only.
     */
    static ArmorTrim26_3 armorTrim(final CompoundTag tag, final CompoundTag registries) {
        if (!(tag.get("Trim") instanceof CompoundTag trim)
                || !(trim.get("Material") instanceof StringTag material)
                || !(trim.get("Pattern") instanceof StringTag pattern)) {
            return null;
        }
        final int materialId = registryIndex(registries.getCompoundTag(RegistryKeys.TRIM_MATERIAL), material.getValue());
        final int patternId = registryIndex(registries.getCompoundTag(RegistryKeys.TRIM_PATTERN), pattern.getValue());
        return materialId < 0 || patternId < 0 ? null : new ArmorTrim26_3(Holder.of(materialId), Holder.of(patternId));
    }

    public static BannerPatternLayer[] bannerPatterns(final CompoundTag tag, final CompoundTag registry,
                                                     final Map<String, String> mappings) {
        return bannerPatterns(tag, registry, mappings, false);
    }

    private static BannerPatternLayer[] bannerPatterns(final CompoundTag tag, final CompoundTag registry,
                                                       final Map<String, String> mappings, final boolean shield) {
        final ListTag<CompoundTag> patterns = tag.getListTag("Patterns", CompoundTag.class);
        if (patterns == null) {
            return new BannerPatternLayer[0];
        }
        final List<BannerPatternLayer> result = new ArrayList<>();
        for (int index = 0; index < (shield ? Math.min(6, patterns.size()) : patterns.size()); index++) {
            final CompoundTag layer = patterns.get(index);
            final String code = layer.getString("Pattern", "");
            final String name = shield ? mappings.getOrDefault(code, "minecraft:base") : mappings.get(code);
            final int value = layer.getInt("Color", DyeColor.BLACK.bedrockId());
            final DyeColor color = shield ? DyeColor.getByBedrockId(value & 255, DyeColor.PURPLE) : DyeColor.getByBedrockId(value);
            final int id = name == null ? -1 : registryIndex(registry, name);
            if (id >= 0 && color != null) {
                result.add(new BannerPatternLayer(Holder.of(id), color.javaId()));
            }
        }
        return result.toArray(BannerPatternLayer[]::new);
    }

    // BedrockTag can be null
    public static void handleItem(final UserConnection user, final String identifier, final BedrockItem bedrockItem, final CompoundTag bedrockTag, final Item javaItem) {

        if (identifier.equals("minecraft:ominous_bottle")
                && hasNativeAuxiliaryValue(identifier, bedrockItem.data() & 0xFFFF)) {
            javaItem.dataContainer().set(StructuredDataKey.OMINOUS_BOTTLE_AMPLIFIER, bedrockItem.data() & 0xFFFF);
        }

        if (identifier.equals("minecraft:firework_rocket")) {
            javaItem.dataContainer().set(StructuredDataKey.FIREWORKS,
                    FireworkData.fireworks(bedrockTag == null ? null : bedrockTag.getCompoundTag("Fireworks")));
        } else if (identifier.equals("minecraft:firework_star") && bedrockTag != null
                && bedrockTag.get("FireworksItem") instanceof CompoundTag explosion) {
            javaItem.dataContainer().set(StructuredDataKey.FIREWORK_EXPLOSION, FireworkData.explosion(explosion));
        }

        if (identifier.equals("minecraft:crossbow")) {
            javaItem.dataContainer().set(VersionedTypes.V26_3.structuredDataKeys().chargedProjectiles,
                    chargedProjectiles(bedrockTag, user.get(ItemRewriter.class)::javaItemStack));
        }

        if (bedrockTag != null) {
            if (bedrockTag.get("display") instanceof CompoundTag display) {
                final Tag[] lore = itemLore(display, user.get(ResourcePackStorage.class).getTexts().lookup());
                if (lore != null) {
                    javaItem.dataContainer().set(StructuredDataKey.LORE, lore);
                }
            }

            final ArmorTrim26_3 trim = armorTrim(bedrockTag, BedrockProtocol.MAPPINGS.getJavaRegistries());
            if (trim != null) {
                javaItem.dataContainer().set(StructuredDataKey.TRIM26_3, trim);
            }

            if (identifier.equals("minecraft:banner") || identifier.equals("minecraft:shield")) {
                javaItem.dataContainer().set(StructuredDataKey.BANNER_PATTERNS,
                        bannerPatterns(bedrockTag, BedrockProtocol.MAPPINGS.getJavaRegistries().getCompoundTag(RegistryKeys.BANNER_PATTERN),
                                BedrockProtocol.MAPPINGS.getBedrockToJavaBannerPatterns(), identifier.equals("minecraft:shield")));
                final var patterns = bedrockTag.getListTag("Patterns", CompoundTag.class);
                if (identifier.equals("minecraft:shield") && (bedrockTag.get("Base") instanceof IntTag
                        || patterns != null && !patterns.isEmpty())) {
                    final int base = bedrockTag.getInt("Base", 0);
                    final DyeColor color = DyeColor.getByBedrockId(base == -1 ? 15 : base & 255, DyeColor.PURPLE);
                    javaItem.dataContainer().set(StructuredDataKey.BASE_COLOR, (int) color.javaId());
                }
            }

            if (DYED_LEATHER_ARMOR_ITEMS.contains(identifier)
                    && bedrockTag.get("customColor") instanceof IntTag color) {
                javaItem.dataContainer().set(StructuredDataKey.DYED_COLOR1_21_5,
                        new DyedColor(color.asInt() & 0xFFFFFF));
            }

            if (identifier.equals("minecraft:writable_book")) {
                final WritableBook content = writableBook(bedrockTag);
                if (content != null) {
                    javaItem.dataContainer().set(StructuredDataKey.WRITABLE_BOOK_CONTENT, content);
                }
            } else if (identifier.equals("minecraft:written_book")) {
                final WrittenBook content = writtenBook(bedrockTag);
                if (content != null) {
                    javaItem.dataContainer().set(StructuredDataKey.WRITTEN_BOOK_CONTENT, content);
                }
            }

            if (bedrockTag.get("Damage") instanceof NumberTag durability) {
                javaItem.dataContainer().set(StructuredDataKey.DAMAGE, durability.asInt());
            }

            if (bedrockTag.get("ench") instanceof ListTag<?> enchantments) {

                final StructuredData<Enchantments> enchantmentsData = javaItem.dataContainer().getData(StructuredDataKey.ENCHANTMENTS1_21_5);
                final Enchantments javaEnchantments;
                if (enchantmentsData == null || enchantmentsData.isEmpty()) {
                    javaEnchantments = new Enchantments(true);
                } else {
                    javaEnchantments = enchantmentsData.value();
                }

                if (enchantments.isEmpty()) {
                    javaItem.dataContainer().set(StructuredDataKey.ENCHANTMENT_GLINT_OVERRIDE, true);
                }
                for (Tag enchantment : enchantments) {
                    if (enchantment instanceof CompoundTag compoundTag) {
                        //id and lvl must be a short. Else bedrock defaults to protection (id 0) and lvl 0 (TODO: implement the fallback)
                        if (compoundTag.get("id") instanceof ShortTag idTag && compoundTag.get("lvl") instanceof ShortTag levelTag) {
                            final Enchant_Type bedrockId = Enchant_Type.getByValue(idTag.asInt() & 0xFF);

                            if (bedrockId == null) {
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown enchantment with id " + idTag.asInt() + " and level " + levelTag.asInt());
                                continue;
                            }

                            final int level = bedrockItem.enchantmentLevel(bedrockId);

                            final String javaEnchantmentId = BedrockProtocol.MAPPINGS.getBedrockToJavaEnchantments().get(bedrockId);

                            //Update the java item with the enchantment
                            if (javaEnchantmentId != null) {
                                final CompoundTag enchantmentsRegistry = (CompoundTag) BedrockProtocol.MAPPINGS.getJavaRegistries().get("minecraft:enchantment");
                                final CompoundTag enchantmentEntry = (CompoundTag) enchantmentsRegistry.get(javaEnchantmentId);
                                if (enchantmentEntry == null) {
                                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Enchantment entry is null for enchantment " + javaEnchantmentId);
                                } else {
                                    final int javaId = RegistryUtil.getRegistryIndex(enchantmentsRegistry, enchantmentEntry);
                                    javaEnchantments.add(javaId, level);
                                }
                            } else {
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown enchantment with id " + bedrockId + " and level " + level);
                            }
                        }
                    }
                }

                javaItem.dataContainer().set(StructuredDataKey.ENCHANTMENTS1_21_5, javaEnchantments);
            }

        }
    }

    /** Retain native identity and animation context across Java mappings and proxy connections. */
    static CompoundTag withBedrockItemData(final CompoundTag javaData, final String identifier, final ItemAnimationData animation, final NativeItemStackData nativeStack) {
        return withBedrockItemData(javaData, identifier, animation, nativeStack, false);
    }

    static CompoundTag withBedrockItemData(final CompoundTag javaData, final String identifier, final ItemAnimationData animation,
                                         final NativeItemStackData nativeStack, final boolean retainsAirUse) {
        return withBedrockItemData(javaData, identifier, animation, nativeStack, retainsAirUse, false);
    }

    static CompoundTag withBedrockItemData(final CompoundTag javaData, final String identifier, final ItemAnimationData animation,
                                         final NativeItemStackData nativeStack, final boolean retainsAirUse, final boolean releaseOnStop) {
        final CompoundTag data = javaData == null ? new CompoundTag() : javaData.copy();
        data.putString(BEDROCK_IDENTIFIER_TAG, identifier);
        data.putBoolean(BEDROCK_AIR_USE_TAG, retainsAirUse);
        data.putBoolean(BEDROCK_USE_RELEASE_TAG, releaseOnStop);
        data.put(BEDROCK_STACK_TAG, nativeStack.toTag());
        if (animation.useDurationTicks() != null) {
            data.putInt(BEDROCK_USE_DURATION_TAG, animation.useDurationTicks());
        } else {
            data.remove(BEDROCK_USE_DURATION_TAG);
        }
        final CompoundTag renderData = animation.renderTag();
        if (!renderData.isEmpty()) {
            data.put(BEDROCK_ANIMATION_TAG, renderData);
        } else {
            data.remove(BEDROCK_ANIMATION_TAG);
        }
        return data;
    }

    private ItemDataRewriter() {
    }

}
