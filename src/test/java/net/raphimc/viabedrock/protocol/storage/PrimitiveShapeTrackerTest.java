/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.Quaternion;
import com.viaversion.viaversion.api.minecraft.Vector3f;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.PrimitiveShape;
import net.raphimc.viabedrock.api.model.PrimitiveShapeGeometry;
import net.raphimc.viabedrock.api.model.PrimitiveShapesMessage;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ScriptModuleMinecraft_ScriptPrimitiveShapeType;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PrimitiveShapeTrackerTest {

    /**
     * Four entries that BDS 1.26.66 sent to the native client for script debug shapes: a removal, a two line text
     * without a background override, a box and an arrow.
     */
    private static final String NATIVE_SHAPES = "048a818080a080808001000000000000000000008a818080b080808001010401000060c0000068c20000d040010000803f01000000000000000000000000010000000001000080bf01ffffffff0106000210416e63686f720a54776f206c696e65730000000000000001009281808090808080010101010000c04000006cc200000041010000803f01000000000000000000000000010000000001000080bf01ffffffff010600030000803f0000803f0000803fa881808080808080010105010000c0c000006cc200000041010000803f01000000000000000000000000010000000001000080bf01ffffffff01060001010000c0c0000064c200000041010000803f010000003f0104";

    private static final List<String> TEXT_DISPLAY_FIELDS = List.of(
            EntityDataFields.TRANSLATION, EntityDataFields.SCALE, EntityDataFields.LEFT_ROTATION, EntityDataFields.BILLBOARD_RENDER_CONSTRAINTS,
            EntityDataFields.BRIGHTNESS_OVERRIDE, EntityDataFields.VIEW_RANGE, EntityDataFields.TEXT,
            EntityDataFields.LINE_WIDTH, EntityDataFields.BACKGROUND_COLOR, EntityDataFields.TEXT_OPACITY,
            EntityDataFields.STYLE_FLAGS);

    @BeforeAll
    static void initializeStructuredDataKeys() throws Exception {
        Class.forName("com.viaversion.viaversion.api.minecraft.data.StructuredDataKey");
    }

    @Test
    void readsTextShapesBetweenRemovalsAndOtherShapeTypes() {
        final ByteBuf buffer = Unpooled.wrappedBuffer(ByteBufUtil.decodeHexDump(NATIVE_SHAPES));
        final List<PrimitiveShape> shapes = PrimitiveShape.readList(buffer);

        assertEquals(0, buffer.readableBytes());
        assertEquals(4, shapes.size());
        assertTrue(shapes.get(0).removal());
        final PrimitiveShape text = shapes.get(1);
        assertEquals(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Text, text.type());
        assertEquals(new Position3f(-3.5F, -58F, 6.5F), text.location());
        assertEquals("Anchor\nTwo lines", text.text().text());
        assertNull(text.text().backgroundColor());
        assertTrue(text.visibleIn(1));
        assertEquals(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Box, shapes.get(2).type());
        assertEquals(new PrimitiveShape.Box(new Position3f(1F, 1F, 1F)), shapes.get(2).data());
        assertEquals(ScriptModuleMinecraft_ScriptPrimitiveShapeType.Arrow, shapes.get(3).type());
        assertNull(shapes.get(3).text());
        assertEquals(new PrimitiveShape.Arrow(new Position3f(-6F, -57F, 8F), 1F, .5F, (short) 4), shapes.get(3).data());
    }

    @Test
    void sendsLineShapesAtTheirLocationWithWhiteAsTheMissingColor() {
        final PrimitiveShape box = new PrimitiveShape(7L, ScriptModuleMinecraft_ScriptPrimitiveShapeType.Box, new Position3f(1F, 2F, 3F),
                null, null, null, -1F, null, null, null, new PrimitiveShape.Box(new Position3f(2F, 2F, 2F)));
        final float[] lines = PrimitiveShapeGeometry.lines(box);
        final PrimitiveShapesMessage.Shape shape = PrimitiveShapeTracker.lineMessage(7L, box, -1, lines);

        assertEquals(0xFFFFFFFF, shape.argb());
        assertEquals(0F, shape.maxRenderDistance(), "a negative distance means no extra limit");
        final ByteBuf buffer = Unpooled.buffer();
        PrimitiveShapesMessage.TYPE.write(buffer, new PrimitiveShapesMessage(false, new long[]{3L}, List.of(shape)));
        final PrimitiveShapesMessage read = PrimitiveShapesMessage.TYPE.read(buffer);
        assertArrayEquals(new long[]{3L}, read.removed());
        assertEquals(3D, read.shown().get(0).z());
        assertArrayEquals(lines, read.shown().get(0).lines());
    }

    @Test
    void hangsScaledTextBelowItsLocationAndShowsItThroughBlocks() {
        final PrimitiveShape shape = text("One\nTwo\nThree", 2F, 0x80FFFFFF, null, -1F);
        final List<EntityData> data = PrimitiveShapeTracker.javaEntityData(shape, 12, TEXT_DISPLAY_FIELDS);

        final Vector3f translation = (Vector3f) value(data, EntityDataFields.TRANSLATION);
        assertEquals(-1F, translation.y(), 1.0E-6F);
        assertEquals(new Vector3f(2F, 2F, 2F), value(data, EntityDataFields.SCALE));
        assertEquals((byte) 0x02, value(data, EntityDataFields.STYLE_FLAGS));
        assertEquals(PrimitiveShapeTracker.DEFAULT_BACKGROUND, value(data, EntityDataFields.BACKGROUND_COLOR));
        assertEquals((byte) 0x80, value(data, EntityDataFields.TEXT_OPACITY));
        assertEquals(3F, (Float) value(data, EntityDataFields.VIEW_RANGE), 1.0E-6F);
    }

    @Test
    void colorsUnformattedAndResetTextWithTheShapeColor() {
        final PrimitiveShape shape = text("§aGreen §rPlain", 1F, 0xFFFF0000, 0, 8192F);
        final List<EntityData> data = PrimitiveShapeTracker.javaEntityData(shape, 12, TEXT_DISPLAY_FIELDS);

        final TextComponent text = ProtocolConstants.JAVA_TEXT_COMPONENT_SERIALIZER.deserializeNbtTree((Tag) value(data, EntityDataFields.TEXT));
        assertEquals("Green Plain", text.asUnformattedString());
        assertEquals(0xFF0000, text.getStyle().getColor().getRgbValue());
        final List<TextComponent> parts = new ArrayList<>();
        text.forEach(parts::add);
        final TextComponent plain = parts.stream().filter(part -> part.asSingleString().equals("Plain")).findFirst().orElseThrow();
        assertNull(plain.getStyle().getColor(), "reset text inherits the shape color");
        assertEquals(0, value(data, EntityDataFields.BACKGROUND_COLOR));
        assertEquals(128F, (Float) value(data, EntityDataFields.VIEW_RANGE), 1.0E-6F);
    }

    @Test
    void turnsRotatedTextSoNativeYawNinetyFacesWest() {
        final PrimitiveShape shape = new PrimitiveShape(1L, ScriptModuleMinecraft_ScriptPrimitiveShapeType.Text, new Position3f(0F, 0F, 0F),
                1F, new Position3f(0F, 90F, 0F), 0F, -1F, 0xFFFFFFFF, PrimitiveShape.ANY_DIMENSION, null,
                new PrimitiveShape.Text("Yaw 90", true, null, 0F, false, true, false));
        final List<EntityData> data = PrimitiveShapeTracker.javaEntityData(shape, 12, TEXT_DISPLAY_FIELDS);

        assertEquals((byte) 0, value(data, EntityDataFields.BILLBOARD_RENDER_CONSTRAINTS));
        // A Java text display shows its text toward +z before the left rotation.
        final Quaternion rotation = (Quaternion) value(data, EntityDataFields.LEFT_ROTATION);
        final Vector3f front = rotate(rotation, new Vector3f(0F, 0F, 1F));
        assertEquals(-1F, front.x(), 1.0E-5F);
        assertEquals(0F, front.z(), 1.0E-5F);
    }

    private static Vector3f rotate(final Quaternion q, final Vector3f v) {
        final float x = q.w() * v.x() + q.y() * v.z() - q.z() * v.y();
        final float y = q.w() * v.y() + q.z() * v.x() - q.x() * v.z();
        final float z = q.w() * v.z() + q.x() * v.y() - q.y() * v.x();
        final float w = -q.x() * v.x() - q.y() * v.y() - q.z() * v.z();
        return new Vector3f(
                w * -q.x() + x * q.w() + y * -q.z() - z * -q.y(),
                w * -q.y() - x * -q.z() + y * q.w() + z * -q.x(),
                w * -q.z() + x * -q.y() - y * -q.x() + z * q.w());
    }

    private static PrimitiveShape text(final String value, final float scale, final int color, final Integer background, final float maxRenderDistance) {
        return new PrimitiveShape(1L, ScriptModuleMinecraft_ScriptPrimitiveShapeType.Text, new Position3f(0F, 0F, 0F),
                scale, new Position3f(0F, 0F, 0F), 0F, maxRenderDistance, color, PrimitiveShape.ANY_DIMENSION, null,
                new PrimitiveShape.Text(value, false, background, 0F, true, false, false));
    }

    private static Object value(final List<EntityData> data, final String field) {
        final int index = TEXT_DISPLAY_FIELDS.indexOf(field);
        return data.stream().filter(entry -> entry.id() == index).findFirst().orElseThrow().getValue();
    }

}
