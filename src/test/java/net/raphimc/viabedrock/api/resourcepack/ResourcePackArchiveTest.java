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
package net.raphimc.viabedrock.api.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.content.ZipContent;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.ZipException;

import static org.junit.jupiter.api.Assertions.*;

class ResourcePackArchiveTest {

    @Test
    void storedDescriptorEntriesPreserveEmbeddedZipSignatures() throws Exception {
        final UUID id = UUID.randomUUID();
        final InMemoryContent inner = new InMemoryContent();
        inner.putJson("manifest.json", manifest(id));
        inner.put("textures/probe.bin", new byte[]{0x50, 0x4B, 7, 8, 0x50, 0x4B, 3, 4});
        final byte[] payload = inner.toZip();
        final byte[] archive = storedWithDescriptor("nested.zip", payload);
        final ZipContent content = new ZipContent(archive);
        assertArrayEquals(payload, content.get("nested.zip"));
        assertEquals(id, new ResourcePack(content).id());
        archive[30 + "nested.zip".length()] ^= 1;
        assertThrows(ZipException.class, () -> new ZipContent(archive));
    }

    /** A non-seekable writer's STORED entry: only its descriptor and central directory know its size. */
    private static byte[] storedWithDescriptor(final String path, final byte[] content) {
        final byte[] name = path.getBytes(StandardCharsets.UTF_8);
        final CRC32 checksum = new CRC32();
        checksum.update(content);
        final int crc = (int) checksum.getValue();
        final ByteBuffer zip = ByteBuffer.allocate(30 + name.length + content.length + 16 + 46 + name.length + 22)
                .order(ByteOrder.LITTLE_ENDIAN);
        zip.putInt(0x04034B50).putShort((short) 20).putShort((short) 8).putShort((short) 0)
                .putInt(0).putInt(0).putInt(0).putInt(0).putShort((short) name.length).putShort((short) 0)
                .put(name).put(content);
        zip.putInt(0x08074B50).putInt(crc).putInt(content.length).putInt(content.length);
        final int directory = zip.position();
        zip.putInt(0x02014B50).putShort((short) 20).putShort((short) 20).putShort((short) 8).putShort((short) 0)
                .putInt(0).putInt(crc).putInt(content.length).putInt(content.length)
                .putShort((short) name.length).putShort((short) 0).putShort((short) 0).putShort((short) 0)
                .putShort((short) 0).putInt(0).putInt(0).put(name);
        final int directorySize = zip.position() - directory;
        zip.putInt(0x06054B50).putShort((short) 0).putShort((short) 0).putShort((short) 1).putShort((short) 1)
                .putInt(directorySize).putInt(directory).putShort((short) 0);
        return zip.array();
    }

    @Test
    void entryThatInflatesPastItsDeclaredSizeIsRejectedWithoutExpandingIt() {
        // The central directory declares one byte, but the deflated data expands past the largest Java array.
        final long expanded = Integer.MAX_VALUE + 1024L;
        assertThrows(ZipException.class, () -> new ZipContent(deflatedWithDeclaredSize("bomb.bin", zeroRun(expanded), 1)));
    }

    /** A fixed-Huffman DEFLATE stream of zeros: one literal, then repeated 258-byte copies at distance one. */
    private static byte[] zeroRun(final long bytes) {
        final long copies = (bytes - 1 + 257) / 258;
        final BitWriter output = new BitWriter((int) (copies * 13 / 8 + 16));
        output.write(0b011, 3); // final block with fixed Huffman codes
        output.writeCode(0b00110000, 8); // literal 0
        for (long copy = 0; copy < copies; copy++) {
            output.writeCode(0b11000101, 8); // length 258
            output.writeCode(0b00000, 5); // distance 1
        }
        output.writeCode(0b0000000, 7); // end of block
        return output.finish();
    }

    private static byte[] deflatedWithDeclaredSize(final String path, final byte[] deflated, final int declaredSize) {
        final byte[] name = path.getBytes(StandardCharsets.UTF_8);
        final CRC32 checksum = new CRC32();
        checksum.update(new byte[declaredSize]);
        final int crc = (int) checksum.getValue();
        final ByteBuffer zip = ByteBuffer.allocate(30 + name.length + deflated.length + 46 + name.length + 22)
                .order(ByteOrder.LITTLE_ENDIAN);
        zip.putInt(0x04034B50).putShort((short) 20).putShort((short) 0).putShort((short) 8)
                .putInt(0).putInt(crc).putInt(deflated.length).putInt(declaredSize).putShort((short) name.length).putShort((short) 0)
                .put(name).put(deflated);
        final int directory = zip.position();
        zip.putInt(0x02014B50).putShort((short) 20).putShort((short) 20).putShort((short) 0).putShort((short) 8)
                .putInt(0).putInt(crc).putInt(deflated.length).putInt(declaredSize)
                .putShort((short) name.length).putShort((short) 0).putShort((short) 0).putShort((short) 0)
                .putShort((short) 0).putInt(0).putInt(0).put(name);
        final int directorySize = zip.position() - directory;
        zip.putInt(0x06054B50).putShort((short) 0).putShort((short) 0).putShort((short) 1).putShort((short) 1)
                .putInt(directorySize).putInt(directory).putShort((short) 0);
        return zip.array();
    }

    @Test
    void archiveWithOnePackDirectoryPreservesRelativeAssets() throws Exception {
        final UUID id = UUID.randomUUID();
        final InMemoryContent content = new InMemoryContent();
        content.putJson("skull_resource_pack/manifest.json", manifest(id));
        content.put("skull_resource_pack/textures/blocks/skull.png", new byte[]{1, 2, 3});
        content.put("skull_resource_pack/subpacks/high/textures/skull.png", new byte[]{4, 5});
        content.put("outside.txt", new byte[]{9});

        final ResourcePack pack = new ResourcePack(new ZipContent(content.toZip()));
        assertEquals(id, pack.id());
        assertArrayEquals(new byte[]{1, 2, 3}, pack.content().get("textures/blocks/skull.png"));
        assertArrayEquals(new byte[]{4, 5}, pack.content().get("subpacks/high/textures/skull.png"));
        assertFalse(pack.content().contains("outside.txt"));
        assertTrue(content.contains("skull_resource_pack/manifest.json"));
    }

    @Test
    void archiveWithMultiplePacksRequiresAnExplicitRootManifest() throws Exception {
        final InMemoryContent content = new InMemoryContent();
        content.putJson("first/manifest.json", manifest(UUID.randomUUID()));
        content.putJson("second/manifest.json", manifest(UUID.randomUUID()));
        assertThrows(RuntimeException.class, () -> new ResourcePack(new ZipContent(content.toZip())));

        final UUID root = UUID.randomUUID();
        content.putJson("manifest.json", manifest(root));
        assertEquals(root, new ResourcePack(new ZipContent(content.toZip())).id());
    }

    @Test
    void windowsArchiveSeparatorsPreserveTextureLookup() throws Exception {
        final InMemoryContent content = new InMemoryContent();
        content.putJson("manifest.json", manifest(UUID.randomUUID()));
        final BufferedImage texture = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        texture.setRGB(0, 0, 0x80123456);
        content.putPngImage("textures\\\\blocks\\\\ruby.png", texture);

        final ResourcePack pack = new ResourcePack(new ZipContent(content.toZip()));
        assertEquals(0x80123456, pack.content().getShortnameImage("textures/blocks/ruby").getImage().getRGB(0, 0));
    }

    private static JsonObject manifest(final UUID id) {
        final JsonObject header = new JsonObject();
        header.addProperty("uuid", id.toString());
        header.addProperty("name", "archive fixture");
        final JsonArray version = new JsonArray();
        version.add(1);
        version.add(0);
        version.add(0);
        header.add("version", version);
        final JsonObject manifest = new JsonObject();
        manifest.addProperty("format_version", 2);
        manifest.add("header", header);
        return manifest;
    }

    /** DEFLATE packs values from the least significant bit and Huffman codes from their most significant bit. */
    private static final class BitWriter {
        private final ByteArrayOutputStream output;
        private int buffer;
        private int count;

        private BitWriter(final int capacity) {
            this.output = new ByteArrayOutputStream(capacity);
        }

        private void write(final int value, final int bits) {
            for (int bit = 0; bit < bits; bit++) {
                this.buffer |= (value >>> bit & 1) << this.count;
                if (++this.count == 8) {
                    this.output.write(this.buffer);
                    this.buffer = 0;
                    this.count = 0;
                }
            }
        }

        private void writeCode(final int code, final int bits) {
            this.write(Integer.reverse(code) >>> (32 - bits), bits);
        }

        private byte[] finish() {
            if (this.count > 0) {
                this.output.write(this.buffer);
            }
            return this.output.toByteArray();
        }
    }

}
