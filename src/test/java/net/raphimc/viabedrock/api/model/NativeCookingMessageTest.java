/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.data.MappingData;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.item.ItemType1_20_5;
import com.viaversion.viaversion.api.type.types.item.StructuredDataType;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.api.resourcepack.ui.CookingUi;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeCookingMessageTest {

    @BeforeAll
    static void initializeItemCodecs() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void wireSnapshotsResolveTheSameAuthoredScenesWithoutNarrowingRawAuthorityOrProgress() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        for (final var family : CookingUi.Family.values()) {
            final var view = view(family);
            final var message = NativeCookingMessage.create(1, ui, view, Long.MAX_VALUE, Long.MAX_VALUE,
                    1L << 40, 1L << 48, Long.MAX_VALUE, items());
            final var wire = Unpooled.buffer();
            try {
                NativeCookingMessage.TYPE.write(wire, message);
                final var decoded = NativeCookingMessage.TYPE.read(wire);
                assertEquals(message.context(), decoded.context());
                assertEquals(message.snapshot(), decoded.snapshot());
                assertEquals(message.sequence(), decoded.sequence());
                assertEquals(message.updateSequence(), decoded.updateSequence());
                assertEquals(message.menuRevision(), decoded.menuRevision());
                assertEquals(message.inventoryRevision(), decoded.inventoryRevision());
                assertEquals(message.cursorRevision(), decoded.cursorRevision());
                final var rewritten = Unpooled.buffer();
                try {
                    NativeCookingMessage.TYPE.write(rewritten, decoded);
                    assertEquals(wire.toString(0, wire.writerIndex(), StandardCharsets.ISO_8859_1),
                            rewritten.toString(StandardCharsets.ISO_8859_1));
                } finally {
                    rewritten.release();
                }
                assertFalse(wire.isReadable());
                assertEquals(view, decoded.view());
                final var replay = decoded.ui(new ResourcePackStorage(List.of()).getJsonUiProgram());
                assertEquals(ui.resolve(view), replay.resolve(decoded.view()));
                assertEquals(CookingUi.actionScope(ui.resolve(view), view.book()),
                        CookingUi.actionScope(replay.resolve(decoded.view()), decoded.view().book()));
            } finally {
                wire.release();
            }
        }
    }

    @Test
    void snapshotsRetainHiddenAndLockedCatalogEntriesWithoutLeakingMutableJson() {
        final var source = view(CookingUi.Family.FURNACE);
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var message = NativeCookingMessage.create(1, ui, source, 1, 1, 0, 0, 0, items());
        final var expected = message.view();
        final var decoded = message.view();
        assertEquals(3, decoded.book().catalog().size());
        assertEquals(Set.of(7), decoded.book().visibleRecipes());
        assertEquals(2, decoded.book().recipes().size());
        assertEquals(new CookingUi.Selection("recipe_book", 0), decoded.book().selection());
        assertFalse(decoded.book().catalog().getFirst().unlocked());
        decoded.slots().getFirst().presentation().get("#item_renderer_data").getAsJsonObject().addProperty("inventory_slot", 38);
        decoded.cursor().get("#item_renderer_data").getAsJsonObject().addProperty("inventory_slot", 38);
        decoded.book().catalog().getLast().presentation().get("#item_renderer_data").getAsJsonObject().addProperty("recipe_id", 100);
        assertEquals(expected, message.view());
        assertEquals(source, message.view());
    }

    @Test
    void rejectsCrossMenuAndIncompleteInventorySnapshots() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var message = NativeCookingMessage.create(1, ui, view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
        assertThrows(IllegalArgumentException.class, () -> copy(message, 8, message.snapshot()));
        final var incomplete = JsonParser.parseString(message.snapshot()).getAsJsonObject();
        incomplete.getAsJsonArray("slots").remove(0);
        assertThrows(RuntimeException.class, () -> copy(message, message.menuId(), incomplete.toString()));
    }

    @Test
    void rejectsTruncationTrailingBytesIncompatibleProtocolAndInvalidIdentities() {
        final var program = new JsonUiProgram(List.of(Map.of("ui/cooking.json", """
                {"namespace":"furnace","furnace_screen":{"type":"screen","$screen_content":"furnace.custom","controls":[{"root_screen_panel@$screen_content":{}}]},
                 "custom":{"type":"panel"}}
                """.getBytes(StandardCharsets.UTF_8))));
        final var source = Unpooled.buffer();
        try {
            final var message = NativeCookingMessage.create(1, new CookingUi(program), view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
            NativeCookingMessage.TYPE.write(source, message);
            for (int length = 0; length < source.readableBytes(); length++) {
                final var prefix = source.copy(0, length);
                try {
                    assertThrows(RuntimeException.class, () -> NativeCookingMessage.TYPE.read(prefix));
                } finally {
                    prefix.release();
                }
            }
            source.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.TYPE.read(source));
            source.writerIndex(source.writerIndex() - 1);
            source.readerIndex(0);
            source.setByte(0, 2);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.TYPE.read(source));
            source.readerIndex(0);
            source.setByte(0, 1);
            source.setByte(1, 0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.TYPE.read(source));
            source.clear();
            Types.VAR_INT.writePrimitive(source, -1);
            assertThrows(RuntimeException.class, () -> NativeCookingMessage.TYPE.read(source));
            for (final long[] values : List.of(new long[]{0, 1, 0, 0, 0}, new long[]{1, 0, 0, 0, 0},
                    new long[]{1, 1, -1, 0, 0}, new long[]{1, 1, 0, -1, 0}, new long[]{1, 1, 0, 0, -1})) {
                assertThrows(IllegalArgumentException.class, () -> new NativeCookingMessage(1, message.menuId(),
                        values[0], values[1], values[2], values[3], values[4], message.snapshot(), items()));
            }
            assertThrows(IllegalArgumentException.class, () -> copy(message, message.menuId(),
                    "é".repeat(NativeCookingMessage.MAX_PAYLOAD_BYTES / 2)));
        } finally {
            source.release();
        }
    }

    @Test
    void rejectsMissingOrCoercedSelectionWithoutRestrictingNativeIndices() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var message = NativeCookingMessage.create(1, ui, view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
        final var source = JsonParser.parseString(message.snapshot()).getAsJsonObject();
        final var missing = source.deepCopy();
        missing.getAsJsonObject("book").remove("selection");
        assertThrows(IllegalArgumentException.class, () -> copy(message, 7, missing.toString()));
        for (final var scalar : List.of(new JsonPrimitive(0.5), new JsonPrimitive(1L << 32), new JsonPrimitive("1"))) {
            final var changed = source.deepCopy();
            changed.getAsJsonObject("book").getAsJsonObject("selection").add("index", scalar);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, changed.toString()));
        }
        for (final String field : List.of("collection", "index")) {
            final var changed = source.deepCopy();
            changed.getAsJsonObject("book").getAsJsonObject("selection").remove(field);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, changed.toString()));
        }
        final var invalidText = source.deepCopy();
        invalidText.getAsJsonObject("book").getAsJsonObject("selection").addProperty("collection", String.valueOf(Character.MIN_HIGH_SURROGATE));
        assertThrows(IllegalArgumentException.class, () -> copy(message, 7, invalidText.toString()));
        for (final int index : new int[]{Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE}) {
            final var changed = source.deepCopy();
            final var selection = changed.getAsJsonObject("book").getAsJsonObject("selection");
            selection.addProperty("collection", "煤炭 🔥");
            selection.addProperty("index", index);
            assertEquals(new CookingUi.Selection("煤炭 🔥", index), copy(message, 7, changed.toString()).view().book().selection());
        }
    }

    @Test
    void requiresExactNativeRecipeEvaluationStateInTheWireSnapshot() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var message = NativeCookingMessage.create(1, ui, view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
        final var source = JsonParser.parseString(message.snapshot()).getAsJsonObject();
        for (final var scalar : List.of(new JsonPrimitive(-1), new JsonPrimitive(4), new JsonPrimitive(0.5),
                new JsonPrimitive(1L << 32), new JsonPrimitive("1"))) {
            final var changed = source.deepCopy();
            changed.getAsJsonObject("book").getAsJsonArray("catalog").get(0).getAsJsonObject().add("evaluation", scalar);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, changed.toString()));
        }
        final var missing = source.deepCopy();
        missing.getAsJsonObject("book").getAsJsonArray("catalog").get(0).getAsJsonObject().remove("evaluation");
        assertThrows(IllegalArgumentException.class, () -> copy(message, 7, missing.toString()));
        for (int state = 0; state < 4; state++) {
            final var changed = source.deepCopy();
            changed.getAsJsonObject("book").getAsJsonArray("catalog").get(0).getAsJsonObject().addProperty("evaluation", state);
            assertEquals(state, copy(message, 7, changed.toString()).view().book().catalog().getFirst().evaluation());
        }
    }

    @Test
    void rejectsImplicitDefaultsAndLossyNumericCoercionInAuthoritativeSnapshots() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var message = NativeCookingMessage.create(1, ui, view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
        final var source = JsonParser.parseString(message.snapshot()).getAsJsonObject();
        final var missing = source.deepCopy();
        missing.getAsJsonObject("progress").remove("storedExperience");
        assertThrows(IllegalArgumentException.class, () -> copy(message, 7, missing.toString()));
        for (final var scalar : List.of(new JsonPrimitive(0.5), new JsonPrimitive(1L << 32), new JsonPrimitive("1"))) {
            final var changed = source.deepCopy();
            changed.getAsJsonObject("progress").add("cooking", scalar);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, changed.toString()));
            final var recipe = source.deepCopy();
            recipe.getAsJsonObject("book").getAsJsonArray("catalog").get(0).getAsJsonObject().add("id", scalar);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, recipe.toString()));
        }
        for (final String field : List.of("filtering", "forcedRecipeBookLayout")) {
            final var flag = source.deepCopy();
            flag.getAsJsonObject("book").addProperty(field, "true");
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, flag.toString()));
            flag.getAsJsonObject("book").remove(field);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, flag.toString()));
        }
        for (final String field : List.of("tabLabel", "searchText")) {
            final var invalidText = source.deepCopy();
            invalidText.getAsJsonObject("book").addProperty(field, String.valueOf(Character.MIN_HIGH_SURROGATE));
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, invalidText.toString()));
            invalidText.getAsJsonObject("book").remove(field);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, invalidText.toString()));
            invalidText.getAsJsonObject("book").addProperty(field, 1);
            assertThrows(IllegalArgumentException.class, () -> copy(message, 7, invalidText.toString()));
        }
        final var presentation = source.deepCopy();
        presentation.getAsJsonArray("slots").get(0).getAsJsonObject().getAsJsonObject("presentation").addProperty("#opacity", 0.5);
        assertEquals(new JsonPrimitive(0.5), copy(message, 7, presentation.toString())
                .view().slots().getFirst().presentation().get("#opacity"));
    }

    @Test
    void rejectsBrokenUtf8RatherThanChangingPresentationIdentityDuringDecode() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var message = NativeCookingMessage.create(1, ui, view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
        final var wire = Unpooled.buffer();
        try {
            NativeCookingMessage.TYPE.write(wire, message);
            for (int index = 0; index < 4; index++) {
                Types.VAR_INT.readPrimitive(wire);
            }
            for (int index = 0; index < 5; index++) {
                Types.VAR_LONG.readPrimitive(wire);
            }
            final int length = Types.VAR_INT.readPrimitive(wire);
            final int broken = wire.indexOf(wire.readerIndex(), wire.readerIndex() + length, (byte) 0xC2);
            assertTrue(broken >= 0);
            wire.setByte(broken, 0xFF);
            wire.readerIndex(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.TYPE.read(wire));
            assertThrows(IllegalArgumentException.class, () -> copy(message, message.menuId(), message.snapshot() + Character.MIN_HIGH_SURROGATE));
        } finally {
            wire.release();
        }
    }

    @Test
    void recipePreviewsOwnTheirFullStacksAndRejectMissingOrForeignCatalogIdentities() {
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var view = view(CookingUi.Family.FURNACE);
        final var input = new HashMap<>(items());
        final var message = NativeCookingMessage.create(1, ui, view, 1, 1, 0, 0, 0, input);
        input.get(7).setAmount(99);
        input.clear();
        message.recipeItems().get(7).setAmount(33);
        message.recipeItem(7).setIdentifier(500);
        assertEquals(2, message.recipeItem(7).amount());
        assertEquals(320, message.recipeItem(7).identifier());
        assertNull(message.recipeItem(999));
        assertThrows(UnsupportedOperationException.class, () -> message.recipeItems().clear());
        final var missing = new HashMap<>(items());
        missing.remove(23); // Locked recipes still require their actual output preview.
        assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.create(1, ui, view, 1, 1, 0, 0, 0, missing));
        final var foreign = new HashMap<>(items());
        foreign.put(999, foreign.remove(23));
        assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.create(1, ui, view, 1, 1, 0, 0, 0, foreign));
        for (final int count : new int[]{0, -1, 256}) {
            final var invalid = new HashMap<>(items());
            invalid.get(7).setAmount(count);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingMessage.create(1, ui, view, 1, 1, 0, 0, 0, invalid));
        }
    }

    @Test
    void boundedPreviewDecodingRejectsDuplicateIdentitiesLengthsAndTrailingItemFields() {
        final var message = NativeCookingMessage.create(1, new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram()),
                view(CookingUi.Family.FURNACE), 1, 1, 0, 0, 0, items());
        final var source = Unpooled.buffer();
        try {
            NativeCookingMessage.TYPE.write(source, message);
            for (int field = 0; field < 8; field++) {
                Types.VAR_LONG.readPrimitive(source);
            }
            for (int field = 0; field < 2; field++) {
                source.skipBytes(Types.VAR_INT.readPrimitive(source));
            }
            final int previewCount = source.readerIndex();
            assertEquals(3, Types.VAR_INT.readPrimitive(source));
            final int firstId = source.readerIndex();
            assertEquals(7, Types.VAR_INT.readPrimitive(source));
            final int firstLength = source.readerIndex();
            final int length = Types.VAR_INT.readPrimitive(source);
            source.skipBytes(length);
            final int secondId = source.readerIndex();
            final int[] offsets = {previewCount, firstId, firstLength, firstLength, secondId};
            final int[] corruptions = {0, 99, 0, length + 1, 7};
            for (int index = 0; index < offsets.length; index++) {
                final var malformed = source.copy(0, source.writerIndex());
                try {
                    malformed.setByte(offsets[index], corruptions[index]);
                    assertThrows(RuntimeException.class, () -> NativeCookingMessage.TYPE.read(malformed));
                } finally {
                    malformed.release();
                }
            }
        } finally {
            source.release();
        }
    }

    @Test
    void componentPatchesRoundTripWithoutSharingNativeStackMetadataOrPartialOversizedWrites() {
        // A private component registry exercises the real item codec without
        // changing ViaVersion's process-wide registry used by other tests.
        final var serializers = mock(FullMappings.class);
        when(serializers.mappedSize()).thenReturn(1);
        when(serializers.mappedId(anyString())).thenReturn(0);
        final var mappings = mock(MappingData.class);
        when(mappings.getDataComponentSerializerMappings()).thenReturn(serializers);
        final var protocol = mock(Protocol.class);
        when(protocol.getMappingData()).thenReturn(mappings);
        final var components = new StructuredDataType();
        components.filler(protocol).add(StructuredDataKey.CUSTOM_DATA);
        final var codec = NativeCookingMessage.codec(() -> new ItemType1_20_5(components));
        final var nested = new CompoundTag();
        nested.putInt("value", 17);
        final var tag = new CompoundTag();
        tag.put("native", nested);
        final var custom = StructuredDataKey.CUSTOM_DATA;
        final var component = StructuredData.of(custom, tag, 0);
        final var items = new HashMap<>(items());
        items.put(7, new StructuredItem(320, 255, new StructuredDataContainer(
                new StructuredData<?>[]{component})));
        final var ui = new CookingUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
        final var view = view(CookingUi.Family.FURNACE);
        final var message = NativeCookingMessage.create(1, ui, view, 1, 1, 0, 0, 0, items);
        nested.putInt("value", 29);
        message.recipeItem(7).dataContainer().get(custom).getCompoundTag("native").putInt("value", 53);
        assertEquals(17, message.recipeItem(7).dataContainer().get(custom).getCompoundTag("native").getInt("value"));
        final var buffer = Unpooled.buffer();
        try {
            codec.write(buffer, message);
            final var decoded = codec.read(buffer);
            assertEquals(255, decoded.recipeItem(7).amount());
            assertEquals(message.recipeItem(7).dataContainer().get(custom), decoded.recipeItem(7).dataContainer().get(custom));
            assertFalse(buffer.isReadable());
            final var hugeTag = new CompoundTag();
            hugeTag.put("bytes", new ByteArrayTag(new byte[NativeCookingMessage.MAX_PAYLOAD_BYTES]));
            final var hugeComponent = StructuredData.of(custom, hugeTag, 0);
            items.put(7, new StructuredItem(320, 1, new StructuredDataContainer(
                    new StructuredData<?>[]{hugeComponent})));
            final var huge = NativeCookingMessage.create(1, ui, view, 1, 1, 0, 0, 0, items);
            buffer.clear();
            buffer.writeByte(27);
            assertThrows(IllegalArgumentException.class, () -> codec.write(buffer, huge));
            assertEquals(1, buffer.writerIndex());
            assertEquals(27, buffer.getByte(0));
        } finally {
            buffer.release();
        }
    }

    private static NativeCookingMessage copy(final NativeCookingMessage source, final int menuId, final String snapshot) {
        return new NativeCookingMessage(source.context(), menuId, source.sequence(), source.updateSequence(), source.menuRevision(),
                source.inventoryRevision(), source.cursorRevision(), snapshot, source.recipeItems());
    }

    private static Map<Integer, Item> items() {
        return Map.of(7, new StructuredItem(320, 2, new StructuredDataContainer()),
                19, new StructuredItem(321, 1, new StructuredDataContainer()),
                23, new StructuredItem(322, 5, new StructuredDataContainer()));
    }

    private static CookingUi.MenuView view(final CookingUi.Family family) {
        final var slots = IntStream.range(0, 39).mapToObj(id -> {
            final var reference = new JsonObject();
            reference.addProperty("inventory_slot", id);
            return new ContainerUi.Slot(id, Map.of("#item_renderer_data", reference));
        }).toList();
        final var cursor = new JsonObject();
        cursor.addProperty("inventory_slot", -1);
        final var output = new JsonObject();
        output.addProperty("recipe_id", 7);
        final var recipeValues = Map.of("#item_renderer_data", output, "#hover_text", new JsonPrimitive("§eResult\n§7Details"));
        final var book = new CookingUi.Book(2, false, 1, true, 2, 1, 0, "§eFood 😀", "煤炭 🔥", new CookingUi.Selection("recipe_book", 0), List.of(
                new CookingUi.Recipe(7, "b", Integer.MIN_VALUE, true, "result_one", 1, recipeValues),
                new CookingUi.Recipe(19, "c", Integer.MAX_VALUE, true, "result_two", 1, recipeValues),
                new CookingUi.Recipe(23, "a", 0, false, "result_locked", 1, recipeValues)), Set.of(7));
        return new CookingUi.MenuView(7, family, new ContainerUi.Title("§aCooking 😀", false), slots,
                Map.of("#item_renderer_data", cursor), new CookingUi.Progress(Integer.MIN_VALUE, Integer.MAX_VALUE, -3, Integer.MIN_VALUE), book);
    }

}
