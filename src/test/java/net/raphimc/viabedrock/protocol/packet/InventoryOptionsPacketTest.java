/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.FurnaceOptions;
import net.raphimc.viabedrock.protocol.model.InventoryOptions;
import net.raphimc.viabedrock.protocol.storage.InventoryOptionsStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

class InventoryOptionsPacketTest {

    @Test
    void registeredInboundAndJavaChangesPreserveBothLayoutsAndFurnaceBooks() throws Exception {
        final var protocol = mock(BedrockProtocol.class);
        InventoryPackets.register(protocol);
        final var handler = ArgumentCaptor.forClass(PacketHandler.class);
        verify(protocol).registerClientbound(eq(ClientboundBedrockPackets.SET_PLAYER_INVENTORY_OPTIONS),
                eq(ClientboundPackets26_3.RECIPE_BOOK_SETTINGS), handler.capture());
        final var f = new Fixture();
        f.preferences.apply(new FurnaceOptions(1, 4, false, 2));
        final var original = new InventoryOptions(5, 3, true, 3, 1);
        final var inbound = f.nativePacket(original);
        handler.getValue().handle(inbound);
        assertArrayEquals(new boolean[]{true, true, true, false, false, false, false, false}, snapshot(inbound));
        final var filtering = f.javaPacket(true, false);
        InventoryPackets.handleJavaRecipeBookSettings(filtering);
        assertSame(ServerboundBedrockPackets.SET_PLAYER_INVENTORY_OPTIONS, filtering.getPacketType());
        assertEquals(new InventoryOptions(5, 3, false, 3, 1), filtering.get(BedrockTypes.INVENTORY_OPTIONS, 0));
        final var closed = f.javaPacket(false, true);
        InventoryPackets.handleJavaRecipeBookSettings(closed);
        assertEquals(new InventoryOptions(5, 3, true, 1, 1), closed.get(BedrockTypes.INVENTORY_OPTIONS, 0));
        final var bytes = Unpooled.buffer();
        try {
            closed.writeToBuffer(bytes);
            assertEquals(307, Types.VAR_INT.readPrimitive(bytes));
            assertEquals(new InventoryOptions(5, 3, true, 1, 1), BedrockTypes.INVENTORY_OPTIONS.read(bytes));
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
        assertEquals(new FurnaceOptions(1, 4, false, 2), f.preferences.options(1));
    }

    @Test
    void realMenuOwnershipReprojectsTheSharedJavaBookWithoutOverwritingNativeLayouts() throws Exception {
        final var f = new Fixture();
        final var original = new InventoryOptions(6, 2, true, 1, 2);
        f.preferences.applyInventory(original, false);
        f.preferences.apply(new FurnaceOptions(1, 4, false, 2));
        final var packets = new ArrayList<PacketWrapper>();
        try (var factory = mockStatic(PacketWrapper.class)) {
            factory.when(() -> PacketWrapper.create(ClientboundPackets26_3.RECIPE_BOOK_SETTINGS, f.user))
                    .thenAnswer(_ -> {
                        final var packet = spy(new PacketWrapperImpl(ClientboundPackets26_3.RECIPE_BOOK_SETTINGS, null, f.user));
                        doNothing().when(packet).send(BedrockProtocol.class);
                        packets.add(packet);
                        return packet;
                    });
            final var table = new CraftingTableContainer(f.user, (byte) 5, null, null);
            f.tracker.setCurrentContainer(table);
            assertEquals(1, packets.size());
            assertArrayEquals(new boolean[]{true, true, true, false, false, false, false, false}, snapshot(packets.getFirst()));
            final var changed = f.javaPacket(false, false);
            InventoryPackets.handleJavaRecipeBookSettings(changed);
            assertEquals(new InventoryOptions(6, 2, false, 1, 1), changed.get(BedrockTypes.INVENTORY_OPTIONS, 0));
            f.preferences.applyInventory(original, true);
            f.tracker.markPendingClose(table);
            assertEquals(2, packets.size());
            assertArrayEquals(new boolean[]{false, true, true, false, false, false, false, false}, snapshot(packets.getLast()));
            assertEquals(original, f.preferences.inventoryOptions());
            f.tracker.setCurrentContainerClosed(false);
            assertEquals(2, packets.size());
        }
    }

    @Test
    void defaultLayoutsOpenTheBookWithoutReplacingRawPreferences() throws Exception {
        for (final boolean crafting : new boolean[]{false, true}) {
            for (final int layout : new int[]{0, 2, 3, 4, Integer.MAX_VALUE}) {
                final var f = new Fixture();
                f.preferences.applyInventory(new InventoryOptions(5, 2, false, 1, 1), crafting);
                final var raw = new InventoryOptions(5, 2, false, crafting ? 1 : layout, crafting ? layout : 1);
                final var packet = f.nativePacket(raw);
                if (crafting) {
                    f.tracker.setCurrentContainer(new CraftingTableContainer(f.user, (byte) 5, null, null));
                }
                InventoryPackets.handleInventoryOptions(packet);
                assertArrayEquals(new boolean[]{true, false, false, false, false, false, false, false}, snapshot(packet));
                assertEquals(new InventoryOptions(raw.leftTab(), raw.rightTab(), true, raw.inventoryLayout(), raw.craftingLayout()),
                        f.preferences.changeJavaInventoryBook(crafting, true, true));
                assertTrue(f.preferences.projectInventory(!crafting));
                assertEquals(new InventoryOptions(raw.leftTab(), raw.rightTab(), false, raw.inventoryLayout(), raw.craftingLayout()),
                        f.preferences.changeJavaInventoryBook(!crafting, false, false));
            }
        }
    }

    @Test
    void layoutProjectionMatchesOriginalConstructorBindings() throws Exception {
        final String fixture = System.getenv("STACKANVIL_NATIVE_PLAYER_LAYOUTS");
        assumeTrue(fixture != null);
        final var reference = JsonParser.parseString(Files.readString(Path.of(fixture))).getAsJsonObject();
        int compared = 0;
        for (final var value : reference.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final var input = row.getAsJsonArray("input");
            final boolean crafting = input.get(6).getAsBoolean();
            final int saved = input.get(crafting ? 4 : 3).getAsInt();
            // Java projects the ordinary desktop layout, without the independent forced-layout profile.
            // Negative values have no native layout binding; retain Java's existing projection for them.
            if (input.get(5).getAsBoolean() || saved < 0) {
                continue;
            }
            final var raw = new InventoryOptions(input.get(0).getAsInt(), input.get(1).getAsInt(),
                    input.get(2).getAsBoolean(), input.get(3).getAsInt(), input.get(4).getAsInt());
            for (final int previous : new int[]{1, 2}) {
                final var preferences = new InventoryOptionsStorage();
                preferences.applyInventory(new InventoryOptions(0, 0, false, previous, previous), crafting);
                preferences.applyInventory(raw, crafting);
                final var packet = new PacketWrapperImpl(ClientboundPackets26_3.RECIPE_BOOK_SETTINGS, null, null);
                preferences.writeJavaSettings(packet);
                final var bindings = row.getAsJsonArray("bindings");
                assertEquals(bindings.get(1).getAsBoolean() || bindings.get(2).getAsBoolean(), packet.get(Types.BOOLEAN, 0), input::toString);
                assertEquals(raw, preferences.inventoryOptions());
                compared++;
            }
        }
        assertTrue(compared > 0);
    }

    @Test
    void filterEditsPreserveNativeInitialTabsAutomaticLayoutsAndUnknownSavedValues() {
        final var preferences = new InventoryOptionsStorage();
        preferences.applyInventory(new InventoryOptions(-7, Integer.MAX_VALUE, false, -99, Integer.MIN_VALUE), false);
        assertEquals(new InventoryOptions(-7, Integer.MAX_VALUE, true, -99, Integer.MIN_VALUE),
                preferences.changeJavaInventoryBook(false, true, true));
        preferences.projectInventory(true);
        assertEquals(new InventoryOptions(-7, Integer.MAX_VALUE, false, -99, 1),
                preferences.changeJavaInventoryBook(true, false, false));
        assertEquals(new InventoryOptions(5, 2, true, 0, 0),
                new InventoryOptionsStorage().changeJavaInventoryBook(false, true, true));
        assertEquals(new InventoryOptions(5, 2, false, 0, 1),
                new InventoryOptionsStorage().changeJavaInventoryBook(true, false, false));
    }

    private static boolean[] snapshot(final PacketWrapper packet) {
        final boolean[] result = new boolean[8];
        for (int index = 0; index < result.length; index++) {
            result[index] = packet.get(Types.BOOLEAN, index);
        }
        return result;
    }

    private static final class Fixture {
        final InventoryOptionsStorage preferences = new InventoryOptionsStorage();
        final UserConnection user = mock(UserConnection.class);
        final InventoryTracker tracker = new InventoryTracker(this.user);

        Fixture() {
            when(this.user.get(InventoryOptionsStorage.class)).thenReturn(this.preferences);
            when(this.user.get(InventoryTracker.class)).thenReturn(this.tracker);
            final var info = mock(com.viaversion.viaversion.api.connection.ProtocolInfo.class);
            when(this.user.getProtocolInfo()).thenReturn(info);
            when(info.getClientState()).thenReturn(State.PLAY);
        }

        PacketWrapper nativePacket(final InventoryOptions value) {
            final var packet = new PacketWrapperImpl(ClientboundPackets26_3.RECIPE_BOOK_SETTINGS, null, this.user);
            packet.write(BedrockTypes.INVENTORY_OPTIONS, value);
            packet.resetReader();
            return packet;
        }

        PacketWrapper javaPacket(final boolean open, final boolean filtering) {
            final var packet = new PacketWrapperImpl(ServerboundBedrockPackets.SET_PLAYER_FURNACE_OPTIONS, null, this.user);
            packet.write(Types.VAR_INT, 0);
            packet.write(Types.BOOLEAN, open);
            packet.write(Types.BOOLEAN, filtering);
            packet.resetReader();
            return packet;
        }
    }

}
