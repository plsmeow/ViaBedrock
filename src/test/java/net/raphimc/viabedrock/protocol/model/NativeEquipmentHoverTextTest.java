/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import org.junit.jupiter.api.Test;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class NativeEquipmentHoverTextTest {

    private static final Map<String, String> TEXT = Map.of(
            "enchantment.damage.all", "Sharpness", "enchantment.protect.all", "Protection",
            "enchantment.level.2", "II", "enchantment.level.4", "IV",
            "attribute.name.generic.attackDamage", "Attack Damage", "attribute.name.generic.armor", "Armor",
            "item.dyed", "Dyed");

    @Test
    void emptyAndUnidentifiedSlotsDoNotRequireDefinitionOrComponentLookups() {
        final var rewriter = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        final var empty = mock(BedrockItem.class);
        when(empty.isEmpty()).thenReturn(true);
        assertEquals("", rewriter.itemHoverText(empty));
        verify(rewriter, never()).itemIdentifier(empty);
        final var unknown = mock(BedrockItem.class);
        final var data = stack(9, 2);
        when(unknown.tag()).thenReturn(data);
        doReturn(null).when(rewriter).itemIdentifier(unknown);
        assertNull(rewriter.itemHoverText(unknown));
        data.remove("ench");
        assertEquals("§o§fTitle§r\n§5§oDetails", rewriter.itemHoverText(unknown));
    }

    @Test
    void blockListSectionsFollowTheShowTagsRuleAndRequireBuiltinBlockNames() {
        final var user = mock(UserConnection.class);
        final var rules = mock(GameRulesStorage.class);
        final var blocks = mock(BlockStateRewriter.class);
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(user.get(GameRulesStorage.class)).thenReturn(rules);
        when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        when(resources.getTexts().translate(anyString())).thenAnswer(call -> Map.of("item.canBreak", "Can break:",
                "tile.stone.stone.name", "Stone").getOrDefault(call.getArgument(0), call.getArgument(0)));
        final var rewriter = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        doReturn(user).when(rewriter).user();
        final var item = mock(BedrockItem.class);
        final var data = stack(9, 2);
        data.remove("ench");
        when(item.tag()).thenReturn(data);
        when(item.canBreak()).thenReturn(new String[]{"stone"});
        doReturn(null).when(rewriter).itemIdentifier(item);
        when(blocks.restrictionBlocks(any())).thenReturn(Set.of("minecraft:stone"));
        when(rules.getGameRule("showTags")).thenReturn(true);
        assertEquals("§o§fTitle§r\n§5§oDetails\n\n§7Can break:\n§8Stone§r", rewriter.itemHoverText(item));
        when(rules.getGameRule("showTags")).thenReturn(false);
        assertEquals("§o§fTitle§r\n§5§oDetails", rewriter.itemHoverText(item));
        when(rules.getGameRule("showTags")).thenReturn(true);
        when(blocks.restrictionBlocks(any())).thenReturn(Set.of("pack:custom_block"));
        assertNull(rewriter.itemHoverText(item));
    }

    @Test
    void keepsEnchantmentAndDamageBeforeTheAuthoredLore() {
        final var data = stack(9, 2);
        assertEquals("§o§bTitle§r\n§r§9Sharpness II§r\n§9+6 Attack Damage§r\n§5§oDetails",
                NativeEquipmentHoverText.describe(false, "minecraft:wooden_sword", data, key -> TEXT.getOrDefault(key, key)));
        data.getCompoundTag("display").putString("Name", "§r ");
        assertTrue(NativeEquipmentHoverText.describe(false, "minecraft:diamond_sword", data, Function.identity())
                .startsWith("§o§b§r §r\n§r§9enchantment.damage.all enchantment.level.2§r\n§9+9 "));
        final var entries = data.getListTag("ench", CompoundTag.class);
        final var duplicate = new CompoundTag();
        duplicate.putShort("id", (short) 9);
        duplicate.putShort("lvl", (short) 5);
        entries.add(duplicate);
        assertTrue(NativeEquipmentHoverText.describe(false, "minecraft:wooden_sword", data, key -> TEXT.getOrDefault(key, key))
                .contains("\n§9+6 Attack Damage§r"));
    }

    @Test
    void keepsDyedArmorSectionsAndCurrentLanguageBeforeLore() {
        final var data = stack(0, 4);
        data.putInt("customColor", 65280);
        assertEquals("§o§bTitle§r\n§r§9Protection IV§r§r\n§9+3 Armor§r\n\nDyed\n§5§oDetails",
                NativeEquipmentHoverText.describe(false, "minecraft:leather_chestplate", data, key -> TEXT.getOrDefault(key, key)));
        final String translated = NativeEquipmentHoverText.describe(false, "minecraft:leather_chestplate", data,
                key -> key.equals("item.dyed") ? "Teint" : TEXT.getOrDefault(key, key));
        assertTrue(translated.contains("\n\nTeint\n§5§oDetails"));
        assertNull(NativeEquipmentHoverText.describe(false, "custom:leather_chestplate", data, Function.identity()));
        data.put("Trim", new CompoundTag());
        assertNull(NativeEquipmentHoverText.describe(false, "minecraft:leather_chestplate", data, Function.identity()));
    }

    private static CompoundTag stack(final int id, final int level) {
        final var data = new CompoundTag();
        final var display = new CompoundTag();
        display.putString("Name", "Title");
        final var lore = new ListTag<>(StringTag.class);
        lore.add(new StringTag("Details"));
        display.put("Lore", lore);
        data.put("display", display);
        final var enchantment = new CompoundTag();
        enchantment.putShort("id", (short) id);
        enchantment.putShort("lvl", (short) level);
        final var entries = new ListTag<>(CompoundTag.class);
        entries.add(enchantment);
        data.put("ench", entries);
        return data;
    }

}
