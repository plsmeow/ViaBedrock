/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SavedItemStackTest {

    @Test
    void savedLoadingSelectsTheNumericAssociationAndKeepsTheConstructorTailsDistinct() {
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("test:block_collision", 4, false, ItemVersion.Legacy, null)});
        final var context = context(registry);
        final var source = saved("test:block_collision", 3, 1);
        final var instance = SavedItemStack.read(source, context, SavedItemStack.Target.ITEM_INSTANCE);
        final var stack = SavedItemStack.read(source, context, SavedItemStack.Target.ITEM_STACK);
        assertSame(registry.definition(4), instance.definition());
        assertSame(instance.definition(), stack.definition());
        assertEquals(11, instance.blockRuntimeId());
        assertEquals(11, stack.blockRuntimeId());
        assertEquals(3, instance.data());
        assertEquals(0, stack.data());
    }

    @Test
    void aSavedAirEntryIsAnEmptySlot() {
        // The Hive's chiseled bookshelves save empty slots as {Name:"minecraft:air", Count:1, Block:{name:"minecraft:air"}}
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("minecraft:book", 391, false, ItemVersion.Legacy, null)});
        final var air = saved("minecraft:air", 0, 1);
        final var block = new CompoundTag();
        block.putString("name", "minecraft:air");
        block.put("states", new CompoundTag());
        air.put("Block", block);
        assertTrue(SavedItemStack.read(air, context(registry), SavedItemStack.Target.ITEM_STACK).isEmpty());
        assertTrue(SavedItemStack.read(air, context(registry), SavedItemStack.Target.ITEM_INSTANCE).isEmpty());
        assertFalse(SavedItemStack.read(saved("minecraft:book", 0, 1), context(registry), SavedItemStack.Target.ITEM_STACK).isEmpty());
    }

    @Test
    void zeroCountReconstructionClearsTheStackHeaderButKeepsOwnedUserdataAndFlags() {
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("test:coal_collision", 304, false, ItemVersion.Legacy, null)});
        final var source = saved("test:coal_collision", 3, 0);
        source.putByte("WasPickedUp", (byte) 1);
        final var data = new CompoundTag();
        data.putInt("value", 37);
        source.put("tag", data);
        final var instance = SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_INSTANCE);
        final var stack = SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_STACK);
        assertNotNull(instance.definition());
        assertEquals(3, instance.data());
        assertNull(stack.definition());
        assertEquals(0, stack.data());
        assertFalse(stack.hasBlockState());
        assertEquals(data, stack.tag());
        assertNotSame(data, stack.tag());
        assertTrue(stack.wasPickedUp());
        assertEquals(stack, stack.copy());
        assertTrue(stack.copy().wasPickedUp());
        stack.tag().putInt("value", 38);
        assertEquals(37, data.getInt("value"));
    }

    @Test
    void legacyIdsResolveSavedNamesBeforeTheConnectionNumericOwner() {
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("minecraft:charcoal", 257, false, ItemVersion.Legacy, null)});
        final var source = new CompoundTag();
        source.putShort("id", (short) 263);
        source.putShort("Damage", (short) 1);
        source.putByte("Count", (byte) 1);
        final var stack = SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_STACK);
        assertSame(registry.definition("minecraft:apple"), stack.definition());
        assertEquals(0, stack.data());
        source.putInt("Name", 1);
        assertTrue(SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_STACK).isEmpty());
        source.remove("Name");
        source.putInt("Count", 1);
        final var instance = SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_INSTANCE);
        assertSame(stack.definition(), instance.definition());
        assertEquals(0, instance.amount());
    }

    @Test
    void durablePostLoadMovesAuxiliaryOnlyWhenTheUserdataDamageKeyIsAbsent() {
        final var registry = new ItemRegistry(new ItemEntry[0]);
        final var source = saved("minecraft:diamond_sword", 17, 1);
        final var stack = SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_STACK);
        assertEquals(0, stack.data());
        assertEquals(17, stack.tag().getInt("Damage"));
        final var tag = new CompoundTag();
        tag.putString("Damage", "typed-data");
        source.put("tag", tag);
        final var retained = SavedItemStack.read(source, context(registry), SavedItemStack.Target.ITEM_STACK);
        assertEquals(17, retained.data());
        assertEquals(tag, retained.tag());
        assertNotSame(tag, retained.tag());
    }

    private static CompoundTag saved(final String name, final int auxiliary, final int amount) {
        final var source = new CompoundTag();
        source.putString("Name", name);
        source.putShort("Damage", (short) auxiliary);
        source.putByte("Count", (byte) amount);
        return source;
    }

    private static SavedItemStack.Context context(final ItemRegistry registry) {
        return new SavedItemStack.Context() {
            @Override
            public ItemRegistry registry() {
                return registry;
            }

            @Override
            public ItemStackHeader.Block associatedBlock(final NativeItemDefinitions.Definition<?> definition, final short auxiliary) {
                return definition.id() == 4 ? new ItemStackHeader.Block(11, 4, (short) 0) : null;
            }

            @Override
            public ItemStackHeader.Block serializedBlock(final CompoundTag block) {
                throw new AssertionError("This unit fixture has no serialized Block input");
            }

            @Override
            public String blockIdentifier(final ItemStackHeader.Block block) {
                assertEquals(11, block.runtimeId());
                return "minecraft:cobblestone";
            }

            @Override
            public boolean isBlockGroup(final String identifier) {
                return false;
            }
        };
    }

}
