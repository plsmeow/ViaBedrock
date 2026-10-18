package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class DecoratedPotBlockEntityRewriterTest {

    @Test
    void convertsFourBedrockSherdsToJava26SideTemplates() {
        final ListTag<StringTag> bedrockSherds = new ListTag<>(StringTag.class);
        bedrockSherds.add(new StringTag("minecraft:angler_pottery_sherd"));
        bedrockSherds.add(new StringTag("minecraft:brick"));
        bedrockSherds.add(new StringTag("minecraft:archer_pottery_sherd"));
        bedrockSherds.add(new StringTag(""));

        final CompoundTag result = DecoratedPotBlockEntityRewriter.rewriteSherds(bedrockSherds, identifier -> identifier);

        assertEquals("minecraft:angler_pottery_sherd", result.getCompoundTag("back").getString("id"));
        assertFalse(result.contains("left"));
        assertEquals("minecraft:archer_pottery_sherd", result.getCompoundTag("right").getString("id"));
        assertFalse(result.contains("front"));
    }

    @Test
    void ignoresIncompleteSherdData() {
        final ListTag<StringTag> bedrockSherds = new ListTag<>(StringTag.class);
        bedrockSherds.add(new StringTag("minecraft:angler_pottery_sherd"));

        assertNull(DecoratedPotBlockEntityRewriter.rewriteSherds(bedrockSherds, identifier -> identifier));
    }

}
