package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import io.netty.buffer.Unpooled;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommandBlockEditTest {

    @Test
    void commandScreenRoundTripsOpeningAndClosingTheSameWindow() {
        for (final boolean open : new boolean[]{true, false}) {
            final CommandBlockOpen message = new CommandBlockOpen(open, (byte) 7,
                    open ? new BlockPosition(-14, 96, 28) : null);
            final var buffer = Unpooled.buffer();
            try {
                CommandBlockOpen.TYPE.write(buffer, message);
                assertEquals(message, CommandBlockOpen.TYPE.read(buffer));
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void preservesNativeSettingsAcrossEveryModeAndFlagCombination() {
        final var random = new Random(2193);
        for (int mode = 0; mode < 3; mode++) {
            for (int flags = 0; flags < 16; flags++) {
                final var edit = new CommandBlockEdit(new BlockPosition(random.nextInt(-30_000_000, 30_000_001), random.nextInt(-2048, 2048), random.nextInt(-30_000_000, 30_000_001)),
                        "", mode, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0,
                        random.nextInt(Integer.MAX_VALUE), (flags & 8) != 0);
                final var buffer = Unpooled.buffer();
                try {
                    CommandBlockEdit.TYPE.write(buffer, edit);
                    assertEquals(edit, CommandBlockEdit.TYPE.read(buffer));
                    assertEquals(0, buffer.readableBytes());
                } finally {
                    buffer.release();
                }
            }
        }
    }

    @Test
    void rejectsInvalidSettingsAndTrailingFields() {
        final var position = new BlockPosition(0, 64, 0);
        assertThrows(IllegalArgumentException.class, () -> new CommandBlockEdit(position, "", -1, false, false, false, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new CommandBlockEdit(position, "", 3, false, false, false, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new CommandBlockEdit(position, "", 0, false, false, false, -1, false));
        final var buffer = Unpooled.buffer();
        try {
            CommandBlockEdit.TYPE.write(buffer, new CommandBlockEdit(position, "", 0, false, false, false, 0, true));
            buffer.writeByte(1);
            assertThrows(IllegalArgumentException.class, () -> CommandBlockEdit.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
