/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.api.model.DataDrivenScreenMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.DataDrivenScreenUi;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.DataStoreAction;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.DataDrivenUiStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DataDrivenUiPacketsTest {

    @Test
    void refusesSecondAndUndefinedScreensWithTheNativeReasons() {
        final Fixture fixture = new Fixture();
        fixture.show("minecraft:custom_form", 4, 7L);
        assertEquals(List.of("SHOW_DIALOG"), fixture.clientbound);
        fixture.show("minecraft:custom_form", 5, 8L);
        fixture.show("example:missing", 5, null);
        fixture.storage.close();
        fixture.show("example:missing", 5, null);
        // A little-endian form id, then the cereal enum name as a string.
        assertEquals(List.of("343:05000000" + name("userbusy"), "343:05000000" + name("userbusy"),
                "343:05000000" + name("invalidform")), fixture.serverbound);
    }

    @Test
    void anActionReportsChangedInputsThenIncrementsItsButtonAndKeepsTheScreenOpen() {
        final Fixture fixture = new Fixture();
        fixture.show("minecraft:custom_form", 4, 7L);
        final var elements = fixture.storage.screen().presented().controls();
        final int slider = index(elements, DataDrivenScreenUi.Slider.class);
        final int button = index(elements, DataDrivenScreenUi.Button.class);
        final CompoundTag payload = new CompoundTag();
        payload.putFloat("e" + slider, 6F);
        payload.putInt("element", button);
        fixture.respond(payload);

        assertEquals(List.of(
                "332:" + update("layout[0].value", "00" + HexFormat.of().formatHex(doubleLe(6)), 1),
                "332:" + update("layout[1].onClick", "00" + HexFormat.of().formatHex(doubleLe(1)), 1)), fixture.serverbound);
        assertEquals(List.of("SHOW_DIALOG", "SHOW_DIALOG"), fixture.clientbound);
        assertNotNull(fixture.storage.screen());
    }

    @Test
    void userCloseReportsClientCancelAndServerCloseReportsProgrammaticClose() {
        final Fixture fixture = new Fixture();
        fixture.show("minecraft:custom_form", 4, 7L);
        final CompoundTag exit = new CompoundTag();
        exit.putBoolean("exit", true);
        fixture.respond(exit);
        assertNull(fixture.storage.screen());
        fixture.show("minecraft:custom_form", 6, 7L);
        fixture.closeScreen(9L);
        assertNotNull(fixture.storage.screen());
        fixture.closeScreen(null);
        assertNull(fixture.storage.screen());

        assertEquals(List.of("343:04000000" + name("clientcanceled"), "343:06000000" + name("programmaticcloseall")),
                fixture.serverbound);
        assertEquals(List.of("SHOW_DIALOG", "CLEAR_DIALOG", "SHOW_DIALOG", "CLEAR_DIALOG"), fixture.clientbound);
    }

    @Test
    void nativeFrontendReportsEachEditAtOnceAndKeepsTheScreenOpenUntilClosePress() {
        final Fixture fixture = new Fixture();
        fixture.user.get(ChannelStorage.class).addChannels(List.of(DataDrivenScreenMessage.CHANNEL));
        fixture.show("minecraft:custom_form", 4, 7L);
        final DataDrivenScreenUi.Binding volume = new DataDrivenScreenUi.Binding("minecraft", "custom_form_data_7", "layout[0].value");
        fixture.respond(edit(1, DataDrivenScreenMessage.SET, volume, 5D));
        fixture.respond(edit(2, DataDrivenScreenMessage.SET, volume, 6D));
        // A repeated edit number and a path the form does not bind are ignored.
        fixture.respond(edit(2, DataDrivenScreenMessage.SET, volume, 9D));
        fixture.respond(edit(3, DataDrivenScreenMessage.SET, new DataDrivenScreenUi.Binding("minecraft", "custom_form_data_7",
                "title"), "Changed"));
        fixture.respond(edit(4, DataDrivenScreenMessage.PRESS, new DataDrivenScreenUi.Binding("minecraft", "custom_form_data_7",
                "closeButton.onClick"), null));

        assertEquals(List.of(
                "332:" + update("layout[0].value", "00" + HexFormat.of().formatHex(doubleLe(5)), 1),
                "332:" + update("layout[0].value", "00" + HexFormat.of().formatHex(doubleLe(6)), 2),
                "332:" + update("closeButton.onClick", "00" + HexFormat.of().formatHex(doubleLe(1)), 1),
                "343:04000000" + name("clientcanceled")), fixture.serverbound);
        assertNull(fixture.storage.screen());
        // The frontend receives the screen, each edit's result with its acknowledgement, then the close.
        assertEquals(List.of(0L, 1L, 2L, 4L), fixture.messages.stream().map(DataDrivenScreenMessage::acknowledged).toList());
        assertEquals(6D, fixture.messages.get(2).form().controls().stream().filter(DataDrivenScreenUi.Slider.class::isInstance)
                .map(DataDrivenScreenUi.Slider.class::cast).findFirst().orElseThrow().value());
        assertNull(fixture.messages.getLast().form());
        assertTrue(fixture.clientbound.stream().noneMatch(type -> type.endsWith("DIALOG")));
    }

    @Test
    void theNativeScreenMessageKeepsRowsScrollViewsAndImages() {
        final var form = new DataDrivenScreenUi.Form("Title", List.of(new DataDrivenScreenUi.Scroll(List.of(
                new DataDrivenScreenUi.Text("Body", false, "minecraft:quiet"),
                new DataDrivenScreenUi.Image("textures/ui/a", "pack", 0.25, "Tip", null, false),
                new DataDrivenScreenUi.Row(List.of(new DataDrivenScreenUi.Button("Go", "", new DataDrivenScreenUi.Binding("s", "p", "go"),
                        false, false, "textures/ui/b", "pack", true))),
                new DataDrivenScreenUi.Slider("Level", "", new DataDrivenScreenUi.Binding("s", "p", "level"), 2, 0, 4, 0.5, false, 1)))),
                new DataDrivenScreenUi.Binding("s", "p", "close"), "modalForm");
        final var buffer = Unpooled.buffer();
        try {
            DataDrivenScreenMessage.TYPE.write(buffer, new DataDrivenScreenMessage(3, 8, form));
            assertEquals(new DataDrivenScreenMessage(3, 8, form), DataDrivenScreenMessage.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    private static CompoundTag edit(final long number, final String operation, final DataDrivenScreenUi.Binding binding, final Object value) {
        final CompoundTag payload = new CompoundTag();
        payload.putLong(DataDrivenScreenMessage.EDIT, number);
        payload.putString(DataDrivenScreenMessage.OPERATION, operation);
        payload.putString("store", binding.dataStore());
        payload.putString("property", binding.property());
        payload.putString("path", binding.path());
        if (value instanceof Double decimal) {
            payload.putDouble("value", decimal);
        } else if (value instanceof String text) {
            payload.putString("value", text);
        }
        return payload;
    }

    private static int index(final List<DataDrivenScreenUi.Element> elements, final Class<?> type) {
        for (int index = 0; index < elements.size(); index++) {
            if (type.isInstance(elements.get(index))) {
                return index;
            }
        }
        throw new AssertionError(type.getSimpleName());
    }

    private static String update(final String path, final String value, final int pathCount) {
        return name("minecraft") + name("custom_form_data_7") + name(path) + value + "01000000"
                + HexFormat.of().formatHex(new byte[]{(byte) pathCount, 0, 0, 0});
    }

    private static String name(final String value) {
        return String.format("%02x", value.length()) + HexFormat.of().formatHex(value.getBytes());
    }

    private static byte[] doubleLe(final double value) {
        final var buffer = Unpooled.buffer(8);
        try {
            buffer.writeDoubleLE(value);
            final byte[] bytes = new byte[8];
            buffer.readBytes(bytes);
            return bytes;
        } finally {
            buffer.release();
        }
    }

    private static final class Fixture {

        private final DataDrivenUiStorage storage = new DataDrivenUiStorage();
        private final List<String> serverbound = new ArrayList<>();
        private final List<String> clientbound = new ArrayList<>();
        private final List<DataDrivenScreenMessage> messages = new ArrayList<>();
        private final UserConnection user = mock(UserConnection.class);

        private Fixture() {
            final InventoryTracker inventory = mock(InventoryTracker.class);
            when(inventory.isNonInventoryScreenOpen()).thenAnswer(call -> this.storage.screen() != null);
            final Map<Class<?>, Object> storages = new HashMap<>(Map.of(
                    DataDrivenUiStorage.class, this.storage,
                    InventoryTracker.class, inventory,
                    ResourcePackStorage.class, new ResourcePackStorage(List.of()),
                    ChannelStorage.class, new ChannelStorage()));
            when(this.user.get(any())).thenAnswer(call -> storages.get(call.getArgument(0)));
            when(this.user.has(any())).thenAnswer(call -> storages.containsKey(call.getArgument(0)));
            final var info = mock(ProtocolInfo.class);
            when(info.getClientState()).thenReturn(State.PLAY);
            when(this.user.getProtocolInfo()).thenReturn(info);
            final Map<String, Object> form = new LinkedHashMap<>();
            form.put("title", "Settings");
            form.put("closeButton", new LinkedHashMap<>(Map.of("visible", false, "onClick", 0D)));
            final List<Object> layout = new ArrayList<>();
            layout.add(new LinkedHashMap<>(Map.of("visible", true, "slider_visible", true, "label", "Volume", "value", 3D,
                    "minValue", 0D, "maxValue", 10D, "step", 1D)));
            layout.add(new LinkedHashMap<>(Map.of("visible", true, "button_visible", true, "label", "Apply", "onClick", 0D)));
            form.put("layout", layout);
            this.storage.apply(new DataStoreAction.Change("minecraft", "custom_form_data_7", 1, form));
        }

        private void show(final String screenId, final long formId, final Long instanceId) {
            final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.DATA_DRIVEN_UI_SHOW_SCREEN, null, this.user);
            packet.write(BedrockTypes.STRING, screenId);
            packet.write(BedrockTypes.UNSIGNED_INT_LE, formId);
            packet.write(Types.BOOLEAN, instanceId != null);
            if (instanceId != null) {
                packet.write(BedrockTypes.UNSIGNED_INT_LE, instanceId);
            }
            packet.resetReader();
            this.capture(() -> DataDrivenUiPackets.handleShowScreen(packet));
            assertTrue(packet.isCancelled());
        }

        private void closeScreen(final Long formId) {
            final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.DATA_DRIVEN_UI_CLOSE_SCREEN, null, this.user);
            packet.write(Types.BOOLEAN, formId != null);
            if (formId != null) {
                packet.write(BedrockTypes.UNSIGNED_INT_LE, formId);
            }
            packet.resetReader();
            this.capture(() -> DataDrivenUiPackets.handleCloseScreen(packet));
        }

        private void respond(final CompoundTag payload) {
            final var packet = new PacketWrapperImpl(ServerboundPackets26_3.CUSTOM_CLICK_ACTION, null, this.user);
            this.capture(() -> assertTrue(DataDrivenUiPackets.handleResponse(packet,
                    this.storage.screen().responseIdentifier(), payload)));
            assertTrue(packet.isCancelled());
        }

        private void capture(final Runnable action) {
            try (MockedStatic<PacketWrapper> wrappers = mockStatic(PacketWrapper.class)) {
                wrappers.when(() -> PacketWrapper.create(any(PacketType.class), any(UserConnection.class))).thenAnswer(call -> {
                    final PacketType type = call.getArgument(0);
                    final var packet = spy(new PacketWrapperImpl(type, null, this.user));
                    doAnswer(send -> {
                        final var buffer = Unpooled.buffer();
                        try {
                            packet.writeToBuffer(buffer);
                            final int id = Types.VAR_INT.readPrimitive(buffer);
                            final byte[] bytes = new byte[buffer.readableBytes()];
                            buffer.readBytes(bytes);
                            this.serverbound.add(id + ":" + HexFormat.of().formatHex(bytes));
                        } finally {
                            buffer.release();
                        }
                        return null;
                    }).when(packet).sendToServer(BedrockProtocol.class);
                    doAnswer(send -> {
                        this.clientbound.add(((ClientboundPackets26_3) type).name());
                        if (type == ClientboundPackets26_3.CUSTOM_PAYLOAD) {
                            final var buffer = Unpooled.buffer();
                            try {
                                packet.writeToBuffer(buffer);
                                Types.VAR_INT.readPrimitive(buffer);
                                assertEquals(DataDrivenScreenMessage.CHANNEL, Types.STRING.read(buffer));
                                this.messages.add(DataDrivenScreenMessage.TYPE.read(buffer));
                            } finally {
                                buffer.release();
                            }
                        }
                        return null;
                    }).when(packet).send(BedrockProtocol.class);
                    return packet;
                });
                action.run();
            }
        }

    }

}
