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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void signTextStopsAtTheClientsFiveHundredTwelveByteLimit() {
        // Each "§a" code is three UTF-8 bytes, so 170 codes leave room for "ab". A cut two-byte character is dropped.
        final ListTag<?> messages = frontMessages("§a".repeat(170) + "abc\nnext", BLACK);
        assertEquals("ab", text(messages.get(0)));
        assertEquals("", text(messages.get(1)));
        assertEquals("a", text(frontMessages("§a".repeat(170) + "aé", BLACK).get(0)));
    }

    @Test
    void unlitSignsDimColoredTextToHalf() {
        final ListTag<?> undyed = frontText("§cRed\n§rplain", BLACK, false).getListTag("messages");
        assertEquals(Set.of("#802B2B"), colors(undyed.get(0)));
        assertEquals(Set.of("#000000"), colors(undyed.get(1)));
        assertEquals(Set.of("#001E80"), colors(frontText("blue", BLUE, false).getListTag("messages").get(0)));
    }

    @Test
    void facesCarryTheBedrockFlagsThatJavaSignTextCannotExpress() {
        final CompoundTag bedrock = new CompoundTag();
        bedrock.putString("Text", "text");
        bedrock.putByte("IgnoreLighting", (byte) 1);
        bedrock.putByte("HideGlowOutline", (byte) 1);
        bedrock.putByte("PersistFormatting", (byte) 0);
        final CompoundTag fullBright = toJava(bedrock);
        assertFalse(fullBright.getBoolean("has_glowing_text"));
        assertTrue(fullBright.getBoolean(SignBlockEntityRewriter.FULL_BRIGHT_TAG));
        assertFalse(fullBright.getBoolean(SignBlockEntityRewriter.PERSIST_FORMATTING_TAG, true));

        final CompoundTag glowing = frontText("text", BLACK, true);
        assertTrue(glowing.getBoolean("has_glowing_text"));
        assertFalse(glowing.contains(SignBlockEntityRewriter.FULL_BRIGHT_TAG));
        assertFalse(glowing.contains(SignBlockEntityRewriter.PERSIST_FORMATTING_TAG));
    }

    /** Lit faces keep the full colors, so these messages show the color choice alone. */
    private static ListTag<?> frontMessages(final String text, final int color) {
        return frontText(text, color, true).getListTag("messages");
    }

    private static CompoundTag frontText(final String text, final int color, final boolean ignoreLighting) {
        final CompoundTag front = new CompoundTag();
        front.putString("Text", text);
        front.putInt("SignTextColor", color);
        front.putByte("IgnoreLighting", (byte) (ignoreLighting ? 1 : 0));
        front.putByte("PersistFormatting", (byte) 1);
        return toJava(front);
    }

    private static CompoundTag toJava(final CompoundTag front) {
        final CompoundTag sign = new CompoundTag();
        sign.putString("id", "Sign");
        sign.put("FrontText", front);
        final var java = new SignBlockEntityRewriter().toJava(null, new BedrockBlockEntity(new BlockPosition(0, 0, 0), sign));
        return java.tag().getCompoundTag("front_text");
    }

    private static String text(final Tag tag) {
        final StringBuilder text = new StringBuilder();
        collectText(tag, text);
        return text.toString();
    }

    private static void collectText(final Tag tag, final StringBuilder text) {
        if (tag instanceof CompoundTag compound) {
            text.append(compound.getString("text", ""));
            if (compound.get("extra") instanceof ListTag<?> extra) {
                extra.forEach(child -> collectText(child, text));
            }
        } else if (tag instanceof ListTag<?> list) {
            list.forEach(child -> collectText(child, text));
        } else if (tag instanceof StringTag string) {
            text.append(string.getValue());
        }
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
