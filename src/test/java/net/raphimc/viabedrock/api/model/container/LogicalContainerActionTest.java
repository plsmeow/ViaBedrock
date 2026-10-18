/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.api.resourcepack.ui.UiTestPrograms;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestType;
import org.junit.jupiter.api.Test;

/**
 * Native 1.26.60.5 control: the EggWars shop has 549 logical slots. Set Favourite sits at grid position [1,54] of a
 * nine-wide tab grid, logical slot 487, with stack network ID 2. The native client sent ItemStackRequest -3: Place 1
 * from LevelEntityContainer slot byte 231 to CombinedHotbarAndInventoryContainer slot 0.
 */
final class LogicalContainerActionTest {

    /** The captured ItemStackRequest payload after its packet ID 147. */
    private static final String NATIVE_REQUEST = "0105010101010700e7020000000c00000000000000ffffffff";

    @Test
    void partialJavaRowHasEmptyPaddingWithoutAnAddressableNativeSlot() {
        final var fixture = new Fixture();
        final var menu = ChestContainer.logical(fixture.user, (byte) 6, null, 28);
        final var items = BedrockItem.emptyArray(28);
        items[27] = named("Last native slot", 1, 9);
        assertTrue(menu.setItems(items));
        final var visible = menu.itemsInJavaOrder(menu.getItems());
        assertEquals(36, visible.length);
        assertEquals(9, visible[27].netId());
        for (int slot = 28; slot < visible.length; slot++) {
            assertTrue(visible[slot].isEmpty());
            assertEquals(-1, menu.javaSlot(slot));
            assertNull(menu.resolveJavaSlot(fixture.inventory, (short) slot));
        }
    }

    @Test
    void highLogicalSlotKeepsItsSourceAndSendsTheNativeRequestByte() {
        final var fixture = new Fixture();
        // Stack network IDs repeat across distinct logical slots, so the truncated byte must not select the source.
        fixture.menu.setItem(231, named("Discount", 5, 2));
        fixture.menu.setItem(487, named("Set Favourite", 1, 2));
        fixture.requests.setPredictingClick(false);
        final var program = shopProgram();
        final var scope = NativeContainerActionSlots.resolve(fixture.user, fixture.menu, 6,
                ContainerUi.Kind.LOGICAL_CHEST, "cc_custom*eggwars_shop", program);
        assertEquals(Set.of(487), scope);

        final List<ItemStackRequestInfo> sent = new ArrayList<>();
        final var session = new NativeContainerActionSession(new NativeContainerAutoPlacement.Binding(
                fixture.menu, fixture.inventory.currentContainerGeneration(), 3), 6, () -> scope);
        assertTrue(session.autoPlaceOne(fixture.user, 6, 3, 0, 487, item -> 64, (query, candidate) -> false, request -> {
            sent.add(request);
            fixture.requests.getRequest(request.requestId()).capturePrediction(fixture.inventory);
        }));

        assertEquals(1, sent.size());
        final var place = (ItemStackRequestAction.PlaceAction) sent.getFirst().actions().getFirst();
        assertEquals((byte) 231, place.source().slot());
        assertEquals(2, place.source().stackNetworkId());
        assertEquals(new FullContainerName(ContainerEnumName.LevelEntityContainer, null), place.source().container());
        final var buffer = Unpooled.buffer();
        try {
            // A Place action has no result items, so their codec stays unused.
            final Type<BedrockItem> results = new Type<>(BedrockItem.class) {
                @Override
                public BedrockItem read(final ByteBuf buffer) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void write(final ByteBuf buffer, final BedrockItem value) {
                    throw new UnsupportedOperationException();
                }
            };
            new ArrayType<>(new ItemStackRequestType(results), BedrockTypes.UNSIGNED_VAR_INT)
                    .write(buffer, sent.toArray(new ItemStackRequestInfo[0]));
            assertEquals(NATIVE_REQUEST, ByteBufUtil.hexDump(buffer));
        } finally {
            buffer.release();
        }
        // The prediction takes the item from the full logical slot, not from the slot named by the byte.
        assertTrue(fixture.menu.getItem(487).isEmpty());
        assertEquals(5, fixture.menu.getItem(231).amount());
        assertEquals(1, fixture.inventory.getInventoryContainer().getItem(0).amount());

        // A response byte shared by 231 and 487 reconciles the slot that this request changed.
        final var request = fixture.requests.getRequest(sent.getFirst().requestId());
        final var name = fixture.menu.getFullContainerName(0);
        assertEquals(487, request.responseSlot(fixture.menu, name, 231));
        assertEquals(-1, request.responseSlot(fixture.menu, name, 30));
        assertEquals(-1, fixture.menu.slotFromRequest(231));
    }

    @Test
    void logicalChestKeepsEverySlotWhileItsJavaMenuShowsTheFirstWindow() {
        final var fixture = new Fixture();
        assertTrue(fixture.menu.logical());
        assertEquals(549, fixture.menu.size());
        assertEquals(54, fixture.menu.javaSize());
        assertEquals(53, fixture.menu.javaSlot(53));
        assertEquals(-1, fixture.menu.javaSlot(54));
        assertEquals(-1, fixture.menu.javaSlot(487));
        assertTrue(fixture.menu.setItems(BedrockItem.emptyArray(549)));
        assertArrayEquals(new int[] {231, 487}, fixture.menu.requestSlotAliases(231));
        assertArrayEquals(new int[] {30, 286, 542}, fixture.menu.requestSlotAliases(30));
        // A 126-slot quest menu fits one byte, so each request slot names one logical slot.
        final var quests = ChestContainer.logical(fixture.user, (byte) 6, null, 126);
        assertEquals(125, quests.slotFromRequest(125));
        assertTrue(quests.ownsBedrockSlot(quests.getFullContainerName(0), 125));
        assertFalse(quests.ownsBedrockSlot(quests.getFullContainerName(0), 126));
        // Ordinary chests keep their exact Java menu.
        final var chest = new ChestContainer(fixture.user, (byte) 6, null, null, 27);
        assertFalse(chest.logical());
        assertEquals(27, chest.javaSize());
        assertEquals(26, chest.javaSlot(26));
    }

    private static BedrockItem named(final String name, final int amount, final int netId) {
        final var display = new CompoundTag();
        display.putString("Name", name);
        final var tag = new CompoundTag();
        tag.put("display", display);
        final var item = new BedrockItem(1);
        item.setAmount(amount);
        item.setNetId(netId);
        item.setTag(tag);
        return item;
    }

    /** A nine-wide shop grid whose only count-one button sits at grid position [1,54]. */
    private static ContainerUi shopProgram() {
        final var authored = UiTestPrograms.fromDefinitions("""
                {"definitions": {
                  "chest.small_chest_screen": {"parent":"", "value":{"type":"screen","controls":[{"content@$screen_content":{}}],"$screen_content":"chest.shop"}},
                  "chest.shop": {"parent":"", "value":{"type":"grid", "collection_name":"container_items",
                    "grid_dimensions":[9,61], "controls":[{"action":{"type":"button", "grid_position":[1,54],
                      "bindings":[
                        {"binding_type":"collection", "binding_collection_name":"container_items", "binding_name":"#hover_text", "binding_name_override":"#caption"},
                        {"binding_type":"view", "source_property_name":"(not (#caption = ''))", "target_property_name":"#visible"}],
                      "button_mappings":[{"from_button_id":"button.menu_select", "to_button_id":"button.container_auto_place_one", "mapping_type":"pressed"}]}}]}}
                }}
                """);
        return ContainerUi.forContext(authored, new ContainerUi.Title("cc_custom*eggwars_shop", false), true);
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final ChestContainer menu;

        private Fixture() {
            when(this.user.get(any())).thenAnswer(call -> this.storage.get(call.getArgument(0)));
            final var game = mock(GameSessionStorage.class);
            when(game.isInventoryServerAuthoritative()).thenReturn(true);
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.storage.put(GameSessionStorage.class, game);
            this.menu = ChestContainer.logical(this.user, (byte) 6, null, 549);
            this.inventory.setCurrentContainer(this.menu);
            this.requests.setPredictingClick(true);
        }
    }

}
