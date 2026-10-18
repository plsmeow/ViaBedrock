/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.StringTag;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Constructor-owned name dispatch over a concrete descriptor and its unfiltered userdata. */
sealed interface BuiltinItemName permits BuiltinItemName.Fixed, BuiltinItemName.Descriptor, BuiltinItemName.Block, BuiltinItemName.Potion, BuiltinItemName.Arrow, BuiltinItemName.Compound {

    String key(String identifier, Short auxiliaryData, CompoundTag data, ItemNameContext context);

    record Fixed(String value) implements BuiltinItemName {
        @Override
        public String key(final String identifier, final Short auxiliaryData, final CompoundTag data, final ItemNameContext context) {
            return this.value;
        }
    }

    record Descriptor(Kind kind, String description, int variant) implements BuiltinItemName {

        private static final List<String> COLORS = List.of(
                "black", "red", "green", "brown", "blue", "purple", "cyan", "silver", "gray", "pink", "lime", "yellow", "lightBlue", "magenta", "orange", "white");
        private static final List<String> BED_COLORS = List.of(
                "white", "orange", "magenta", "lightBlue", "yellow", "lime", "pink", "gray", "silver", "cyan", "purple", "blue", "brown", "green", "red", "black");
        private static final List<Integer> EXTENDED_COLORS = List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 0, 3, 4, 15);
        private static final List<String> MEDICINES = List.of("blindness", "nausea", "poison", "weakness");
        private static final Set<String> MODERN_DYES = Set.of("minecraft:black_dye", "minecraft:brown_dye", "minecraft:blue_dye", "minecraft:white_dye");
        private static final Map<Integer, String> EXPLORATION_MAPS = Map.ofEntries(
                Map.entry(3, "monument"), Map.entry(4, "mansion"), Map.entry(5, "buried_treasure"),
                Map.entry(7, "village_snowy"), Map.entry(8, "village_taiga"), Map.entry(9, "village_plains"),
                Map.entry(10, "village_savanna"), Map.entry(11, "village_desert"), Map.entry(12, "jungle_temple"),
                Map.entry(13, "swamp_hut"), Map.entry(14, "trial_chambers"), Map.entry(15, "abandoned_camp_bamboo_jungle"),
                Map.entry(16, "abandoned_camp_birch_forest"), Map.entry(17, "abandoned_camp_cherry_grove"),
                Map.entry(18, "abandoned_camp_dappled_forest"), Map.entry(19, "abandoned_camp_extreme_hills_plus_trees"),
                Map.entry(20, "abandoned_camp_flower_forest"), Map.entry(21, "abandoned_camp_pale_garden"),
                Map.entry(22, "abandoned_camp_swampland"), Map.entry(23, "buried_ancient_city"),
                Map.entry(24, "buried_mineshaft"), Map.entry(25, "desert_pyramid"), Map.entry(26, "warm_ocean_ruins"));

        @Override
        public String key(final String identifier, final Short auxiliaryData, final CompoundTag data, final ItemNameContext context) {
            return switch (this.kind) {
                case DYE -> "item.dye." + COLORS.get(this.variant)
                        + (auxiliaryData != null && MODERN_DYES.contains(identifier) ? "_new.name" : ".name");
                case BUCKET -> bucket(this.variant, data);
                case WRITTEN_BOOK -> this.writtenBook(data);
                case EMPTY_MAP -> auxiliaryData != null && auxiliaryData == 2 ? "item.emptyLocatorMap.name" : "item.emptyMap.name";
                case FILLED_MAP -> this.filledMap(auxiliaryData, data);
                case BED -> {
                    final int color = auxiliaryData == null ? 16 : Short.toUnsignedInt(auxiliaryData);
                    yield this.description + '.' + BED_COLORS.get(color < 16 ? color : 10) + ".name";
                }
                case BALLOON -> this.colored(auxiliaryData == null ? -1 : 15 - auxiliaryData);
                case BANNER -> {
                    final Integer type = integer(data, "Type");
                    yield type != null && type != 0 ? type == 1 ? this.description + ".illager_captain.name" : ""
                            : this.colored(auxiliaryData == null ? -1 : Short.toUnsignedInt(auxiliaryData));
                }
                case SHIELD -> {
                    final Integer color = integer(data, "Base");
                    yield data != null && data.contains("Base") ? this.colored(color == null ? 0 : color) : this.description + ".name";
                }
                case MEDICINE -> {
                    final int value = auxiliaryData == null ? 255 : auxiliaryData & 255;
                    yield this.description + '.' + (value < MEDICINES.size() ? MEDICINES.get(value) : "") + ".name";
                }
                case GLOW_STICK, SPARKLER -> {
                    final int color = (auxiliaryData == null ? Short.MAX_VALUE : auxiliaryData) & 31;
                    yield (this.kind == Kind.SPARKLER ? "item.sparkler." : "item.glow_stick.") + COLORS.get(color < 16 ? color : 5) + ".name";
                }
                case BOARD -> "tile.chalkboard." + switch (auxiliaryData == null ? 0 : auxiliaryData & 255) {
                    case 1 -> "twoByOne";
                    case 2 -> "threeByTwo";
                    default -> "oneByOne";
                } + ".name";
            };
        }

        private String colored(final int color) {
            return this.description + '.' + COLORS.get(color >= 0 && color < EXTENDED_COLORS.size() ? EXTENDED_COLORS.get(color) : 5) + ".name";
        }

        private String writtenBook(final CompoundTag data) {
            final String title = (this.variant & 255) == 1 && data != null && data.contains("filteredTitle")
                    ? string(data, "filteredTitle") : string(data, "title");
            return title.isEmpty() ? this.description + ".name" : title;
        }

        private String filledMap(final Short auxiliaryData, final CompoundTag data) {
            final String exploration = EXPLORATION_MAPS.get(auxiliaryData == null ? (int) Short.MAX_VALUE : auxiliaryData.intValue());
            if (exploration != null) {
                return "item.map.exploration." + exploration + ".name";
            }
            final Integer number = integer(data, "map_name_index");
            return data == null ? this.description + ".name" : '%' + this.description + ".name " + (number == null ? 0 : number);
        }

        private static String bucket(final int definitionVariant, final CompoundTag data) {
            final int variant = definitionVariant & 0xFFFF;
            final String name;
            if (!string(data, "CustomName").isEmpty() || (variant == 4 || variant == 12) && !string(data, "BodyID").isEmpty()
                    || variant == 4 && !string(data, "GroupName").isEmpty()) {
                name = "bucketCustomFish";
            } else {
                name = switch (variant) {
                    case 1 -> "milk";
                    case 2 -> "bucketFish";
                    case 3 -> "bucketSalmon";
                    case 4 -> "bucketTropical";
                    case 5 -> "bucketPuffer";
                    case 8 -> "bucketWater";
                    case 10 -> "bucketLava";
                    case 11 -> "bucketPowderSnow";
                    case 12 -> "bucketAxolotl";
                    case 13 -> "bucketTadpole";
                    case 14 -> "bucketSulfurCube";
                    default -> "bucket";
                };
            }
            return "item." + name + ".name";
        }

        private static String string(final CompoundTag data, final String name) {
            return data != null && data.get(name) instanceof StringTag value ? value.getValue() : "";
        }

        private static Integer integer(final CompoundTag data, final String name) {
            return data != null && data.get(name) instanceof IntTag value ? value.asInt() : null;
        }
    }

    record Block(BlockKind kind, String block, String description, String fallback) implements BuiltinItemName {

        @Override
        public String key(final String identifier, final Short auxiliaryData, final CompoundTag data, final ItemNameContext context) {
            final var blockNames = context.blockNames();
            if (this.kind == BlockKind.WOOL) {
                final String name = auxiliaryData == null || auxiliaryData == Short.MAX_VALUE || this.block == null
                        ? null : blockNames.apply(this.block, null);
                return name == null ? this.fallback : name;
            }
            String name = this.block == null || this.kind == BlockKind.SAPLING && auxiliaryData == null
                    ? null : blockNames.apply(this.block, auxiliaryData == null ? Short.MAX_VALUE : auxiliaryData);
            if (this.kind == BlockKind.SAPLING) {
                return name == null ? blockNames.apply("minecraft:sapling", null) : name.isEmpty() ? this.description + ".name" : name;
            }
            if (name == null && this.block != null) {
                name = blockNames.apply(this.block, null);
            }
            if (name == null) {
                name = "";
            }
            return this.kind == BlockKind.LEAVES && name.isEmpty() ? this.description + ".name" : name;
        }
    }

    record Potion(int mode) implements BuiltinItemName {

        public Potion {
            if (mode < 0 || mode > 2) {
                throw new IllegalArgumentException("Invalid native potion item mode");
            }
        }

        @Override
        public String key(final String identifier, final Short auxiliaryData, final CompoundTag data, final ItemNameContext context) {
            final var definition = BuiltinPotionNames.get(auxiliaryData, context.baseGameVersion().get());
            final String description = definition.description();
            final String effect = definition.effect();
            final String content = !description.isEmpty()
                    ? "%potion.prefix." + description + (effect == null ? " %item.potion.name" : " %potion." + effect + ".postfix")
                    : effect == null ? "%item.emptyPotion.name" : "%potion." + effect + ".postfix";
            final String phrase = switch (this.mode) {
                case 1 -> "%potion.prefix.grenade ";
                case 2 -> "%potion.prefix.linger ";
                default -> "";
            } + content;
            if (!phrase.replace("%", "").equals(context.translate().apply(phrase))) {
                return phrase;
            }
            final String fallback = !description.isEmpty() ? description : effect == null ? "emptyPotion" : effect;
            return "%potion." + fallback + switch (this.mode) {
                case 1 -> ".splash.name";
                case 2 -> ".linger.name";
                default -> ".name";
            };
        }
    }

    record Arrow(String description) implements BuiltinItemName {

        @Override
        public String key(final String identifier, final Short auxiliaryData, final CompoundTag data, final ItemNameContext context) {
            if (auxiliaryData != null && auxiliaryData == 0) {
                return this.description + ".name";
            }
            final short potion = (short) ((auxiliaryData == null ? Short.MAX_VALUE : auxiliaryData) - 1);
            final var definition = BuiltinPotionNames.get(potion, context.baseGameVersion().get());
            final String effect = !definition.description().isEmpty() ? definition.description()
                    : definition.effect() == null ? "empty" : definition.effect();
            return "tipped_arrow.effect." + effect;
        }
    }

    record Compound() implements BuiltinItemName {

        private static final List<String> COMPOUNDS = List.of(
                "salt", "sodiumoxide", "sodiumhydroxide",
                "magnesiumnitrate", "ironsulfide", "lithiumhydride",
                "sodiumhydride", "calciumbromide", "magnesiumoxide",
                "sodiumacetate", "luminol", "charcoal",
                "sugar", "aluminumoxide", "borontrioxide",
                "soap", "polyethylene", "garbage",
                "magnesiumsalts", "sulfate", "bariumsulfate",
                "potassiumchloride", "mercuricchloride", "ceriumchloride",
                "tungstenchloride", "calciumchloride", "water",
                "glue", "hypochlorite", "crudeoil",
                "latex", "potassiumiodide", "sodiumfluoride",
                "benzene", "ink", "hydrogenperoxide",
                "ammonia", "sodiumhypochlorite");

        @Override
        public String key(final String identifier, final Short auxiliaryData, final CompoundTag data, final ItemNameContext context) {
            final int value = auxiliaryData == null ? 255 : auxiliaryData & 255;
            return "item.compound." + (value < COMPOUNDS.size() ? COMPOUNDS.get(value) : "") + ".name";
        }
    }

    enum BlockKind {
        BLOCK, LEAVES, WOOL, SAPLING
    }

    enum Kind {
        DYE, BUCKET, WRITTEN_BOOK, EMPTY_MAP, FILLED_MAP, BED, BALLOON, BANNER, SHIELD, MEDICINE, GLOW_STICK, SPARKLER, BOARD
    }

}
