/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.item.BedrockItemType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackContext;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackDescriptorType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

class ItemRegistryTest {

    @Test
    void storagePoliciesKeepTheirDefinitionOwnerAndDoNotBorrowMutablePacketFields() {
        final var storage = new CompoundTag();
        storage.putInt("max_slots", 64);
        storage.putByte("allow_nested_storage_items", (byte) 1);
        storage.put("allowed_items", new ListTag<>(CompoundTag.class));
        final var blocked = new CompoundTag();
        blocked.putString("name", "minecraft:shulker_box");
        final var banned = new ListTag<>(CompoundTag.class);
        banned.add(blocked);
        storage.put("banned_items", banned);
        final var components = new CompoundTag();
        components.put("minecraft:storage_item", storage);
        final var first = component("test:first_storage", 30011, ItemVersion.DataDriven, components);
        storage.putInt("max_slots", 3);
        storage.putByte("allow_nested_storage_items", (byte) 0);
        blocked.putString("name", "minecraft:stone");
        final var second = component("test:second_storage", 30011, ItemVersion.DataDriven, components);
        final var registry = new ItemRegistry(new ItemEntry[]{first, second});
        final var retained = new BedrockItem(registry.definition("test:first_storage"), (short) 0, (byte) 1);
        final var original = registry.storageProperties(retained).policy();
        assertEquals(new ItemStoragePolicy(64, true, List.of(), List.of(Map.of("name", "minecraft:shulker_box"))), original);
        assertEquals(new ItemStoragePolicy(3, false, List.of(), List.of(Map.of("name", "minecraft:stone"))),
                registry.storageProperties(new BedrockItem(30011)).policy());
        components.clear();
        registry.registrations().getFirst().componentData().clear();
        assertEquals("minecraft:shulker_box", original.bannedItems().getFirst().get("name"));
        assertThrows(UnsupportedOperationException.class, () -> original.bannedItems().clear());
        assertThrows(UnsupportedOperationException.class, () -> original.bannedItems().getFirst().put("name", "minecraft:stone"));
    }

    @Test
    void emptyDeclarationsKeepBuiltinAndLateBlockDefinitions() {
        final var registry = new ItemRegistry(new ItemEntry[0]);
        assertTrue(registry.registrations().isEmpty());
        assertNotNull(registry.definition("minecraft:apple"));
        assertNotNull(registry.definition("minecraft:stone"));
        assertSame(registry.definition("minecraft:apple"), registry.definition(257));
        assertNull(registry.definition(0));
        assertNull(registry.definition(-1));
        assertNull(registry.definition("test:missing"));
        assertThrows(UnsupportedOperationException.class, () -> registry.definitions().clear());
        assertThrows(UnsupportedOperationException.class, () -> registry.ids().clear());
    }

    @Test
    void numericCollisionsRetainBothNamesAndSelectTheNativeTraversalOwner() {
        final var first = entry("test:custom_first", 30010, ItemVersion.Legacy);
        final var second = entry("test:custom_second", 30010, ItemVersion.Legacy);
        final var registry = new ItemRegistry(new ItemEntry[]{first, second});
        assertNotSame(registry.definition(first.identifier()), registry.definition(second.identifier()));
        assertEquals(30010, registry.definition(first.identifier()).id());
        assertEquals(30010, registry.definition(second.identifier()).id());
        assertSame(registry.definition(second.identifier()), registry.definition(30010));
        assertEquals(List.of(first, second), registry.registrations());
        assertSame(registry.definition(30010), registry.definition(30010 + 65536));
    }

    @Test
    void builtinNumericOwnerSurvivesCustomCollisionWithoutRemovingItsName() {
        final var registry = new ItemRegistry(new ItemEntry[]{entry("test:apple_collision", 257, ItemVersion.Legacy)});
        assertEquals(257, registry.definition("test:apple_collision").id());
        assertSame(registry.definition("minecraft:apple"), registry.definition(257));
        assertNotSame(registry.definition("test:apple_collision"), registry.definition(257));
    }

    @Test
    void constructedStacksRetainReceiversAcrossCopiesAndExplicitIdentifierChanges() {
        final var registry = new ItemRegistry(new ItemEntry[]{entry("minecraft:charcoal", 257, ItemVersion.Legacy)});
        final var selected = registry.definition("minecraft:charcoal");
        final var stack = new BedrockItem(selected, (short) 0, (byte) 1);
        final var numeric = new BedrockItem(257);
        assertSame(selected, registry.definition(stack));
        assertSame(registry.definition("minecraft:apple"), registry.definition(numeric));
        assertNotEquals(stack, numeric);
        assertFalse(registry.sameDefinition(stack, numeric));
        assertFalse(registry.sameItem(stack, numeric));
        final var copy = stack.copy();
        assertEquals(stack, copy);
        assertEquals(stack.hashCode(), copy.hashCode());
        assertSame(selected, registry.definition(copy));
        assertTrue(registry.sameDefinition(stack, copy));
        assertTrue(registry.sameItem(stack, copy));
        final var other = new ItemRegistry(new ItemEntry[]{entry("minecraft:charcoal", 257, ItemVersion.Legacy)});
        final var independent = new BedrockItem(other.definition("minecraft:charcoal"), (short) 0, (byte) 1);
        assertFalse(registry.sameDefinition(stack, independent));
        assertTrue(registry.sameItem(stack, independent));
        copy.setIdentifier(257);
        assertNull(copy.definition());
        assertSame(registry.definition("minecraft:apple"), registry.definition(copy));
        assertFalse(registry.sameItem(stack, copy));
    }

    @Test
    void canonicalConstructionDoesNotParseAnExistingDefinitionNameAgain() {
        final var registry = new ItemRegistry(new ItemEntry[]{entry("test:marker", 30012, ItemVersion.DataDriven), entry("test:tile.tile.marker", 30011, ItemVersion.DataDriven)});
        final var selected = registry.definition("test:tile.marker");
        assertNotNull(selected);
        assertSame(selected, registry.lookup(new NativeItemName(selected.identifier(), 3)).definition());
        assertSame(registry.definition("test:marker"), registry.lookup(selected.identifier(), 3).definition());
        assertEquals(3, registry.lookup(new NativeItemName(selected.identifier(), 3)).auxiliary());
    }

    @Test
    void rawStagingKeysDetermineWhetherTheBuiltinOrComponentSurvives() {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("element_39", 30011, ItemVersion.DataDriven),
                entry("minecraft:element_40", 30012, ItemVersion.DataDriven)});
        assertTrue(registry.componentItems().contains("minecraft:element_39"));
        assertFalse(registry.componentItems().contains("minecraft:element_40"));
        assertEquals(30011, registry.definition("minecraft:element_39").id());
        assertEquals(30012, registry.definition("minecraft:element_40").id());
        assertNotNull(registry.definition("minecraft:item.element_39"));
    }

    @Test
    void explicitConstructionKeepsItsClassAcrossLaterDeclarations() {
        for (final ItemVersion first : List.of(ItemVersion.Legacy, ItemVersion.DataDriven)) {
            final ItemVersion second = first == ItemVersion.Legacy ? ItemVersion.DataDriven : ItemVersion.Legacy;
            final var registry = new ItemRegistry(new ItemEntry[]{
                    entry("test:item", 30011, first), entry("test:item", 30012, second)});
            assertEquals(first == ItemVersion.DataDriven, registry.componentItems().contains("test:item"));
            assertEquals(30012, registry.definition("test:item").id());
            assertSame(registry.definition("test:item"), registry.definition(30012));
        }
    }

    @Test
    void invalidNetworkIdsDoNotRemoveConstructedDefinitionsOrSuppressTheirReaders() {
        final var properties = new CompoundTag();
        properties.putInt("max_stack_size", 16);
        final var components = new CompoundTag();
        components.put("item_properties", properties);
        final var registry = new ItemRegistry(new ItemEntry[]{
                component("test:item", -1, ItemVersion.DataDriven, components)});
        assertNotNull(registry.definition("test:item"));
        assertTrue(registry.definition("test:item").id() > 850);
        assertSame(registry.definition("test:item"), registry.definition(registry.definition("test:item").id()));
        assertEquals(16, registry.stackingProperties().get("test:item").maximum());
        assertNull(registry.definition(-1));
        final var absent = new ItemRegistry(new ItemEntry[]{entry("test:absent", -1, ItemVersion.None)});
        assertNull(absent.definition("test:absent"));
    }

    @Test
    void componentReadersUseExactRawKeysAfterEveryFactoryHasBeenConstructed() {
        final var properties = new CompoundTag();
        properties.putInt("max_stack_size", 1);
        final var components = new CompoundTag();
        components.put("item_properties", properties);
        final var registry = new ItemRegistry(new ItemEntry[]{
                component("test:item", 30011, ItemVersion.None, components),
                entry("test:item", 30012, ItemVersion.DataDriven),
                component("test:late", 30013, ItemVersion.None, components),
                component("TEST:UPPER", 30014, ItemVersion.DataDriven, components)});
        assertEquals(1, registry.stackingProperties().get("test:item").maximum());
        assertEquals(ComponentItemStackingProperties.DEFAULT, registry.stackingProperties().get("test:late"));
        assertEquals(ComponentItemStackingProperties.DEFAULT, registry.stackingProperties().get("test:upper"));
        assertNull(registry.definition("TEST:UPPER"));
        assertNotNull(registry.lookup("TEST:UPPER", 0).definition());
    }

    @Test
    void legacyAndComponentReadersUseTheConstructedReceiversLayout() {
        final var legacy = new CompoundTag();
        legacy.putInt("minecraft:max_stack_size", 32);
        legacy.putByte("minecraft:stacked_by_data", (byte) 1);
        legacy.putInt("minecraft:max_damage", 20);
        final var properties = new CompoundTag();
        properties.putInt("max_stack_size", 16);
        final var component = new CompoundTag();
        component.put("item_properties", properties);
        component.put("minecraft:durability", new CompoundTag());
        final var registry = new ItemRegistry(new ItemEntry[]{
                component("test:legacy", 30011, ItemVersion.Legacy, legacy),
                component("test:legacy", 30012, ItemVersion.DataDriven, component),
                component("test:component", 30013, ItemVersion.DataDriven, component),
                component("test:component", -1, ItemVersion.None, legacy)});
        assertEquals(new LegacyItemStackingProperties(32, true, (short) 20), registry.stackingProperties().get("test:legacy"));
        assertEquals(new ComponentItemStackingProperties(16, null, false, true), registry.stackingProperties().get("test:component"));
    }

    @Test
    void lateBlockProducerPreservesExplicitDefinitionsAndRegistersItemPrefixedBlocks() {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("minecraft:birch_standing_sign", 30011, ItemVersion.DataDriven),
                entry("minecraft:polished_basalt", 30012, ItemVersion.Legacy),
                entry("minecraft:nether_gold_ore", 30013, ItemVersion.None)});
        assertTrue(registry.componentItems().contains("minecraft:birch_standing_sign"));
        assertNotNull(registry.definition("minecraft:item.birch_standing_sign"));
        assertNotNull(registry.definition("minecraft:item.polished_basalt"));
        assertFalse(registry.componentItems().contains("minecraft:nether_gold_ore"));
        assertEquals(LegacyItemStackingProperties.DEFAULT, registry.stackingProperties().get("minecraft:polished_basalt"));
    }

    @Test
    void bookCustomNamesFollowClassIdentityAndRemainAvailableAfterIdCollision() {
        final var data = new CompoundTag();
        data.putString("title", "Title");
        final String book = "minecraft:written_book";
        final var nativeBook = new ItemRegistry(new ItemEntry[]{
                entry(book, 30011, ItemVersion.Legacy), entry("test:replacement", 30011, ItemVersion.Legacy)});
        assertEquals("Title", nativeBook.customName(book, data));
        final var componentBook = new ItemRegistry(new ItemEntry[]{entry(book, 30011, ItemVersion.DataDriven)});
        assertNull(componentBook.customName(book, data));
        final var display = new CompoundTag();
        display.putInt("Name", 7);
        data.put("display", display);
        assertEquals("", componentBook.customName(book, data));
        display.putString("Name", "Named");
        assertEquals("Named", nativeBook.customName(book, data));
    }

    @Test
    void compiledCategoryUpdatesRetainOmittedFieldsAndUseTheNumericOwnersSharedState() {
        final var properties = new CompoundTag();
        properties.putInt("creative_category", 259);
        final var components = new CompoundTag();
        components.put("item_properties", properties);
        final var registry = new ItemRegistry(new ItemEntry[]{
                component("test:category", 30011, ItemVersion.DataDriven, components),
                component("test:category", -1, ItemVersion.None, new CompoundTag())});
        assertEquals(3, registry.creativeCategory(30011));
        assertTrue(registry.assignCreativeCategory(30011, 260));
        assertEquals(4, registry.creativeCategory(30011 + 65536));
        assertFalse(registry.assignCreativeCategory(0, 1));
        assertFalse(registry.assignCreativeCategory(-1, 1));
        assertFalse(new ItemRegistry(new ItemEntry[0]).ids().containsKey("test:category"));
    }

    @Test
    void rawPacketDataRetainsItsOwnImmutableSnapshotAndWireRepresentation() {
        final var components = new CompoundTag();
        components.putLong("opaque", Long.MIN_VALUE);
        final var data = new CompoundTag();
        data.put("components", components);
        final var declaration = new ItemEntry("test:item", 30011, true, ItemVersion.DataDriven, data);
        final ItemEntry[] input = {declaration};
        final var registry = new ItemRegistry(input);
        input[0] = entry("test:other", 30012, ItemVersion.Legacy);
        data.clear();
        registry.registrations().getFirst().componentData().clear();
        assertEquals(declaration, registry.registrations().getFirst());
        assertThrows(UnsupportedOperationException.class, () -> registry.registrations().clear());
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.ITEM_ENTRY.write(buffer, registry.registrations().getFirst());
            assertEquals(declaration, BedrockTypes.ITEM_ENTRY.read(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void storageComponentsUseTheCapturedTypedFieldsWithoutInventingMissingCapacity() {
        final var components = new CompoundTag();
        components.put("minecraft:storage_item", new CompoundTag());
        final var modifier = new CompoundTag();
        modifier.putInt("weight_in_storage_item", 4);
        components.put("minecraft:storage_weight_modifier", modifier);
        final var limit = new CompoundTag();
        limit.putInt("max_weight_limit", 64);
        components.put("minecraft:storage_weight_limit", limit);
        final var registry = new ItemRegistry(new ItemEntry[]{component("test:bundle", 30011, ItemVersion.DataDriven, components)});
        assertEquals(new ItemStorageProperties(true, 4, 64), registry.storageProperties(new BedrockItem(30011)));
        limit.putString("max_weight_limit", "64");
        final var unavailable = new ItemRegistry(new ItemEntry[]{component("test:bundle", 30011, ItemVersion.DataDriven, components)});
        assertTrue(unavailable.storageProperties(new BedrockItem(30011)).storage());
        assertFalse(unavailable.storageProperties(new BedrockItem(30011)).complete());
        assertFalse(registry.storageProperties(new BedrockItem(0)).storage());
    }

    private static ItemEntry component(final String name, final int id, final ItemVersion version, final CompoundTag components) {
        final var data = new CompoundTag();
        data.put("components", components);
        return new ItemEntry(name, id, true, version, data);
    }

    private static ItemEntry entry(final String name, final int id, final ItemVersion version) {
        return new ItemEntry(name, id, false, version, null);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_NAMED_MATCHING", matches = ".+")
    void concreteRecipeKeysAgreeWithNativeBlockComparison() throws Exception {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("test:block", 1, false, ItemVersion.Legacy),
                entry("test:other", 2, false, ItemVersion.Legacy),
                entry("test:ordinary", 321, false, ItemVersion.Legacy)});
        final Object defaultBlock = new Object();
        final Object variantBlock = new Object();
        final var reference = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_NAMED_MATCHING")))).getAsJsonObject();
        final var rows = reference.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final String identifier = registry.identifier(row.get("identifier").getAsInt());
            final var query = new NativeRecipeDescriptor.Ordinary(registry.definition(identifier),
                    (short) Math.max(0, (short) row.get("queryAux").getAsInt())).key();
            final var candidate = registry.recipeKey(new BedrockItem(row.get("candidateId").getAsInt(),
                    (short) row.get("candidateAux").getAsInt(), (byte) 1), null);
            assertEquals(row.get("matches").getAsBoolean(), query.matches(candidate,
                    metadata -> row.get("associated").getAsBoolean() ? metadata == 3 ? variantBlock : defaultBlock : null), row::toString);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_NETWORK_STACKS", matches = ".+")
    void primitiveNetworkConstructionMatchesTheDeclaredEmptyAliasContext() throws Exception {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("test:first", 1, false, ItemVersion.Legacy),
                entry("test:second", 2, false, ItemVersion.Legacy),
                entry("test:block", -303, false, ItemVersion.Legacy),
                entry("test:other", 100, false, ItemVersion.Legacy),
                entry("test:ordinary", 321, false, ItemVersion.Legacy)});
        final var runtimeBlocks = Map.of(
                1, new ItemStackHeader.Block(1, 1, (short) 0),
                2, new ItemStackHeader.Block(2, 1, (short) 7),
                3, new ItemStackHeader.Block(3, 2, (short) 4),
                4, new ItemStackHeader.Block(4, 65233, Short.MIN_VALUE));
        final var descriptors = Map.of(
                1, new BlockItemDescriptor(1, (short) 0),
                2, new BlockItemDescriptor(1, (short) 7),
                3, new BlockItemDescriptor(2, (short) 4),
                4, new BlockItemDescriptor(558, Short.MIN_VALUE));
        final var reference = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_NETWORK_STACKS")))).getAsJsonObject();
        final var rows = reference.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final int id = row.get("inputId").getAsInt();
            final int association = row.get("association").getAsInt();
            final int associatedId = association == 1 ? id : 2;
            final var associated = association == 0 ? null : new ItemStackHeader.Block(100, associatedId & 0xFFFF, (short) 11);
            final var associatedDescriptor = new BlockItemDescriptor(
                    associatedId >= 0 && associatedId <= 255 ? associatedId : (255 - associatedId) & 0xFFFF, (short) 11);
            final NetworkItemStackContext constructor = new NetworkItemStackContext() {
                @Override
                public BedrockItem createNetworkItem(final int identifier, final short metadata, final byte amount, final int runtime) {
                    // This original primitive control declares empty alias tables. Its supplied names retain their definitions.
                    // Complete builtin registry construction and rewriting have a separate coupled control.
                    final var header = ItemStackHeader.fromNetwork(identifier, metadata, amount, runtimeBlocks.get(runtime),
                            (definition, auxiliary) -> associated, registry::definition, (definition, auxiliary) -> definition);
                    if (header == null) {
                        return BedrockItem.empty();
                    }
                    final var item = header.definition() != null ? new BedrockItem(header.definition(), header.metadata(), header.amount())
                            : new BedrockItem(0, header.metadata(), header.amount());
                    if (header.block() != null) {
                        item.setBlockRuntimeId(header.block().runtimeId());
                    }
                    return item;
                }

                @Override
                public ItemRecipeKey recipeKey(final BedrockItem item) {
                    return registry.recipeKey(item, item.hasBlockState()
                            ? item.blockRuntimeId() == 100 ? associatedDescriptor : descriptors.get(item.blockRuntimeId()) : null);
                }
            };
            for (final var codec : List.of(new BedrockItemType(0, false, constructor),
                    new NetworkItemStackDescriptorType(0, true, constructor))) {
                final var item = NetworkItemStackFixtures.decode(codec, id, row.get("count").getAsInt(),
                        row.get("inputAux").getAsInt(), row.get("runtimeId").getAsInt());
                assertEquals(row.get("stackCount").getAsInt(), item.amount(), row::toString);
                assertEquals(row.get("stackAux").getAsInt(), item.data(), row::toString);
                assertEquals(!row.get("blockRuntimeId").isJsonNull(), item.hasBlockState(), row::toString);
                if (row.get("resolvedId").isJsonNull()) {
                    assertTrue(item.isEmpty(), row::toString);
                } else {
                    assertEquals(row.get("resolvedId").getAsInt(), item.identifier(), row::toString);
                }
                final var runtime = row.get("blockRuntimeId");
                final BlockItemDescriptor block;
                if (runtime.isJsonNull()) {
                    block = null;
                } else if (runtime.getAsString().equals("associated")) {
                    assertEquals(100, item.blockRuntimeId(), row::toString);
                    block = associatedDescriptor;
                } else {
                    assertEquals(runtime.getAsInt(), item.blockRuntimeId(), row::toString);
                    block = descriptors.get(runtime.getAsInt());
                }
                final var actual = registry.recipeKey(item, block);
                final var expected = row.get("recipeKey");
                if (expected.isJsonNull()) {
                    assertNull(actual, row::toString);
                } else {
                    final var key = expected.getAsJsonArray();
                    assertEquals(new ItemRecipeKey(key.get(0).getAsInt(), key.get(1).getAsShort()), actual, row::toString);
                }
                assertEquals(row.get("recipeHash").getAsInt(), actual != null ? actual.descriptorHash() : 0, row::toString);
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_NETWORK_PRODUCER", matches = ".+")
    void encodedHeadersMatchCompleteNativeDescriptorProduction() throws Exception {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("test:block", 1, false, ItemVersion.Legacy),
                entry("test:ordinary", 321, false, ItemVersion.Legacy)});
        final var rows = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_NETWORK_PRODUCER")))).getAsJsonObject().getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var source = new BedrockItem(row.get("item").getAsInt(), row.get("stackAux").getAsShort(), row.get("count").getAsByte());
            final var block = new BlockItemDescriptor(1, row.get("blockAux").getAsShort());
            if (row.get("hasBlock").getAsBoolean()) {
                source.setBlockRuntimeId(row.get("runtimeId").getAsInt());
            }
            final NetworkItemStackContext context = new NetworkItemStackContext() {
                @Override
                public BedrockItem createNetworkItem(final int identifier, final short metadata, final byte amount, final int runtime) {
                    throw new AssertionError("A descriptor producer does not construct an incoming stack");
                }

                @Override
                public ItemRecipeKey recipeKey(final BedrockItem item) {
                    return registry.recipeKey(item, item.hasBlockState() ? block : null);
                }
            };
            for (final var codec : List.of(new BedrockItemType(0, false, context),
                    new NetworkItemStackDescriptorType(0, false, context))) {
                final var buffer = Unpooled.buffer();
                try {
                    codec.write(buffer, source);
                    final int id = codec instanceof BedrockItemType ? BedrockTypes.VAR_INT.read(buffer) : buffer.readShortLE();
                    assertEquals(row.getAsJsonArray("descriptor").get(0).getAsInt(), id & 0xFFFF, row::toString);
                    assertEquals(row.get("outputCount").getAsInt(), buffer.readUnsignedShortLE(), row::toString);
                    assertEquals(row.getAsJsonArray("descriptor").get(1).getAsInt(), BedrockTypes.UNSIGNED_VAR_INT.read(buffer), row::toString);
                    assertFalse(buffer.readBoolean());
                    final int runtime = codec instanceof BedrockItemType
                            ? BedrockTypes.VAR_INT.read(buffer) : BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
                    assertEquals(row.get("outputRuntimeId").getAsInt(), runtime, row::toString);
                    buffer.skipBytes(BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
                    assertFalse(buffer.isReadable());
                } finally {
                    buffer.release();
                }
            }
        }
    }

    @Test
    void recipeDescriptorsUseRegisteredUnsignedOwnershipAndSeparateNetworkConstruction() {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("test:first", 1, false, ItemVersion.Legacy),
                entry("test:second", 2, false, ItemVersion.Legacy),
                entry("test:block", -303, false, ItemVersion.Legacy),
                entry("test:ordinary", 321, true, ItemVersion.DataDriven)});
        final var block = new ItemStackHeader.Block(43, 65233, (short) 0);
        final var constructed = registry.createNetworkItem(1, (short) 3, (byte) 1,
                new ItemStackHeader.Block(2, 2, (short) 0), (definition, auxiliary) -> block);
        assertEquals(-303, constructed.identifier());
        assertEquals(0, constructed.data());
        assertEquals(43, constructed.blockRuntimeId());
        final var runtime = registry.createNetworkItem(1, Short.MAX_VALUE, (byte) 1,
                new ItemStackHeader.Block(4, 1, (short) 0), (definition, auxiliary) -> block);
        assertEquals(0, runtime.data());
        assertEquals(4, runtime.blockRuntimeId());
        final var ordinary = registry.createNetworkItem(321, Short.MAX_VALUE, (byte) 1, null, (definition, auxiliary) -> block);
        assertEquals(321, ordinary.identifier());
        assertEquals(0, ordinary.data());
        assertTrue(ordinary.hasBlockState());
        assertEquals(new ItemRecipeKey(321, (short) 0), registry.recipeKey(ordinary, new BlockItemDescriptor(558, (short) 7)));
        final var wildcard = new BedrockItem(321, Short.MAX_VALUE, (byte) 1);
        assertEquals(new ItemRecipeKey(65233, Short.MAX_VALUE), registry.recipeKey(wildcard, new BlockItemDescriptor(558, (short) 7)));
    }

    @Test
    void legacyRegistrationRetainsTheBuiltinBlockAndComponentConstructionReplacesIt() {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("minecraft:stone", 20, false, ItemVersion.Legacy),
                entry("minecraft:stone", 21, true, ItemVersion.DataDriven),
                entry("minecraft:andesite", 22, false, ItemVersion.DataDriven),
                entry("minecraft:item.camera", 23, false, ItemVersion.Legacy)});
        final var cooking = registry.cookingProperties();
        assertEquals(new ItemCookingProperties(false, "minecraft:stone", false), cooking.get("minecraft:stone"));
        assertEquals(ItemCookingProperties.NONE, cooking.get("minecraft:andesite"));
        assertEquals(ItemCookingProperties.NONE, cooking.get("minecraft:item.camera"));
    }

    private static ItemEntry entry(final String name, final int id, final boolean componentBased, final ItemVersion version) {
        return new ItemEntry(name, id, componentBased, version, null);
    }

}
