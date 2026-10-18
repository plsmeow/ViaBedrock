/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class NativeBlockGeometryTransportTest {

    @Test
    void retainsUnknownEmptyAndPlanarBoundsAcrossDictionaryUpdatesAndWorldReplacement() {
        final var offset = new CustomBlockOffset(new CustomBlockOffset.Axis(0, 0, 0xFFFFFFFFL), CustomBlockOffset.ZERO, CustomBlockOffset.ZERO);
        final var planes = new NativeBlockGeometry(List.of(new CustomBlockVisual.Box(0, 0, 0, 0, 1, 1),
                new CustomBlockVisual.Box(1, 0, 0, 1, 1, 1)), offset);
        final var names = List.of(new NativeBlockIdentifiers.Name(1, "probe:unknown", Map.of(), -1, null, null),
                new NativeBlockIdentifiers.Name(2, "probe:disabled", Map.of(), -1, 0.6F, NativeBlockGeometry.EMPTY),
                new NativeBlockIdentifiers.Name(3, "probe:planes", Map.of(), -1, 0.6F, planes));
        final var buffer = Unpooled.buffer();
        try {
            NativeBlockIdentifiers.TYPE.write(buffer, new NativeBlockIdentifiers.Dictionary(0, names));
            final var decoded = (NativeBlockIdentifiers.Dictionary) NativeBlockIdentifiers.TYPE.read(buffer);
            assertEquals(names, decoded.names());
            assertFalse(buffer.isReadable());
            final var view = new NativeBlockView();
            view.accept(new NativeBlockIdentifiers.Reset(0, -64, 384, 0));
            view.accept(decoded);
            view.accept(new NativeBlockIdentifiers.Section(0, 0, 0, 0, 0, new NativeBlockSection(new int[]{1}, new long[0])));
            assertNull(view.state(0, 0, 0, 0).geometry());
            view.accept(new NativeBlockIdentifiers.Update(0, new BlockPosition(0, 0, 0), 0, 2));
            assertTrue(view.state(0, 0, 0, 0).geometry().cameraBoxesAt(0, 0, 0).isEmpty());
            view.accept(new NativeBlockIdentifiers.Update(0, new BlockPosition(0, 0, 0), 0, 3));
            assertEquals(new CustomBlockVisual.Box(0, 0, 0, 1, 1, 1), view.state(0, 0, 0, 0).geometry().primaryBoundsAt(0, 0, 0));
            view.accept(new NativeBlockIdentifiers.Forget(0, 0, 0));
            assertTrue(view.state(0, 0, 0, 0).geometry().collisionBoxes().isEmpty());
            view.accept(new NativeBlockIdentifiers.Reset(1, -64, 384, 0));
            view.accept(decoded);
            view.accept(new NativeBlockIdentifiers.Section(1, 0, 0, 0, 0, new NativeBlockSection(new int[]{3}, new long[0])));
            assertNull(view.state(0, 0, 0, 0));
        } finally {
            buffer.release();
        }
    }

    @Test
    void accountsForGeometryBytesAndRejectsOversizedWireBoxLists() {
        final var geometry = new NativeBlockGeometry(List.of(new CustomBlockVisual.Box(0, 0, 0, 1, 1, 1)), CustomBlockOffset.NONE);
        final var name = new NativeBlockIdentifiers.Name(1, "probe:block", Map.of(), -1, 0.6F, geometry);
        final var buffer = Unpooled.buffer();
        try {
            NativeBlockIdentifiers.TYPE.write(buffer, new NativeBlockIdentifiers.Dictionary(0, List.of(name)));
            Types.VAR_INT.readPrimitive(buffer);
            Types.VAR_INT.readPrimitive(buffer);
            buffer.readByte();
            Types.VAR_INT.readPrimitive(buffer);
            Types.VAR_INT.readPrimitive(buffer);
            assertEquals(name.encodedSize(), buffer.readableBytes());
            buffer.clear();
            Types.VAR_INT.writePrimitive(buffer, 7);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            buffer.writeByte(4);
            Types.VAR_INT.writePrimitive(buffer, 0);
            Types.VAR_INT.writePrimitive(buffer, 1);
            buffer.writeInt(1);
            Types.STRING.write(buffer, "probe:block");
            buffer.writeInt(-1);
            Types.VAR_INT.writePrimitive(buffer, 0);
            buffer.writeBoolean(false).writeBoolean(true);
            Types.VAR_INT.writePrimitive(buffer, NativeBlockGeometry.MAX_BOXES + 1);
            assertThrows(IllegalArgumentException.class, () -> NativeBlockIdentifiers.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
