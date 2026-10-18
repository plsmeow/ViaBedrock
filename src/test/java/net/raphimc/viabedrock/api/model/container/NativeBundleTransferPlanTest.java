/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeBundleTransferPlanTest {

    @Test
    void defaultExtractionTakesTheLastPhysicalEntryAndKeepsTakeWhenMerging() {
        final var bundle = item(1001, 1, 99);
        bundle.setTag(new CompoundTag());
        bundle.tag().putInt("bundle_id", 42);
        final var contents = new BedrockItem[]{item(31, 2, 100), BedrockItem.empty(), item(44, 5, 102), BedrockItem.empty()};
        for (final int held : new int[]{0, 62}) {
            final var result = NativeBundleTransferPlan.extractLast(bundle, contents, item(44, held, held == 0 ? 0 : 200), 5,
                    new FixtureSource(new JsonObject()));
            assertTrue(result.successful());
            assertEquals(1, result.transfers().size());
            final var transfer = result.transfers().getFirst();
            assertEquals(NativeBundleTransferPlan.Kind.TAKE, transfer.kind());
            assertEquals(new NativeBundleTransferPlan.Slot(true, 2), transfer.source());
            assertEquals(new NativeBundleTransferPlan.Slot(false, 5), transfer.destination());
            assertEquals(held == 0 ? 5 : 2, transfer.count());
            assertEquals(contents[0], result.contents().getFirst());
            assertTrue(result.contents().get(1).isEmpty());
            assertEquals(5, contents[2].amount());
        }
    }

    @Test
    void defaultExtractionReturnsFailureWhenTheDestinationCannotAcceptItsLastEntry() {
        final var bundle = item(1001, 1, 99);
        bundle.setTag(new CompoundTag());
        bundle.tag().putInt("bundle_id", 42);
        final var contents = new BedrockItem[]{item(31, 2, 100), item(44, 5, 101)};
        for (final var destination : List.of(item(44, 64, 200), item(55, 1, 201))) {
            final var result = NativeBundleTransferPlan.extractLast(bundle, contents, destination, 5, new FixtureSource(new JsonObject()));
            assertFalse(result.successful());
            assertTrue(result.transfers().isEmpty());
            assertEquals(List.of(contents), result.contents());
            assertEquals(destination, result.external());
        }
    }

    @Test
    void defaultExtractionDistinguishesZeroCountDefinitionsFromUserdataOnlyEmptySlots() {
        final var bundle = item(1001, 1, 99);
        bundle.setTag(new CompoundTag());
        bundle.tag().putInt("bundle_id", 42);
        final var zero = new BedrockItem(44, (short) 0, (byte) 0);
        final var contents = new BedrockItem[]{item(31, 2, 100), zero, BedrockItem.empty()};
        final var result = NativeBundleTransferPlan.extractLast(bundle, contents, BedrockItem.empty(), 5, new FixtureSource(new JsonObject()));
        assertFalse(result.successful());
        assertTrue(result.transfers().isEmpty());
        assertEquals(List.of(contents), result.contents());
        final var userdataOnly = BedrockItem.empty();
        userdataOnly.setTag(new CompoundTag());
        contents[1] = userdataOnly;
        final var withoutDefinition = NativeBundleTransferPlan.extractLast(bundle, contents, BedrockItem.empty(), 5, new FixtureSource(new JsonObject()));
        assertTrue(withoutDefinition.successful());
        assertEquals(new NativeBundleTransferPlan.Slot(true, 0), withoutDefinition.transfers().getFirst().source());
        assertEquals(2, withoutDefinition.external().amount());
    }

    @Test
    void emptyPhysicalContainersHaveNoDefaultTransfer() {
        final var bundle = item(1001, 1, 99);
        bundle.setTag(new CompoundTag());
        bundle.tag().putInt("bundle_id", 42);
        for (final var contents : List.of(new BedrockItem[0], new BedrockItem[]{BedrockItem.empty(), BedrockItem.empty()})) {
            final var result = NativeBundleTransferPlan.extractLast(bundle, contents, BedrockItem.empty(), 5, new FixtureSource(new JsonObject()));
            assertFalse(result.successful());
            assertTrue(result.transfers().isEmpty());
        }
    }

    @Test
    void presentNonIntegerBundleIdentityCanInsertIntoItsZeroContainer() {
        final var bundle = item(1001, 1, 99);
        bundle.setTag(new CompoundTag());
        bundle.tag().putString("bundle_id", "42");
        final var result = NativeBundleTransferPlan.insert(bundle, new BedrockItem[]{BedrockItem.empty()},
                item(31, 5, 7), 3, null, new FixtureSource(new JsonObject()));
        assertTrue(result.successful());
        assertEquals(5, result.contents().getFirst().amount());
        assertTrue(result.external().isEmpty());
        assertEquals(3, result.transfers().getFirst().source().index());
    }

    @Test
    void retainsOwnedRawIdentitiesBeforeTheRequestExecutorAssignsPredictedIds() {
        final var bundle = item(1001, 1, 99);
        bundle.setTag(new CompoundTag());
        bundle.tag().putInt("bundle_id", 42);
        final var held = item(31, 5, 7);
        final var contents = new BedrockItem[]{held};
        final var result = NativeBundleTransferPlan.extract(bundle, contents, BedrockItem.empty(), 0, 0,
                new FixtureSource(new JsonObject()));
        assertTrue(result.successful());
        final var transfer = result.transfers().getFirst();
        assertTrue(transfer.sourceAfter().isEmpty());
        assertEquals(7, transfer.sourceAfter().netId());
        assertEquals(7, transfer.destinationAfter().netId());
        held.setAmount(2);
        held.setNetId(15);
        assertEquals(5, transfer.sourceBefore().amount());
        assertEquals(7, transfer.sourceBefore().netId());
        assertEquals(5, result.external().amount());
    }

    @Test
    void physicalTransferOrderAndPredictionsMatchOriginalNativeHandlers() throws Exception {
        try (var stream = getClass().getResourceAsStream("/inventory/native-bundle-transfers.json")) {
            assertNotNull(stream);
            final var fixture = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (final var element : fixture.getAsJsonArray("rows")) {
                final var row = element.getAsJsonObject();
                final var input = row.getAsJsonObject("input");
                final var expected = row.getAsJsonObject("expected");
                final String name = input.get("name").getAsString();
                final var source = new FixtureSource(input);
                final var amounts = input.getAsJsonArray("amounts");
                final BedrockItem[] contents = new BedrockItem[amounts.size()];
                for (int index = 0; index < contents.length; index++) {
                    final int type = input.has("types") ? input.getAsJsonArray("types").get(index).getAsInt() : 31;
                    contents[index] = item(type, amounts.get(index).getAsInt(), 100 + index);
                }
                final var bundle = item(1001, 1, 999);
                bundle.setTag(new CompoundTag());
                if (!input.has("identity") || input.get("identity").getAsBoolean()) {
                    bundle.tag().putInt("bundle_id", 42);
                }
                if (input.has("bundleWeight")) {
                    bundle.tag().putInt("bundle_weight", input.get("bundleWeight").getAsInt());
                }
                final boolean insertion = row.get("operation").getAsString().equals("insert");
                final int type = integer(input, "destinationType", 31);
                final int count = integer(input, "destinationCount", 0);
                final var external = item(type, count, count == 0 ? 0 : 200);
                if (input.has("sourceTag")) {
                    external.setTag(new CompoundTag());
                    input.getAsJsonObject("sourceTag").entrySet().forEach(entry -> external.tag().putInt(entry.getKey(), entry.getValue().getAsInt()));
                }
                final var original = Arrays.stream(contents).map(BedrockItem::copy).toArray(BedrockItem[]::new);
                final var originalExternal = external.copy();
                final Integer quantity = input.has("quantity") && (input.get("quantity").getAsInt() & 256) != 0
                        ? input.get("quantity").getAsInt() & 255 : null;
                final var result = insertion ? NativeBundleTransferPlan.insert(bundle, contents, external, 5, quantity, source)
                        : NativeBundleTransferPlan.extract(bundle, contents, external, 5, 1, source);
                assertEquals(expected.get("successful").getAsBoolean(), result.successful(), name);
                assertEquals(expected.getAsJsonArray("counts").asList().stream().map(value -> value.getAsInt()).toList(),
                        result.contents().stream().map(BedrockItem::amount).toList(), name);
                assertEquals(expected.get("externalCount").getAsInt(), result.external().amount(), name);
                assertEquals(expected.getAsJsonArray("requests").size(), result.transfers().size(), name);
                for (int index = 0; index < result.transfers().size(); index++) {
                    final var transfer = result.transfers().get(index);
                    final var request = expected.getAsJsonArray("requests").get(index).getAsJsonObject();
                    assertEquals(request.get("kind").getAsInt(), transfer.kind().ordinal(), name);
                    assertEquals(request.get("amount").getAsInt(), transfer.count(), name);
                    assertEquals(request.get("sourceSlot").getAsInt(), transfer.source().index(), name);
                    assertEquals(request.get("destinationSlot").getAsInt(), transfer.destination().index(), name);
                    assertEquals(request.get("sourceContainer").getAsInt() == 63, transfer.source().bundle(), name);
                    assertEquals(request.get("destinationContainer").getAsInt() == 63, transfer.destination().bundle(), name);
                }
                assertArrayEquals(original, contents, name);
                assertEquals(originalExternal, external, name);
                final var before = new ArrayList<>(List.of(original));
                before.add(originalExternal);
                final var after = new ArrayList<>(result.contents());
                after.add(result.external());
                assertEquals(totals(before), totals(after), name);
            }
        }
    }

    private static List<Integer> totals(final List<BedrockItem> items) {
        return items.stream().filter(item -> !item.isEmpty()).map(BedrockItem::identifier).distinct().sorted()
                .flatMap(id -> List.of(id, items.stream().filter(item -> item.identifier() == id).mapToInt(BedrockItem::amount).sum()).stream()).toList();
    }

    private static int integer(final JsonObject input, final String key, final int fallback) {
        return input.has(key) ? input.get(key).getAsInt() : fallback;
    }

    private static BedrockItem item(final int type, final int amount, final int id) {
        final var item = amount == 0 ? BedrockItem.empty() : new BedrockItem(type, (short) 0, (byte) amount);
        item.setNetId(id);
        return item;
    }

    private record FixtureSource(JsonObject input) implements NativeBundleTransferPlan.Source {
        @Override
        public ItemStorageProperties properties(final BedrockItem item) {
            return item.identifier() == 1001 || item.identifier() == 1002
                    ? new ItemStorageProperties(true, 4, 64) : ItemStorageProperties.NONE;
        }

        @Override
        public BedrockItem[] contents(final int identity) {
            return null;
        }

        @Override
        public int maximum(final BedrockItem item) {
            if (item.identifier() == 1001 || item.identifier() == 1002) {
                return 1;
            }
            return item.identifier() == integer(this.input, "destinationType", 31) ? integer(this.input, "destinationMax", 64) : 64;
        }

        @Override
        public boolean canMerge(final BedrockItem first, final BedrockItem second) {
            return !first.isEmpty() && !second.isEmpty() && first.identifier() == second.identifier() && this.maximum(second) > 1;
        }

        @Override
        public boolean canTake(final NativeBundleTransferPlan.Slot slot, final BedrockItem item, final int amount) {
            return (!this.input.has("canRemove") || this.input.get("canRemove").getAsBoolean())
                    && (slot.bundle() || !this.input.has("rejectIncoming") || !this.input.get("rejectIncoming").getAsBoolean())
                    && (!slot.bundle() || slot.index() != integer(this.input, "rejectSource", -1));
        }

        @Override
        public boolean canPlace(final NativeBundleTransferPlan.Slot slot, final BedrockItem item, final int amount) {
            return integer(this.input, "canPlace", 0) != 3;
        }

        @Override
        public boolean accepts(final BedrockItem bundle, final BedrockItem incoming) {
            return (!this.input.has("allowed") || this.input.getAsJsonArray("allowed").asList().stream().anyMatch(value -> value.getAsInt() == incoming.identifier()))
                    && (!this.input.has("banned") || this.input.getAsJsonArray("banned").asList().stream().noneMatch(value -> value.getAsInt() == incoming.identifier()));
        }

        @Override
        public boolean allowNested(final BedrockItem bundle) {
            return !this.input.has("allowNested") || this.input.get("allowNested").getAsBoolean();
        }
    }

}
