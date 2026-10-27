/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.types.recipe;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NetworkItemDescriptorTypeTest {

    private final NetworkItemDescriptorType type = new NetworkItemDescriptorType();

    @Test
    void encodesNamedIngredientWithSubtypeAndVarintCount() {
        this.assertWire(
                new ItemDescriptor.ItemNameDescriptor("x", -1, 2),
                new byte[] {1, 4, 'n', 'a', 'm', 'e', 1, 'x', 1, 4});
    }

    @Test
    void encodesTagIngredientWithAuxValue() {
        this.assertWire(
                new ItemDescriptor.ItemTagDescriptor("t", 3),
                new byte[] {1, 8, 'i', 't', 'e', 'm', '_', 't', 'a', 'g',
                            1, 't', (byte) 0xFE, (byte) 0xFF, 3, 6});
    }

    @Test
    void encodesMolangIngredientWithContextVersionAndMaximumCount() {
        this.assertWire(
                new ItemDescriptor.MolangDescriptor("1", 13, 64),
                new byte[] {1, 4, 't', 'a', 'g', 's', 1, '1', (byte) 0xFE, (byte) 0xFF, 3,
                            (byte) 0x80, 1});
    }

    @Test
    void rejectsMolangVersionsThatThePacketContextCannotRepresent() {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            assertThrows(IllegalArgumentException.class, () -> this.type.write(buffer,
                    new ItemDescriptor.MolangDescriptor("1", 2)));
        } finally {
            buffer.release();
        }
    }

    @Test
    void encodesEmptyIngredient() {
        this.assertWire(new ItemDescriptor.InvalidDescriptor(),
                new byte[] {0, (byte) 0xFE, (byte) 0xFF, 3, 2});
    }

    @Test
    void rejectsTruncatedDescriptorMaps() {
        final ByteBuf buffer = Unpooled.wrappedBuffer(new byte[] {2});
        try {
            assertThrows(IndexOutOfBoundsException.class, () -> this.type.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void readsNativeDescriptorMapsWithPrecedenceAndLastDuplicateValues() {
        // Complete protocol-2193 native packet reads produced these ingredient frames.
        final Map<String, ItemDescriptor> cases = Map.of(
                "02046e616d650f746573743a696e6772656469656e74086974656d5f74616708746573743a746167feff0302", new ItemDescriptor.ItemNameDescriptor("test:ingredient", Short.MAX_VALUE),
                "02086974656d5f74616708746573743a746167046e616d650f746573743a696e6772656469656e74feff0302", new ItemDescriptor.ItemNameDescriptor("test:ingredient", Short.MAX_VALUE),
                "03046e616d650f746573743a696e6772656469656e74086974656d5f74616708746573743a74616704746167730131feff0302", new ItemDescriptor.MolangDescriptor("1", 13),
                "0304746167730131086974656d5f74616708746573743a746167046e616d650f746573743a696e6772656469656e74feff0302", new ItemDescriptor.MolangDescriptor("1", 13),
                "020474616773013004746167730131feff0302", new ItemDescriptor.MolangDescriptor("1", 13),
                "020474616773013104746167730130feff0302", new ItemDescriptor.MolangDescriptor("0", 13),
                "010c746573743a756e6b6e6f776e06756e75736564feff0302", new ItemDescriptor.InvalidDescriptor(),
                "01066d6f6c616e670131feff0302", new ItemDescriptor.InvalidDescriptor());
        for (final var entry : cases.entrySet()) {
            final ByteBuf buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(entry.getKey()));
            try {
                assertEquals(entry.getValue(), this.type.read(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void rejectsCountsOutsideTheNativeRecipeRange() {
        for (final int amount : new int[] {-1, 65, 300}) {
            final ByteBuf input = Unpooled.buffer();
            final ByteBuf output = Unpooled.buffer();
            try {
                input.writeBytes(new byte[] {1, 4, 'n', 'a', 'm', 'e', 1, 'x', 0});
                BedrockTypes.VAR_INT.write(input, amount);
                assertThrows(IllegalArgumentException.class, () -> this.type.read(input));
                assertThrows(IllegalArgumentException.class, () -> this.type.write(output,
                        new ItemDescriptor.ItemNameDescriptor("x", 0, amount)));
            } finally {
                input.release();
                output.release();
            }
        }
    }

    private void assertWire(final ItemDescriptor descriptor, final byte[] expected) {
        final ByteBuf input = Unpooled.wrappedBuffer(expected);
        final ByteBuf output = Unpooled.buffer();
        try {
            assertEquals(descriptor, this.type.read(input));
            assertEquals(0, input.readableBytes());
            this.type.write(output, descriptor);
            final byte[] actual = new byte[output.readableBytes()];
            output.readBytes(actual);
            assertArrayEquals(expected, actual);
        } finally {
            input.release();
            output.release();
        }
    }

}
