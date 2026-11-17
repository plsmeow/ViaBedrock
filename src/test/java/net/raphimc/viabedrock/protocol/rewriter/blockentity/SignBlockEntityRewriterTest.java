package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SignBlockEntityRewriterTest {

    private static final int BLACK = 0xFF000000;
    private static final int BLUE = 0xFF003CFF;

    @Test
    void undyedSignsKeepFormattingColorsAcrossLines() {
        final ListTag<?> messages = frontMessages("§cRed line\nplain second\n§rnormal", BLACK);
        assertEquals(Set.of("#FF5555"), colors(messages.get(0)));
        // PersistFormatting carries the color to the next line until a reset, as on Bedrock.
        assertEquals(Set.of("#FF5555"), colors(messages.get(1)));
        assertEquals(Set.of("#000000"), colors(messages.get(2)));
    }

    @Test
    void dyedSignsReplaceFormattingColorsWithTheDyeColor() {
        final ListTag<?> messages = frontMessages("blue\n§eyellow code", BLUE);
        assertEquals(Set.of("#003CFF"), colors(messages.get(0)));
        assertEquals(Set.of("#003CFF"), colors(messages.get(1)));
    }

    private static ListTag<?> frontMessages(final String text, final int color) {
        final CompoundTag front = new CompoundTag();
        front.putString("Text", text);
        front.putInt("SignTextColor", color);
        front.putByte("IgnoreLighting", (byte) 0);
        front.putByte("PersistFormatting", (byte) 1);
        final CompoundTag sign = new CompoundTag();
        sign.putString("id", "Sign");
        sign.put("FrontText", front);
        final var java = new SignBlockEntityRewriter().toJava(null, new BedrockBlockEntity(new BlockPosition(0, 0, 0), sign));
        return java.tag().getCompoundTag("front_text").getListTag("messages");
    }

    private static Set<String> colors(final Tag tag) {
        final Set<String> colors = new HashSet<>();
        collect(tag, colors);
        return colors;
    }

    private static void collect(final Tag tag, final Set<String> colors) {
        if (tag instanceof CompoundTag compound) {
            if (compound.get("color") instanceof StringTag color && !compound.getString("text", "").isEmpty()) {
                colors.add(color.getValue().toUpperCase().startsWith("#") ? color.getValue().toUpperCase() : color.getValue());
            }
            compound.values().forEach(child -> collect(child, colors));
        } else if (tag instanceof ListTag<?> list) {
            list.forEach(child -> collect(child, colors));
        }
    }

}
