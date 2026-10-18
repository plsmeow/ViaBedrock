/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSection;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSectionImpl;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContainerLifecyclePacketTest {

    private static final BlockPosition POSITION = new BlockPosition(0, 64, 0);
    private static Field mappingsField;
    private static Object previousMappings;

    @BeforeAll
    static void loadContainerMappings() throws Exception {
        // Use the target version's actual menu registry, without loading unrelated pack mappings.
        final var menus = new ArrayList<String>();
        try (var reader = resource("java/via_mappings.json")) {
            for (var menu : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("menus")) {
                menus.add("minecraft:" + menu.getAsString());
            }
        }
        final var mappings = new EnumMap<ContainerType, Integer>(ContainerType.class);
        try (var reader = resource("custom/container_mappings.json")) {
            for (var entry : JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
                if (!entry.getValue().isJsonNull()) {
                    final int id = menus.indexOf(entry.getValue().getAsString());
                    assertTrue(id >= 0);
                    mappings.put(ContainerType.valueOf(entry.getKey()), id);
                }
            }
        }
        mappingsField = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("bedrockToJavaContainers");
        mappingsField.setAccessible(true);
        previousMappings = mappingsField.get(BedrockProtocol.MAPPINGS);
        mappingsField.set(BedrockProtocol.MAPPINGS, mappings);
    }

    @AfterAll
    static void restoreMappings() throws Exception {
        mappingsField.set(BedrockProtocol.MAPPINGS, previousMappings);
    }

    @Test
    void sameMenuReopenedAfterUnflaggedCloseStaysOpenWithoutClientClose() throws Exception {
        try (var f = new Fixture()) {
            f.tag = CustomBlockTags.CHEST;
            f.open(-1, "container.chest");
            final Container menu = f.inventory.getCurrentContainer();
            for (int cycle = 0; cycle < 3; cycle++) {
                assertTrue(f.translate(ClientboundBedrockPackets.CONTAINER_CLOSE, input -> {
                    input.writeByte(8);
                    input.writeByte(ContainerType.NONE.getValue());
                    input.writeBoolean(false);
                }));
                assertTrue(f.translate(ClientboundBedrockPackets.CONTAINER_OPEN, input -> {
                    input.writeByte(8);
                    input.writeByte(ContainerType.CONTAINER.getValue());
                    BedrockTypes.BLOCK_POSITION.write(input, POSITION);
                    BedrockTypes.VAR_LONG.write(input, -1L);
                }));
                assertSame(menu, f.inventory.getCurrentContainer());
            }
            f.packets.verifyNoInteractions();
        }
    }

    @Test
    void loadedBlockWithoutStorageActorIgnoresOpenWithoutReply() throws Exception {
        for (final String tag : new String[]{null, CustomBlockTags.FURNACE}) {
            try (var f = new Fixture()) {
                f.tag = tag;
                assertTrue(f.translate(ClientboundBedrockPackets.CONTAINER_OPEN, input -> openAtPosition(input, 8)));
                assertNull(f.inventory.getCurrentContainer());

                // The block check precedes the open-screen check, so an open menu gets no client close either.
                f.tag = CustomBlockTags.CHEST;
                f.open(-1, "container.chest");
                final Container menu = f.inventory.getCurrentContainer();
                f.tag = tag;
                assertTrue(f.translate(ClientboundBedrockPackets.CONTAINER_OPEN, input -> openAtPosition(input, 9)));
                assertSame(menu, f.inventory.getCurrentContainer());
                f.packets.verifyNoInteractions();
            }
        }
    }

    @Test
    void actorOwnedMenuIgnoresChestAtPlaceholderPosition() throws Exception {
        try (var f = new Fixture()) {
            f.tag = CustomBlockTags.CHEST;
            f.open(123, "container.chest");
            assertNull(f.inventory.getCurrentContainer().position());
            assertEquals(Container.BlockBinding.SERVER, f.inventory.getCurrentContainer().blockBinding());
            assertEquals(1, f.inventory.currentContainerGeneration());
            final var origin = f.inventory.currentContainerOpenContext();
            assertEquals(123, origin.actorUniqueId());
            assertEquals(POSITION, origin.position());
            assertEquals(ContainerType.CONTAINER.getValue(), Byte.toUnsignedInt(origin.nativeType()));
            f.player.setPosition(new Position3f(500, 64, 500));
            f.inventory.tick();
            assertNotNull(f.inventory.getCurrentContainer());
            f.packets.verifyNoInteractions();
            f.take(ContainerEnumName.LevelEntityContainer);
        }
    }

    @Test
    void vehicleTranslationRetainsOriginalNativeTypeAndActorPosition() throws Exception {
        try (var f = new Fixture()) {
            final Entity boat = new Entity(f.user, 123, 45, "minecraft:chest_boat", 47, new UUID(0, 1), null);
            when(f.entities.getEntityByUid(123)).thenReturn(boat);
            f.open(123, "container.chest", ContainerType.CHEST_BOAT);
            final Container menu = f.inventory.getCurrentContainer();
            assertEquals(ContainerType.CONTAINER, menu.type());
            assertEquals(Container.BlockBinding.SERVER, menu.blockBinding());
            assertNull(menu.position());
            final var origin = f.inventory.currentContainerOpenContext();
            assertEquals(ContainerType.CONTAINER.getValue(), Byte.toUnsignedInt(origin.nativeType()));
            assertEquals(POSITION, origin.position());
            assertEquals(boat.uniqueId(), origin.actorUniqueId());
        }
    }

    @Test
    void physicalChestStillClosesOnBreakAndItsSnapshotRetainsTheBinding() throws Exception {
        try (var f = new Fixture()) {
            f.tag = CustomBlockTags.CHEST;
            f.open(-1, "container.chest");
            final Container original = f.inventory.getCurrentContainer();
            assertTrue(original.isBlockBound());
            f.tag = null;
            final Container snapshot = original.copy();
            snapshot.resolveBlockBinding();
            assertTrue(snapshot.isBlockBound());
            f.inventory.tick();
            f.assertClosed(original);
        }
    }

    @Test
    void physicalChestClosesAtRealDistanceWithoutTreatingUnloadedChunkAsAir() throws Exception {
        try (var f = new Fixture()) {
            f.tag = CustomBlockTags.CHEST;
            f.open(-1, "container.chest");
            final Container original = f.inventory.getCurrentContainer();
            f.section = null;
            f.tag = null;
            f.inventory.tick();
            assertSame(original, f.inventory.getCurrentContainer());
            f.packets.verifyNoInteractions();
            f.player.setPosition(new Position3f(7, 64, 0));
            f.inventory.tick();
            f.assertClosed(original);
        }
    }

    @Test
    void containerOpenInMissingChunkOpensNothing() throws Exception {
        try (var f = new Fixture()) {
            f.section = null;
            f.tag = CustomBlockTags.CHEST;
            assertTrue(f.translate(ClientboundBedrockPackets.CONTAINER_OPEN, input -> openAtPosition(input, 8)));
            assertNull(f.inventory.getCurrentContainer());
            assertTrue(f.deferred.isEmpty());
            f.packets.verifyNoInteractions();
        }
    }

    @Test
    void openInPendingSubchunkWaitsAndThenBindsTheArrivedStorageBlock() throws Exception {
        for (final String tag : new String[]{CustomBlockTags.BARREL, CustomBlockTags.SHULKER_BOX}) {
            try (var f = new Fixture()) {
                f.section = new BedrockChunkSectionImpl();
                assertTrue(f.translate(ClientboundBedrockPackets.CONTAINER_OPEN, input -> openAtPosition(input, 8)));
                assertNull(f.inventory.getCurrentContainer());
                final ByteBuf expected = Unpooled.buffer();
                try {
                    openAtPosition(expected, 8);
                    assertArrayEquals(ByteBufUtil.getBytes(expected), f.deferred.getFirst());
                } finally {
                    expected.release();
                }
                f.packets.verifyNoInteractions();

                // The chunk tracker replays the held packet once its subchunk loads.
                f.section = new BedrockChunkSectionImpl(true);
                f.tag = tag;
                f.open(-1, tag.equals(CustomBlockTags.BARREL) ? "container.barrel" : "container.shulkerbox");
                assertEquals(Container.BlockBinding.BLOCK, f.inventory.getCurrentContainer().blockBinding());
                f.take(tag.equals(CustomBlockTags.BARREL)
                        ? ContainerEnumName.BarrelContainer : ContainerEnumName.ShulkerBoxContainer);
            }
        }
    }

    @Test
    void barrelKeepsItsPhysicalTitleAndCustomNamesOverrideTheFallback() throws Exception {
        try (var f = new Fixture()) {
            f.tag = CustomBlockTags.BARREL;
            f.open(-1, "container.barrel");
            assertTrue(f.inventory.getCurrentContainer().isBlockBound());
        }
        try (var f = new Fixture()) {
            f.tag = CustomBlockTags.CHEST;
            final CompoundTag blockEntity = new CompoundTag();
            blockEntity.putString("CustomName", "Social Menu");
            f.blockEntity = new BedrockBlockEntity(POSITION, blockEntity);
            f.storage.put(ResourcePackStorage.class, new ResourcePackStorage(List.of()));
            f.open(-1, null);
            assertEquals("Social Menu", f.inventory.getCurrentContainer().title().asUnformattedString());
        }
    }

    private static void openAtPosition(final ByteBuf input, final int containerId) throws Exception {
        input.writeByte(containerId);
        input.writeByte(ContainerType.CONTAINER.getValue());
        BedrockTypes.BLOCK_POSITION.write(input, POSITION);
        BedrockTypes.VAR_LONG.write(input, -1L);
    }

    private static InputStreamReader resource(final String path) {
        return new InputStreamReader(java.util.Objects.requireNonNull(ContainerLifecyclePacketTest.class
                .getResourceAsStream("/assets/viabedrock/data/" + path)), StandardCharsets.UTF_8);
    }

    private static final class Fixture implements AutoCloseable {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final EntityTracker entities = mock(EntityTracker.class);
        private final ClientPlayerEntity player = new ClientPlayerEntity(this.user, 1, UUID.randomUUID(),
                new PlayerAbilities(1, (byte) 0, (byte) 0));
        private final TestProtocol protocol = new TestProtocol();
        private final MockedStatic<PacketFactory> packets = mockStatic(PacketFactory.class);
        private final MockedStatic<ViaBedrock> via = mockStatic(ViaBedrock.class);
        private BedrockChunkSection section = new BedrockChunkSectionImpl(true);
        private BedrockBlockEntity blockEntity;
        private String tag;
        private final List<byte[]> deferred = new ArrayList<>();

        private Fixture() {
            when(this.user.get(any())).thenAnswer(call -> this.storage.get(call.getArgument(0)));
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(ChannelStorage.class, new ChannelStorage());
            this.storage.put(InventoryRequestTracker.class, new InventoryRequestTracker(this.user));
            when(this.entities.getClientPlayer()).thenReturn(this.player);
            this.storage.put(EntityTracker.class, this.entities);
            final ChunkTracker chunks = mock(ChunkTracker.class);
            when(chunks.getChunkSection(POSITION)).thenAnswer(call -> this.section);
            when(chunks.getBlockEntity(POSITION)).thenAnswer(call -> this.blockEntity);
            when(chunks.deferContainerOpen(eq(POSITION), any())).thenAnswer(call -> {
                if (this.section == null || !this.section.hasPendingBlockUpdates()) {
                    return false;
                }
                this.deferred.add(call.getArgument(1));
                return true;
            });
            this.storage.put(ChunkTracker.class, chunks);
            final BlockStateRewriter blocks = mock(BlockStateRewriter.class);
            when(blocks.tag(anyInt())).thenAnswer(call -> this.tag);
            this.storage.put(BlockStateRewriter.class, blocks);
            this.storage.put(ItemRewriter.class, mock(ItemRewriter.class));
            final ViaBedrockPlatform platform = mock(ViaBedrockPlatform.class);
            when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
            this.via.when(ViaBedrock::getPlatform).thenReturn(platform);
            this.player.setPosition(new Position3f(0.5F, 64.5F, 0.5F));
        }

        private void open(final long actorId, final String expectedTitle) throws Exception {
            this.open(actorId, expectedTitle, ContainerType.CONTAINER);
        }

        private void open(final long actorId, final String expectedTitle, final ContainerType screenType) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            final ByteBuf output = Unpooled.buffer();
            try {
                input.writeByte(8);
                input.writeByte(ContainerType.CONTAINER.getValue());
                BedrockTypes.BLOCK_POSITION.write(input, POSITION);
                BedrockTypes.VAR_LONG.write(input, actorId);
                final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.CONTAINER_OPEN, input, this.user);
                this.protocol.translate(packet);
                assertFalse(packet.isCancelled());
                packet.writeToBuffer(output);
                assertEquals(ClientboundPackets26_3.OPEN_SCREEN.getId(), Types.VAR_INT.read(output));
                assertEquals(8, Types.VAR_INT.read(output));
                assertEquals(BedrockProtocol.MAPPINGS.getBedrockToJavaContainers().get(screenType),
                        Types.VAR_INT.read(output));
                final var title = Types.TAG.read(output);
                if (expectedTitle != null) {
                    assertEquals(expectedTitle, assertInstanceOf(CompoundTag.class, title).getString("translate"));
                } else {
                    assertEquals("Social Menu", assertInstanceOf(StringTag.class, title).getValue());
                }
                assertEquals(0, input.readableBytes());
                assertEquals(0, output.readableBytes());
            } finally {
                input.release();
                output.release();
            }
        }

        private boolean translate(final ClientboundBedrockPackets id, final PacketBody body) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            try {
                body.write(input);
                final PacketWrapper packet = new PacketWrapperImpl(id, input, this.user);
                this.protocol.translate(packet);
                return packet.isCancelled();
            } finally {
                input.release();
            }
        }

        private void assertClosed(final Container original) {
            assertNull(this.inventory.getCurrentContainer());
            assertSame(original, this.inventory.getPendingCloseContainer());
            this.packets.verify(() -> PacketFactory.sendJavaContainerClose(this.user, (byte) 8));
            this.packets.verify(() -> PacketFactory.sendBedrockContainerClose(this.user, (byte) 8, ContainerType.NONE));
        }

        private void take(final ContainerEnumName expectedSource) {
            final Container menu = this.inventory.getCurrentContainer();
            final BedrockItem stack = new BedrockItem(1);
            stack.setAmount(4);
            stack.setNetId(47);
            menu.setItem(3, stack);
            final ItemStackRequestInfo[] captured = new ItemStackRequestInfo[1];
            this.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any()))
                    .thenAnswer(call -> {
                        captured[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                        return null;
                    });
            assertTrue(menu.handleClick(0, (short) 3, (byte) 0, ContainerInput.PICKUP));
            assertNotNull(captured[0]);
            final var action = assertInstanceOf(ItemStackRequestAction.TakeAction.class, captured[0].actions().getFirst());
            assertEquals(expectedSource, action.source().container().name());
            assertEquals(3, action.source().slot());
            assertEquals(47, action.source().stackNetworkId());
            assertEquals(4, action.count());
            assertTrue(menu.getItem(3).isEmpty());
            assertEquals(4, this.inventory.getHudContainer().getItem(0).amount());
        }

        @Override
        public void close() {
            this.via.close();
            this.packets.close();
        }
    }

    @FunctionalInterface
    private interface PacketBody {
        void write(ByteBuf input) throws Exception;
    }

    private static final class TestProtocol extends BedrockProtocol {

        private TestProtocol() {
            InventoryPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
