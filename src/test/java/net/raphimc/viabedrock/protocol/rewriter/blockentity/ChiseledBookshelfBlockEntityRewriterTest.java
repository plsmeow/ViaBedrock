package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChiseledBookshelfBlockEntityRewriterTest {

    @Test
    void booksKeepTheirShelfPositionAndEmptySlotsAreOmitted() {
        // The Hive saves every slot with Slot 0, in order: a book in slot 0, empty slots as "minecraft:air", a book in slot 4.
        final ListTag<CompoundTag> bedrock = new ListTag<>(CompoundTag.class);
        for (final String name : new String[]{"minecraft:book", "minecraft:air", "minecraft:air", "minecraft:air", "minecraft:enchanted_book", "minecraft:air"}) {
            final CompoundTag entry = new CompoundTag();
            entry.putString("Name", name);
            entry.putByte("Slot", (byte) 0);
            entry.putByte("Count", (byte) 1);
            bedrock.add(entry);
        }
        final ListTag<CompoundTag> java = ChiseledBookshelfBlockEntityRewriter.rewriteBooks(bedrock, entry -> {
            if (entry.getString("Name").equals("minecraft:air")) {
                return null;
            }
            final CompoundTag item = new CompoundTag();
            item.putString("id", entry.getString("Name"));
            item.putInt("count", 1);
            return item;
        });
        assertEquals(2, java.size());
        assertEquals("minecraft:book", java.get(0).getString("id"));
        assertEquals(0, java.get(0).getByte("Slot"));
        assertEquals("minecraft:enchanted_book", java.get(1).getString("id"));
        assertEquals(4, java.get(1).getByte("Slot"));
    }

}
