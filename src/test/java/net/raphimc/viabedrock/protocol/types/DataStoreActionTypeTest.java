/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.protocol.model.DataStoreAction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DataStoreActionTypeTest {

    @Test
    void decodesChangeUpdateAndRemovalFromTheNativeLayout() {
        final ByteBuf input = Unpooled.buffer();
        try {
            input.writeByte(3); // action count
            input.writeByte(1); // change
            string(input, "minecraft");
            string(input, "form_7");
            input.writeIntLE(2); // property update count
            input.writeIntLE(6); // map
            input.writeByte(2);
            string(input, "title");
            input.writeIntLE(4);
            string(input, "Hi");
            string(input, "layout");
            input.writeIntLE(5); // list
            input.writeByte(2);
            input.writeIntLE(2); // int64
            input.writeLongLE(-3);
            input.writeIntLE(0); // null
            input.writeByte(0); // update
            string(input, "minecraft");
            string(input, "form_7");
            string(input, "layout[0]");
            input.writeByte(0); // double
            input.writeDoubleLE(5.5);
            input.writeIntLE(-1); // property update count 0xffffffff
            input.writeIntLE(1);
            input.writeByte(2); // removal
            string(input, "other");

            final DataStoreAction[] actions = BedrockTypes.DATA_STORE_ACTION_ARRAY.read(input);
            assertFalse(input.isReadable());
            assertEquals(List.of(
                    new DataStoreAction.Change("minecraft", "form_7", 2, Map.of("title", "Hi", "layout",
                            Arrays.asList(-3L, null))),
                    new DataStoreAction.Update("minecraft", "form_7", "layout[0]", 5.5, 0xFFFFFFFFL, 1),
                    new DataStoreAction.Removal("other")), List.of(actions));
        } finally {
            input.release();
        }
    }

    @Test
    void encodesTheServerboundUpdateWithoutItsVariantIndex() {
        final ByteBuf output = Unpooled.buffer();
        try {
            BedrockTypes.DATA_STORE_UPDATE.write(output, new DataStoreAction.Update("s", "p", "a", true, 2, 3));
            final byte[] bytes = new byte[output.readableBytes()];
            output.readBytes(bytes);
            // name, property and path strings, value variant 1 (boolean), then two little-endian uint32 counts.
            assertEquals("01730170016101010200000003000000", HexFormat.of().formatHex(bytes));
        } finally {
            output.release();
        }
    }

    private static void string(final ByteBuf buffer, final String value) {
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        buffer.writeByte(bytes.length);
        buffer.writeBytes(bytes);
    }

}
