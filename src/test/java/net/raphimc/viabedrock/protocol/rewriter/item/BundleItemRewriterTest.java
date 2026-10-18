/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.rewriter.item;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.time.Duration;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BundleItemRewriterTest {

    @BeforeAll
    static void initializeStructuredDataKeys() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void zeroIdentityTranslatesContentsAndUpdatesWithoutChangingAnotherBundle() throws ReflectiveOperationException {
        final Fixture fixture = new Fixture();
        final BundleContainer zero = fixture.register(0);
        final BundleContainer one = fixture.register(1);
        final BedrockItem[] contents = BedrockItem.emptyArray(64);
        contents[0] = item(306, 4, 4);
        contents[1] = item(523, 3, 5);
        zero.setItems(contents);
        final BedrockItem[] otherContents = BedrockItem.emptyArray(64);
        otherContents[0] = item(331, 2, 6);
        one.setItems(otherContents);

        final Item[] translated = fixture.translate(bundle(0));
        assertEquals(2, translated.length);
        assertEquals(523, translated[0].identifier());
        assertEquals(3, translated[0].amount());
        assertEquals(306, translated[1].identifier());
        assertEquals(4, translated[1].amount());
        assertEquals(0, zero.requestSlotInfo(1, 5).container().dynamicId());

        zero.setItem(0, item(523, 3, 5));
        zero.setItem(1, BedrockItem.empty());
        assertEquals(1, fixture.translate(bundle(0)).length);
        assertEquals(523, fixture.translate(bundle(0))[0].identifier());
        assertEquals(331, fixture.translate(bundle(1))[0].identifier());
        assertEquals(6, one.getItem(0).netId());
    }

    @Test
    void missingOrMistypedIdentityDoesNotAliasTheZeroBundle() throws ReflectiveOperationException {
        final Fixture fixture = new Fixture();
        fixture.register(0);
        final BedrockItem item = new BedrockItem(864);
        assertNull(fixture.translate(item));
        item.setTag(new CompoundTag());
        assertNull(fixture.translate(item));
        item.tag().putByte("bundle_id", (byte) 0);
        assertNull(fixture.translate(item));
        item.tag().putLong("bundle_id", 0L);
        assertNull(fixture.translate(item));
        item.tag().putString("bundle_id", "0");
        assertNull(fixture.translate(item));
        assertNull(fixture.translate(bundle(2)));
        assertEquals(0, fixture.translate(bundle(0)).length);
    }

    @Test
    void sparseContentsRetainItemsAfterGapsInNewestFirstOrder() throws ReflectiveOperationException {
        final Fixture fixture = new Fixture();
        final BundleContainer contents = fixture.register(0);
        contents.setItem(0, item(306, 4, 4));
        contents.setItem(3, item(523, 3, 5));
        contents.setItem(63, item(331, 2, 6));
        final Item[] translated = fixture.translate(bundle(0));
        assertEquals(3, translated.length);
        assertEquals(331, translated[0].identifier());
        assertEquals(2, translated[0].amount());
        assertEquals(523, translated[1].identifier());
        assertEquals(3, translated[1].amount());
        assertEquals(306, translated[2].identifier());
        assertEquals(4, translated[2].amount());
    }

    @Test
    void dynamicWireIdentityDistinguishesZeroFromAbsenceAndKeepsAllUnsignedBits() {
        final FullContainerName absent = new FullContainerName(ContainerEnumName.DynamicContainer, null);
        assertNotEquals(absent, BundleContainer.storageContainerName(bundle(0)));
        for (final int id : new int[] {0, 1, Integer.MAX_VALUE, Integer.MIN_VALUE, -1}) {
            final FullContainerName name = BundleContainer.storageContainerName(bundle(id));
            assertEquals(ContainerEnumName.DynamicContainer, name.name());
            assertEquals(id, name.dynamicId());
            final ByteBuf buffer = Unpooled.buffer();
            try {
                BedrockTypes.FULL_CONTAINER_NAME.write(buffer, name);
                assertEquals(name, BedrockTypes.FULL_CONTAINER_NAME.read(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void cyclicContentsRejectBeforeConversionAndRepairDoesNotLeakTraversalState() throws ReflectiveOperationException {
        final Fixture fixture = new Fixture();
        final BundleContainer zero = fixture.register(0);
        final BundleContainer one = fixture.register(1);
        zero.setItem(0, bundle(1));
        one.setItem(0, bundle(0));
        final Item rejected = fixture.translateItem(bundle(0));
        assertEquals(864, rejected.identifier());
        assertEquals(1, rejected.amount());
        assertNull(rejected.dataContainer().get(VersionedTypes.V26_3.structuredDataKeys().bundleContents));
        assertEquals(0, one.getItem(0).tag().getInt("bundle_id"));
        one.setItem(0, item(306, 4, 40));
        final Item[] nested = fixture.translate(bundle(0))[0].dataContainer()
                .get(VersionedTypes.V26_3.structuredDataKeys().bundleContents);
        assertEquals(1, nested.length);
        assertEquals(306, nested[0].identifier());
        assertEquals(4, nested[0].amount());
        assertEquals(40, one.getItem(0).netId());
    }

    @Test
    void deepContentsPreserveNestedItemsAndSharedChildrenButRejectExcessiveDepth() throws ReflectiveOperationException {
        final Fixture fixture = new Fixture();
        for (int id = 0; id < 16; id++) {
            fixture.register(id).setItem(0, id == 15 ? item(306, 4, 40) : bundle(id + 1));
        }
        fixture.registry.get(new FullContainerName(ContainerEnumName.DynamicContainer, 0)).setItem(1, bundle(15));
        final Item[] root = fixture.translate(bundle(0));
        assertEquals(2, root.length);
        assertEquals(306, root[0].dataContainer().get(VersionedTypes.V26_3.structuredDataKeys().bundleContents)[0].identifier());
        Item item = root[1];
        for (int depth = 1; depth < 16; depth++) {
            item = item.dataContainer().get(VersionedTypes.V26_3.structuredDataKeys().bundleContents)[0];
        }
        assertEquals(306, item.identifier());
        assertEquals(4, item.amount());
        for (int id = 16; id < 66; id++) {
            fixture.register(id).setItem(0, id == 65 ? item(306, 1, 41) : bundle(id + 1));
        }
        fixture.registry.get(new FullContainerName(ContainerEnumName.DynamicContainer, 15)).setItem(0, bundle(16));
        assertNull(fixture.translate(bundle(0)));
        assertEquals(41, fixture.registry.get(new FullContainerName(ContainerEnumName.DynamicContainer, 65)).getItem(0).netId());
        for (int id = 70; id <= 86; id++) {
            final BundleContainer container = fixture.register(id);
            if (id < 86) {
                container.setItem(0, bundle(id + 1));
            }
        }
        Item boundary = fixture.convert(bundle(70));
        for (int depth = 0; depth < 16; depth++) {
            boundary = boundary.dataContainer().get(VersionedTypes.V26_3.structuredDataKeys().bundleContents)[0];
        }
        assertEquals(0, boundary.dataContainer().get(VersionedTypes.V26_3.structuredDataKeys().bundleContents).length);
        fixture.registry.get(new FullContainerName(ContainerEnumName.DynamicContainer, 86)).setItem(0, bundle(87));
        fixture.register(87);
        assertNull(fixture.translate(bundle(70)));
    }

    @Test
    void sharedHighFanoutGraphOmitsUnrepresentableMetadataWithoutExpandingIt() throws ReflectiveOperationException {
        final Fixture fixture = new Fixture();
        for (int id = 0; id < 17; id++) {
            final BundleContainer container = fixture.register(id);
            if (id < 16) {
                for (int slot = 0; slot < 64; slot++) {
                    container.setItem(slot, bundle(id + 1));
                }
            }
        }
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertNull(fixture.translate(bundle(0))));
        final BundleContainer root = fixture.registry.get(new FullContainerName(ContainerEnumName.DynamicContainer, 0));
        assertEquals(1, root.getItem(63).tag().getInt("bundle_id"));
        root.setItems(BedrockItem.emptyArray(64));
        root.setItem(0, item(306, 4, 40));
        assertEquals(4, fixture.translate(bundle(0))[0].amount());
        root.setItem(0, bundle(16));
        root.getItem(0).setAmount(17);
        assertNull(fixture.translate(bundle(0)));
        assertEquals(17, root.getItem(0).amount());
    }

    private static BedrockItem bundle(final int id) {
        final BedrockItem bundle = new BedrockItem(864);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("bundle_id", id);
        bundle.setTag(tag);
        return bundle;
    }

    private static BedrockItem item(final int identifier, final int amount, final int networkId) {
        final BedrockItem item = new BedrockItem(identifier);
        item.setAmount(amount);
        item.setNetId(networkId);
        return item;
    }

    private static final class Fixture {
        private final Map<FullContainerName, BundleContainer> registry = new HashMap<>();
        private final UserConnection user;
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final ViaBedrockPlatform platform = mock(ViaBedrockPlatform.class);

        private Fixture() {
            when(this.platform.getLogger()).thenReturn(Logger.getLogger(BundleItemRewriterTest.class.getName()));
            this.user = (UserConnection) Proxy.newProxyInstance(
                    UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                    (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
            this.storage.put(InventoryTracker.class, new InventoryTracker(this.user) {
                @Override
                public BundleContainer getDynamicContainer(final FullContainerName containerName) {
                    return Fixture.this.registry.get(containerName);
                }
            });
            final ItemRewriter rewriter = mock(ItemRewriter.class);
            when(rewriter.isBundle(any())).thenAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == 864);
            when(rewriter.javaItems(any(BedrockItem[].class))).thenCallRealMethod();
            when(rewriter.javaItem(any(BedrockItem.class))).thenAnswer(call -> this.convert(call.getArgument(0)));
            this.storage.put(ItemRewriter.class, rewriter);
        }

        private BundleContainer register(final int id) {
            final FullContainerName name = new FullContainerName(ContainerEnumName.DynamicContainer, id);
            final BundleContainer container = new BundleContainer(this.user, name);
            this.registry.put(name, container);
            return container;
        }

        private Item[] translate(final BedrockItem source) throws ReflectiveOperationException {
            return this.translateItem(source).dataContainer().get(VersionedTypes.V26_3.structuredDataKeys().bundleContents);
        }

        private Item translateItem(final BedrockItem source) throws ReflectiveOperationException {
            try (var platform = mockStatic(ViaBedrock.class)) {
                platform.when(ViaBedrock::getPlatform).thenReturn(this.platform);
                return this.convert(source);
            }
        }

        private Item convert(final BedrockItem source) throws ReflectiveOperationException {
            if (source.isEmpty()) {
                return StructuredItem.empty();
            }
            final StructuredDataContainer data = new StructuredDataContainer();
            final FullMappings mappings = (FullMappings) Proxy.newProxyInstance(FullMappings.class.getClassLoader(),
                    new Class<?>[]{FullMappings.class}, (proxy, method, args) -> 0);
            final Field lookup = StructuredDataContainer.class.getDeclaredField("lookup");
            lookup.setAccessible(true);
            lookup.set(data, mappings);
            final Item result = new StructuredItem(source.identifier(), source.amount(), data);
            if (source.identifier() == 864) {
                new BundleItemRewriter().toJava(this.user, source, result);
            }
            return result;
        }

    }

}
