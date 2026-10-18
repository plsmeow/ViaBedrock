/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.mockito.Mockito.*;

class ItemRewriterBlockEntityItemTest {

    @Test
    void storedItemAuxiliaryDataSurvivesContainerAndProjectileDecoding() throws Exception {
        final var items = items();
        final CompoundTag stored = new CompoundTag();
        stored.putString("Name", "minecraft:arrow");
        stored.putByte("Count", (byte) 1);
        final CompoundTag nested = new CompoundTag();
        nested.putInt("customColor", 0x123456);
        stored.put("tag", nested);
        for (short data : new short[]{0, 15, 42, Short.MAX_VALUE}) {
            stored.putShort("Damage", data);
            final BedrockItem decoded = items.bedrockItemStack(stored);
            assertEquals(data == Short.MAX_VALUE ? 0 : data, decoded.data());
            assertEquals(1, decoded.amount());
            assertNotSame(nested, decoded.tag());
            assertEquals(nested, decoded.tag());
            assertEquals(data, stored.getShort("Damage"));
        }
        stored.remove("Damage");
        assertEquals(0, items.bedrockItemStack(stored).data());
    }

    @Test
    void lecternBookKeepsItsPagesWhenReadFromBlockEntity() throws Exception {
        final var items = items();
        final CompoundTag bookData = new CompoundTag();
        final ListTag<CompoundTag> pages = new ListTag<>(CompoundTag.class);
        final CompoundTag firstPage = new CompoundTag();
        firstPage.putString("text", "First page");
        pages.add(firstPage);
        final CompoundTag secondPage = new CompoundTag();
        secondPage.putString("text", "Second page");
        pages.add(secondPage);
        bookData.put("pages", pages);
        final CompoundTag book = new CompoundTag();
        book.putString("Name", "minecraft:writable_book");
        book.putByte("Count", (byte) 1);
        book.put("tag", bookData);

        final BedrockItem item = items.bedrockItemStack(book);

        assertEquals(items.getItemRegistry().definition("minecraft:writable_book").id(), item.identifier());
        assertEquals(1, item.amount());
        assertNotSame(bookData, item.tag());
        assertEquals(bookData, item.tag());
        assertEquals(2, ((ListTag<?>) item.tag().get("pages")).size());
    }

    private static ItemRewriter items() throws Exception {
        final var user = mock(UserConnection.class);
        final var items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        final var field = ItemRewriter.class.getDeclaredField("registry");
        field.setAccessible(true);
        field.set(items, new ItemRegistry(new ItemEntry[0]));
        doReturn(user).when(items).user();
        when(user.get(BlockStateRewriter.class)).thenReturn(mock(BlockStateRewriter.class));
        return items;
    }

}
