/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.util.GsonUtil;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBufUtil;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenRequest;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryAction;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryMessage;
import net.raphimc.viabedrock.api.model.NativeBundleAction;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.protocol.model.InventoryOptions;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.storage.InventoryOptionsStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.NativePlayerRecipeState;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.api.resourcepack.ui.PlayerInventoryUi;
import net.raphimc.viabedrock.protocol.storage.PlayerInventoryScreenTracker;
import net.raphimc.viabedrock.api.resourcepack.ui.RecipeCollection;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.CreativeInventoryModel;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeModel;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeContext;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerRecipeModelTest {

    private static final int IDENTIFIER = 30001;

    @Test
    @SuppressWarnings("unchecked")
    void dynamicBundleContentsRefreshTheInputRevisionWhenRecipePresentationIsUnchanged() throws Exception {
        final var f = installed(false, false);
        final var user = f.context.items.user();
        final var inventory = f.context.inventory.inventory();
        final var registry = spy(f.context.items.getItemRegistry());
        doReturn(new ItemStorageProperties(true, 4, 64, 12)).when(registry)
                .storageProperties(argThat((BedrockItem item) -> item.identifier() == 30010));
        doReturn(registry).when(f.context.items).getItemRegistry();
        final var preview = javaItem();
        doAnswer(call -> preview.copy()).when(f.context.items).javaItem(any(BedrockItem.class));
        final var session = mock(GameSessionStorage.class);
        when(session.isInventoryServerAuthoritative()).thenReturn(true);
        when(session.getLevelGameType()).thenReturn(GameType.Survival);
        when(user.get(GameSessionStorage.class)).thenReturn(session);
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(resources.getTexts().translate(anyString())).thenAnswer(call -> call.getArgument(0));
        when(resources.getJsonUiProgram()).thenReturn(new ResourcePackStorage(List.of()).getJsonUiProgram());
        when(resources.getUiContextGeneration()).thenReturn(1);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        final var root = new BedrockItem(30010, (short) 0, (byte) 1);
        root.setNetId(55);
        root.setTag(new CompoundTag());
        root.tag().putInt("bundle_id", 42);
        inventory.getInventoryContainer().setItem(10, root);
        final var name = new FullContainerName(ContainerEnumName.DynamicContainer, 42);
        final var bundle = new BundleContainer(user, name);
        final var dynamic = InventoryTracker.class.getDeclaredField("dynamicContainerRegistry");
        dynamic.setAccessible(true);
        ((Map<FullContainerName, BundleContainer>) dynamic.get(inventory)).put(name, bundle);
        final var state = spy(f.state);
        doReturn(true).when(state).actionsEnabled();
        when(user.get(NativePlayerRecipeState.class)).thenReturn(state);
        final var advertised = NativePlayerRecipeState.class.getDeclaredField("actionsAdvertised");
        advertised.setAccessible(true);
        advertised.setBoolean(state, true);
        final List<NativePlayerInventoryMessage> sent = new ArrayList<>();
        try (var packets = mockStatic(PacketWrapper.class);
             var output = mockStatic(PacketFactory.class)) {
            final var packet = mock(PacketWrapper.class);
            packets.when(() -> PacketWrapper.create(any(PacketType.class), eq(user))).thenReturn(packet);
            doAnswer(call -> {
                sent.add(call.getArgument(1));
                return null;
            }).when(packet).write(eq(NativePlayerInventoryMessage.TYPE), any());
            f.screens.request(new PlayerInventoryScreenRequest(1, true));
            f.acknowledge();
            for (int tick = 0; tick < 20; tick++) {
                state.tick();
            }
            final var before = state.publication();
            assertNotNull(before);
            state.tick();
            assertSame(before, state.publication());
            bundle.setItem(3, new BedrockItem(IDENTIFIER, (short) 0, (byte) 2));
            state.tick();
            final var after = state.publication();
            assertTrue(after.revision() > before.revision());
            assertEquals(before.snapshot(), after.snapshot());
            assertEquals(before.items().keySet(), after.items().keySet());
            for (final int index : before.items().keySet()) {
                assertArrayEquals(previewBytes(before.items().get(index)), previewBytes(after.items().get(index)));
            }
            assertSame(after, sent.getLast());
            assertNull(state.handleBundleAction(new NativeBundleAction(before.menuId(), before.opening(), before.generation(), before.revision(),
                    1, "inventory_items", 1, NativeBundleAction.Kind.SECONDARY, 2)));
            Mockito.verify(user.get(InventoryRequestTracker.class), never()).nextRequestId();
        }
    }

    @Test
    void lockedUnavailableSelectionPublishesOnlyGhostsAndKeepsThemThroughSearchUntilReopening() throws Exception {
        final var f = installed(false, false);
        final var user = f.context.items.user();
        final var session = mock(GameSessionStorage.class);
        when(user.get(GameSessionStorage.class)).thenReturn(session);
        when(session.getLevelGameType()).thenReturn(GameType.Survival);
        when(user.get(EntityTracker.class).getClientPlayer().gameType()).thenReturn(GameType.Survival);
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        when(resources.getTexts().translate(anyString())).thenAnswer(call -> call.getArgument(0));
        doAnswer(call -> {
            final var result = javaItem();
            result.setAmount(((BedrockItem) call.getArgument(0)).amount());
            return result;
        }).when(f.context.items).javaItem(any(BedrockItem.class));
        doAnswer(call -> new BedrockItem(IDENTIFIER + 1, (short) 0, (byte) (int) call.getArgument(1)))
                .when(f.context.items).createRecipePreview(any(), anyInt());
        user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(new CraftingDataStorage(RecipeType.SHAPED, 1,
                new ShapedRecipe("a", new UUID(0, 1), "crafting_table", 0, 1, 1,
                        List.of(new ItemDescriptor.ItemNameDescriptor("test:ordinary_1", 0, 1)),
                        List.of(new BedrockItem(IDENTIFIER, (short) 0, (byte) 4)), false), false)), true);
        f.context.inventory.inventory().getInventoryContainer().setItem(9, BedrockItem.empty());
        user.get(CraftingDataTracker.class).updateUnlockedRecipes(4, List.of());
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        f.acknowledge();
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        f.state.model().updateQuery("stone");
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        final var state = spy(f.state);
        when(user.get(NativePlayerRecipeState.class)).thenReturn(state);
        doNothing().when(state).tick();
        doReturn(true).when(state).actionsEnabled();
        final var requests = mock(InventoryRequestTracker.class);
        when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        when(requests.canStartRecipePlacement()).thenReturn(true);
        final var source = new PlayerInventoryUi.State(false, false, 2, 2, 5, 2, false, "stone", "Recipes", "Crafting",
                List.of(0, 0, 0, 0), List.of(new PlayerInventoryUi.Cell(0, 1, -1, 0, 2, 0, true, false, "", Map.of())), "", -1);
        final long generation = f.context.inventory.inventory().currentContainerGeneration();
        final var message = new NativePlayerInventoryMessage(1, 0, 1, generation, 1,
                GsonUtil.getGson().toJson(source), Map.of(0, javaItem()));
        doReturn(message).when(state).publication();
        final var before = f.context.inventory.inventory().playerCraftingSources(true);
        final var select = new NativePlayerInventoryAction(0, 1, generation, 1, 1,
                NativePlayerInventoryAction.Kind.PRIMARY, 0, "", null);
        assertTrue(state.handleAction(select));
        assertEquals(Set.of(0, 1), craftingPreview(state, generation).keySet());
        assertTrue(craftingPreview(state, 0).isEmpty());
        assertEquals(4, craftingPreview(state, generation).get(0).amount());
        assertEquals(before, f.context.inventory.inventory().playerCraftingSources(true));
        Mockito.verify(requests, never()).addRequest(any());
        Mockito.verify(requests, never()).nextRequestId();
        assertFalse(state.handleAction(select));
        assertTrue(state.handleAction(new NativePlayerInventoryAction(0, 1, generation, 1, 2,
                NativePlayerInventoryAction.Kind.SEARCH, -1, "no results", null)));
        assertEquals(Set.of(0, 1), craftingPreview(state, generation).keySet());
        doReturn(StructuredItem.empty()).when(f.context.items).javaItem(argThat((BedrockItem item) -> item.identifier() == IDENTIFIER + 1));
        assertEquals(Set.of(0), craftingPreview(state, generation).keySet());
        doReturn(StructuredItem.empty()).when(f.context.items).javaItem(argThat((BedrockItem item) -> item.identifier() == IDENTIFIER && item.amount() == 4));
        assertTrue(craftingPreview(state, generation).isEmpty());
        f.screens.request(new PlayerInventoryScreenRequest(1, false));
        f.screens.request(new PlayerInventoryScreenRequest(2, true));
        doCallRealMethod().when(state).tick();
        doReturn(false).when(state).actionsEnabled();
        for (int tick = 0; tick < 20; tick++) {
            state.tick();
        }
        assertTrue(craftingPreview(state, generation).isEmpty());
        assertArrayEquals(NbtUtf8.encode("no results"), state.model().query());
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Item> craftingPreview(final NativePlayerRecipeState state, final long generation) throws Exception {
        final var snapshot = NativePlayerRecipeState.class.getDeclaredMethod("snapshot", long.class);
        snapshot.setAccessible(true);
        final var value = snapshot.invoke(state, generation);
        final var previews = value.getClass().getDeclaredMethod("craftingPreview");
        previews.setAccessible(true);
        return (Map<Integer, Item>) previews.invoke(value);
    }

    @Test
    void outputCountReadsCurrentSourcesAndGameModeIndependentlyOfInstabuild() throws Exception {
        final var context = context(false, false);
        final var user = context.items.user();
        final var player = user.get(EntityTracker.class).getClientPlayer();
        final var session = mock(GameSessionStorage.class);
        when(user.get(GameSessionStorage.class)).thenReturn(session);
        when(session.getLevelGameType()).thenReturn(GameType.Survival);
        when(player.gameType()).thenReturn(GameType.Survival);
        final var output = new BedrockItem(IDENTIFIER);
        assertEquals(3, context.model.outputCount(output));
        context.inventory.inventory().getInventoryContainer().setItem(9, new BedrockItem(IDENTIFIER, (short) 0, (byte) 8));
        assertEquals(8, context.model.outputCount(output));
        when(player.gameType()).thenReturn(GameType.Creative);
        assertEquals(1, context.model.outputCount(output));
        when(player.gameType()).thenReturn(GameType.Default);
        when(session.getLevelGameType()).thenReturn(GameType.Creative);
        assertEquals(1, context.model.outputCount(output));
        when(player.gameType()).thenReturn(GameType.Undefined);
        assertEquals(8, context.model.outputCount(output));
        context.inventory.inventory().setCurrentContainerClosed(false);
        context.inventory.inventory().setCurrentContainer(context.inventory.owner());
        assertThrows(IllegalStateException.class, () -> context.model.outputCount(output));
    }

    @Test
    void creativeCatalogCellsRemainActiveWithoutCraftingIngredients() throws Exception {
        final var f = installed(true, false);
        final var user = f.context.items.user();
        final var player = user.get(EntityTracker.class).getClientPlayer();
        final var session = mock(GameSessionStorage.class);
        when(user.get(GameSessionStorage.class)).thenReturn(session);
        when(session.getLevelGameType()).thenReturn(GameType.Survival);
        when(player.gameType()).thenReturn(GameType.Creative);
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        when(resources.getTexts().translate(anyString())).thenAnswer(call -> call.getArgument(0));
        doReturn(javaItem()).when(f.context.items).javaItem(any(BedrockItem.class));
        user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(), true);
        f.context.inventory.inventory().getInventoryContainer().setItem(9, BedrockItem.empty());
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        final var snapshot = NativePlayerRecipeState.class.getDeclaredMethod("snapshot", long.class);
        snapshot.setAccessible(true);
        final var presentation = snapshot.invoke(f.state, 0L);
        final var state = presentation.getClass().getDeclaredMethod("state");
        state.setAccessible(true);
        final var creative = (PlayerInventoryUi.State) state.invoke(presentation);
        assertFalse(creative.cells().isEmpty());
        assertTrue(creative.cells().stream().allMatch(cell -> !cell.disabled()));
        assertEquals("textures/ui/recipe_book_item_bg", creative.cells().getFirst().presentation()
                .get("#container_item_background_texture").getAsString());
        when(player.gameType()).thenReturn(GameType.Survival);
        f.state.tick();
        final var survival = (PlayerInventoryUi.State) state.invoke(snapshot.invoke(f.state, 0L));
        assertTrue(survival.cells().stream().allMatch(PlayerInventoryUi.Cell::disabled));
        assertEquals(creative.cells().getFirst().availability(), survival.cells().getFirst().availability());
    }

    @Test
    void allRecipesTabsRetainUnlockedTableOutputsWithoutAdmittingTwoByTwoCrafts() throws Exception {
        final var f = installed(false, false);
        final var items = f.context.items;
        final var user = items.user();
        final var recipes = user.get(CraftingDataTracker.class);
        final var session = mock(GameSessionStorage.class);
        when(user.get(GameSessionStorage.class)).thenReturn(session);
        when(session.getLevelGameType()).thenReturn(GameType.Survival);
        when(user.get(EntityTracker.class).getClientPlayer().gameType()).thenReturn(GameType.Survival);
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        when(resources.getTexts().translate(anyString())).thenAnswer(call -> call.getArgument(0));
        doAnswer(call -> javaItem()).when(items).javaItem(any(BedrockItem.class));
        final var ids = List.of("large_construction", "large_equipment", "small_item", "locked_nature");
        final var categories = List.of(1, 3, 4, 2);
        final var data = new ArrayList<CraftingDataStorage>();
        final var groups = new ArrayList<CreativeCatalog.Group>();
        final var entries = new ArrayList<CreativeCatalog.Entry>();
        for (int index = 0; index < ids.size(); index++) {
            final int output = IDENTIFIER + index;
            final int size = index < 2 ? 3 : 1;
            final var ingredients = new ArrayList<ItemDescriptor>();
            for (int slot = 0; slot < size * size; slot++) {
                ingredients.add(new ItemDescriptor.ItemNameDescriptor("test:ordinary_1", 0, 1));
            }
            data.add(new CraftingDataStorage(RecipeType.SHAPED, index + 1,
                    new ShapedRecipe(ids.get(index), new UUID(0, index + 1), "crafting_table", 0, size, size,
                            ingredients, List.of(new BedrockItem(output)), false), false));
            groups.add(new CreativeCatalog.Group(categories.get(index), ids.get(index), new BedrockItem(output), javaItem()));
            for (int metadata = 0; metadata < 4; metadata++) {
                entries.add(new CreativeCatalog.Entry(entries.size() + 1, index,
                        new BedrockItem(output, (short) metadata, (byte) 1), javaItem(), false, false));
            }
        }
        recipes.updateCraftingDataList(data, true);
        recipes.updateUnlockedRecipes(1, ids.subList(0, 3));
        items.setCreativeCatalog(groups, entries);
        f.context.inventory.inventory().getInventoryContainer().setItem(9, new BedrockItem(IDENTIFIER, (short) 0, (byte) 64));
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        for (int tick = 0; tick < 25; tick++) {
            f.state.tick();
        }
        final var snapshot = NativePlayerRecipeState.class.getDeclaredMethod("snapshot", long.class);
        snapshot.setAccessible(true);
        final var first = snapshot.invoke(f.state, 0L);
        final var state = first.getClass().getDeclaredMethod("state");
        state.setAccessible(true);
        assertEquals(List.of(1, 1, 1, 0), ((PlayerInventoryUi.State) state.invoke(first)).categoryCounts());
        for (final var view : List.of(CreativeInventoryModel.View.CONSTRUCTION, CreativeInventoryModel.View.EQUIPMENT)) {
            assertTrue(f.state.model().collections().collection(view).snapshot().rows().isEmpty());
        }
        final var ownerField = PlayerRecipeModel.class.getDeclaredField("owner");
        ownerField.setAccessible(true);
        final var owner = (PlayerRecipeContext) ownerField.get(f.state.model());
        assertEquals(3, f.state.model().availability(CreativeInventoryModel.View.CONSTRUCTION, new BedrockItem(IDENTIFIER)));
        assertEquals(3, f.state.model().availability(CreativeInventoryModel.View.EQUIPMENT, new BedrockItem(IDENTIFIER + 1)));
        assertNull(recipes.playerRecipePreview(new BedrockItem(IDENTIFIER), owner));
        assertNull(recipes.playerRecipePreview(new BedrockItem(IDENTIFIER + 1), owner));
        assertNotNull(recipes.playerRecipePreview(new BedrockItem(IDENTIFIER + 2), owner));

        // Native tab visibility ignores the craftable-only filter.
        user.get(InventoryOptionsStorage.class).applyInventory(new InventoryOptions(5, 0, true, 2, 2), false);
        f.state.tick();
        assertEquals(List.of(1, 1, 1, 0), ((PlayerInventoryUi.State) state.invoke(snapshot.invoke(f.state, 0L))).categoryCounts());
        // Without recipesUnlock native shows every category tab, including ones without an unlocked recipe.
        when(user.get(GameRulesStorage.class).getGameRule("recipesUnlock")).thenReturn(false);
        f.state.tick();
        assertTrue(((PlayerInventoryUi.State) state.invoke(snapshot.invoke(f.state, 0L))).categoryCounts().stream().allMatch(count -> count > 0));
        when(user.get(GameRulesStorage.class).getGameRule("recipesUnlock")).thenReturn(true);
        user.get(InventoryOptionsStorage.class).applyInventory(new InventoryOptions(5, 0, false, 2, 2), false);
        f.context.abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, true);
        f.state.tick();
        assertTrue(((PlayerInventoryUi.State) state.invoke(snapshot.invoke(f.state, 0L))).categoryCounts().stream().allMatch(count -> count > 0));
    }

    @Test
    void rawChangesClearOwnedSelectionAndImmediatelyRefreshOnlySearch() throws Exception {
        final var context = context(false, false);
        final var model = context.model;
        populate(model);
        final var category = model.collections().collection(CreativeInventoryModel.View.CONSTRUCTION).snapshot();
        final var selected = new BedrockItem(IDENTIFIER);
        model.selectOutput(selected);
        selected.setAmount(9);
        assertEquals(1, model.selectedOutput().amount());
        final var copy = model.selectedOutput();
        copy.setAmount(12);
        assertEquals(1, model.selectedOutput().amount());
        assertFalse(model.updateQuery(new byte[0]));
        assertFalse(model.selectedOutput().isEmpty());
        assertEquals(0, context.primary.get());
        assertTrue(model.updateQuery("sto"));
        assertTrue(model.selectedOutput().isEmpty());
        assertEquals(4, context.primary.get());
        assertSame(category, model.collections().collection(CreativeInventoryModel.View.CONSTRUCTION).snapshot());
        model.selectOutput(new BedrockItem(IDENTIFIER));
        assertTrue(model.updateQuery("STO"));
        assertTrue(model.selectedOutput().isEmpty());
        assertEquals(8, context.primary.get());
        model.selectOutput(new BedrockItem(IDENTIFIER));
        final byte[] query = NbtUtf8.encode("STO\0suffix");
        assertTrue(model.updateQuery(query));
        query[0] = 'x';
        model.query()[0] = 'y';
        assertEquals('S', model.query()[0]);
        assertTrue(model.selectedOutput().isEmpty());
        assertEquals(12, context.primary.get());
        assertEquals(1, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        assertTrue(model.tick(5));
        assertFalse(model.tick(5));
    }

    @Test
    void constructionCapturesCategoryGroupingWhileQueryEditsKeepInstalledSearchPolicy() throws Exception {
        final var context = context(true, false);
        final var model = context.model;
        populate(model);
        context.abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, false);
        model.refresh(CreativeInventoryModel.View.CONSTRUCTION, false);
        final var collection = model.collections().collection(CreativeInventoryModel.View.CONSTRUCTION);
        assertInstanceOf(RecipeCollection.Header.class, collection.snapshot().rows().getFirst());
        collection.toggleHeader(context.items.creativeCatalog().groups().getFirst());
        assertEquals(5, collection.snapshot().rows().size());
        model.updateQuery("on");
        assertEquals(4, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        assertTrue(model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().rows().stream().allMatch(RecipeCollection.Item.class::isInstance));
        model.reinstallPolicies(false);
        model.refresh(CreativeInventoryModel.View.SEARCH, false);
        assertEquals(0, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        model.refresh(CreativeInventoryModel.View.CONSTRUCTION, false);
        assertEquals(5, collection.snapshot().rows().size());
        context.inventory.inventory().setCurrentContainerClosed(false);
        context.inventory.inventory().setCurrentContainer(context.inventory.owner());
        assertThrows(IllegalStateException.class, () -> model.updateQuery("stone"));
        assertThrows(IllegalStateException.class, () -> model.tick(5));
        assertThrows(IllegalStateException.class, () -> model.reinstallPolicies(false));
        assertNotNull(context.items.playerRecipeModel(context.inventory.owner(), false, true, new byte[0]));
    }

    @Test
    void categoryEvaluationReadsCurrentAbilitiesWithoutRecapturingGrouping() throws Exception {
        final var context = context(false, false);
        populate(context.model);
        context.model.refresh(CreativeInventoryModel.View.CONSTRUCTION, false);
        final var category = context.model.collections().collection(CreativeInventoryModel.View.CONSTRUCTION);
        assertEquals(1, category.snapshot().eligibleCount());
        context.abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, true);
        context.model.refresh(CreativeInventoryModel.View.CONSTRUCTION, false);
        assertEquals(4, category.snapshot().eligibleCount());
        assertTrue(category.snapshot().rows().stream().allMatch(RecipeCollection.Item.class::isInstance));
        assertEquals(0, context.primary.get());
        assertEquals(0, context.secondary.get());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_QUERY_COLLECTIONS", matches = ".+")
    void matchesOriginalQuerySetterThroughRealCollectionRefresh() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_QUERY_COLLECTIONS")))), StandardCharsets.UTF_8)) {
            verify(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verify(final JsonObject fixture) throws Exception {
        int count = 0;
        for (final var value : fixture.getAsJsonArray("cases")) {
            final var test = value.getAsJsonObject();
            final var context = context(test.get("installed").getAsBoolean(), test.get("filtering").getAsBoolean());
            final var model = context.model;
            populate(model);
            model.refresh(CreativeInventoryModel.View.SEARCH, false);
            context.abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base)
                    .setAbility(AbilitiesIndex.Instabuild, test.get("current").getAsBoolean());
            for (final var step : test.getAsJsonArray("rows")) {
                final var row = step.getAsJsonObject();
                if (row.get("reinstall").getAsBoolean()) {
                    model.reinstallPolicies(test.get("filtering").getAsBoolean());
                }
                model.selectOutput(new BedrockItem(IDENTIFIER));
                context.primary.set(0);
                context.secondary.set(0);
                final byte[] query = HexFormat.of().parseHex(row.get("query").getAsString());
                final boolean changed = (count & 1) == 0 ? model.updateQuery(query) : model.updateQuery(NbtUtf8.decode(query));
                final String description = test.get("installed") + "/" + test.get("current") + "/" + test.get("filtering") + "/" + row;
                assertEquals(!row.getAsJsonArray("refreshes").isEmpty(), changed, description);
                assertArrayEquals(HexFormat.of().parseHex(row.get("raw").getAsString()), model.query(), description);
                assertEquals(row.get("selectionRetained").getAsBoolean(), !model.selectedOutput().isEmpty(), description);
                final var snapshot = model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot();
                assertEquals(row.get("count").getAsInt(), snapshot.eligibleCount(), description);
                final var order = new ArrayList<Integer>();
                for (final var metadata : row.getAsJsonArray("ordered")) {
                    order.add(metadata.getAsInt());
                }
                assertEquals(order, snapshot.ordered().stream().map(entry -> (int) entry.item().data()).toList(), description);
                assertEquals(row.get("primaryCalls").getAsInt(), context.primary.get(), description);
                assertEquals(row.get("secondaryCalls").getAsInt(), context.secondary.get(), description);
                count++;
            }
        }
        assertTrue(count > 0);
        return count;
    }

    @Test
    void installedPendingScreenCountsRealPlayerSourcesWithoutGrantingItemAuthority() throws Exception {
        final var f = installed(false, true);
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        final var model = f.state.model();
        assertNotNull(model);
        assertNull(f.context.inventory.inventory().getCurrentContainer());
        assertNull(f.screens.acknowledgedContainer(1));
        assertThrows(IllegalStateException.class, () -> f.context.inventory.inventory().craftingSources(f.context.inventory.owner(), true));
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        assertTrue(model.collections().ready());
        final var collection = model.collections().collection(CreativeInventoryModel.View.SEARCH);
        assertEquals(1, collection.snapshot().eligibleCount());
        f.context.inventory.inventory().getInventoryContainer().setItem(9, BedrockItem.empty());
        f.state.tick();
        assertEquals(0, collection.snapshot().eligibleCount());
        f.context.inventory.inventory().getHudContainer().setItem(0, new BedrockItem(IDENTIFIER));
        f.state.tick();
        assertEquals(1, collection.snapshot().eligibleCount());
        assertNull(f.screens.acknowledgedContainer(1));
    }

    @Test
    void acknowledgmentKeepsTheInstalledModelsCapturedSearchPolicyAndSelection() throws Exception {
        final var f = installed(true, false);
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        final var model = f.state.model();
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        f.context.abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, false);
        model.selectOutput(new BedrockItem(IDENTIFIER));
        f.acknowledge();
        assertSame(model, f.state.model());
        assertFalse(model.selectedOutput().isEmpty());
        assertNotNull(f.screens.acknowledgedContainer(1));
        assertTrue(model.updateQuery("on"));
        final var collection = model.collections().collection(CreativeInventoryModel.View.SEARCH);
        assertEquals(4, collection.snapshot().eligibleCount());
        model.reinstallPolicies(false);
        model.refresh(CreativeInventoryModel.View.SEARCH, false);
        assertEquals(0, collection.snapshot().eligibleCount());
    }

    @Test
    void firstAnswerAfterAnEarlyCloseOpensTheReplacementPresentation() throws Exception {
        // A newer opening sends its own open while the earlier one is unanswered.
        try (var packets = mockStatic(PacketWrapper.class, RETURNS_MOCKS)) {
            final var f = installed(false, false);
            f.screens.request(new PlayerInventoryScreenRequest(1, true));
            final var retired = f.state.model();
            f.screens.request(new PlayerInventoryScreenRequest(1, false));
            f.screens.request(new PlayerInventoryScreenRequest(2, true));
            final var replacement = f.state.model();
            assertNotSame(retired, replacement);
            assertThrows(IllegalStateException.class, () -> retired.tick(5));
            // The first answer cannot be told apart, so it belongs to the replacement.
            f.acknowledge();
            assertSame(replacement, f.state.model());
            assertTrue(f.screens.acceptsClicks());
            assertNotNull(f.screens.acknowledgedContainer(2));
            f.screens.request(new PlayerInventoryScreenRequest(2, false));
            assertNull(f.state.model());
            assertThrows(IllegalStateException.class, () -> replacement.updateQuery("stone"));
        }
    }

    @Test
    void openingWithoutAnOptionsPacketPopulatesTheNativeInitialSearchView() throws Exception {
        final var f = installed(true, false);
        final var options = new InventoryOptionsStorage();
        when(f.context.items.user().get(InventoryOptionsStorage.class)).thenReturn(options);
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        final var model = f.state.model();
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        assertEquals(4, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        assertEquals(new InventoryOptions(5, 2, false, 0, 0), f.state.preferences());
        options.applyInventory(new InventoryOptions(0, 0, true, 0, 0), false);
        f.state.tick();
        assertSame(model, f.state.model());
        assertEquals(new InventoryOptions(0, 0, true, 0, 0), f.state.preferences());
        model.refresh(CreativeInventoryModel.View.SEARCH, false);
        assertEquals(1, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
    }

    @Test
    void profileArrivalAndCatalogReplacementKeepTheBackendAndItsOwnedQuery() throws Exception {
        final var f = installed(true, false);
        final var options = new InventoryOptionsStorage();
        options.applyInventory(new InventoryOptions(5, 0, true, 0, 0), false);
        when(f.context.items.user().get(InventoryOptionsStorage.class)).thenReturn(options);
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        final var model = f.state.model();
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        model.updateQuery("on");
        model.selectOutput(new BedrockItem(IDENTIFIER));
        assertTrue(f.state.preferences().filtering());
        assertEquals(1, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        options.applyInventory(new InventoryOptions(5, 0, false, 2, 2), false);
        f.state.tick();
        assertSame(model, f.state.model());
        assertEquals(4, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        assertFalse(model.selectedOutput().isEmpty());
        f.context.abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, false);
        final var catalog = f.context.items.creativeCatalog();
        f.context.items.setCreativeCatalog(catalog.groups(), catalog.entries().reversed());
        for (int tick = 0; tick < 20; tick++) {
            f.state.tick();
        }
        assertSame(model, f.state.model());
        assertArrayEquals(NbtUtf8.encode("on"), model.query());
        assertFalse(model.selectedOutput().isEmpty());
        assertEquals(4, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().eligibleCount());
        assertEquals(3, model.collections().collection(CreativeInventoryModel.View.SEARCH).snapshot().ordered().getFirst().item().data());
    }

    @Test
    void workbenchReopeningRetainsQueryButReplacesTheModelWhenTheContainerObjectIsReused() throws Exception {
        final var f = installed(false, false);
        final var inventory = f.context.inventory.inventory();
        f.screens.request(new PlayerInventoryScreenRequest(1, true));
        final var player = f.state.model();
        final var workbench = new CraftingTableContainer(f.context.items.user(), (byte) 5, null, null);
        inventory.setCurrentContainer(workbench);
        final var retired = f.state.model();
        assertNotNull(retired);
        retired.updateQuery("Honey Block");
        retired.selectOutput(new BedrockItem(IDENTIFIER));
        assertThrows(IllegalStateException.class, () -> player.tick(5));
        f.screens.request(new PlayerInventoryScreenRequest(1, false));
        assertSame(retired, f.state.model());
        inventory.setCurrentContainerClosed(false);
        assertNull(f.state.model());
        inventory.setCurrentContainer(workbench);
        assertNotNull(f.state.model());
        assertNotSame(retired, f.state.model());
        assertArrayEquals(NbtUtf8.encode("Honey Block"), f.state.model().query());
        assertTrue(f.state.model().selectedOutput().isEmpty());
        assertThrows(IllegalStateException.class, () -> retired.tick(5));
        assertThrows(IllegalStateException.class, () -> retired.updateQuery("late edit"));
        assertArrayEquals(NbtUtf8.encode("Honey Block"), f.state.model().query());
    }

    @Test
    void playerAndWorkbenchOpeningsRetainTheLatestQueryAndItsExplicitClear() throws Exception {
        // A newer opening sends its own open while the earlier one is unanswered.
        try (var packets = mockStatic(PacketWrapper.class, RETURNS_MOCKS)) {
            final var f = installed(false, false);
            final var inventory = f.context.inventory.inventory();
            f.screens.request(new PlayerInventoryScreenRequest(1, true));
            final var player = f.state.model();
            player.updateQuery("oak planks");
            final var workbench = new CraftingTableContainer(f.context.items.user(), (byte) 5, null, null);
            inventory.setCurrentContainer(workbench);
            final var table = f.state.model();
            assertNotSame(player, table);
            assertArrayEquals(NbtUtf8.encode("oak planks"), table.query());
            table.updateQuery("honey block");
            f.screens.request(new PlayerInventoryScreenRequest(1, false));
            inventory.setCurrentContainerClosed(false);
            f.screens.request(new PlayerInventoryScreenRequest(2, true));
            final var replacement = f.state.model();
            assertNotSame(table, replacement);
            assertArrayEquals(NbtUtf8.encode("honey block"), replacement.query());
            assertThrows(IllegalStateException.class, () -> table.updateQuery("late edit"));
            replacement.updateQuery("");
            f.screens.request(new PlayerInventoryScreenRequest(2, false));
            f.screens.request(new PlayerInventoryScreenRequest(3, true));
            assertNotSame(replacement, f.state.model());
            assertArrayEquals(new byte[0], f.state.model().query());
        }
    }

    @Test
    void anotherConnectionStartsWithAnEmptyQuery() throws Exception {
        // A newer opening sends its own open while the earlier one is unanswered.
        try (var packets = mockStatic(PacketWrapper.class, RETURNS_MOCKS)) {
            final var first = installed(false, false);
            first.screens.request(new PlayerInventoryScreenRequest(1, true));
            first.state.model().updateQuery("honey block");
            first.screens.request(new PlayerInventoryScreenRequest(1, false));
            final var second = installed(false, false);
            second.screens.request(new PlayerInventoryScreenRequest(1, true));
            assertArrayEquals(new byte[0], second.state.model().query());
            first.screens.request(new PlayerInventoryScreenRequest(2, true));
            assertArrayEquals(NbtUtf8.encode("honey block"), first.state.model().query());
        }
    }

    private static Installed installed(final boolean instabuild, final boolean filtering) throws Exception {
        final var context = context(instabuild, filtering);
        final var user = context.items.user();
        context.inventory.inventory().setCurrentContainerClosed(false);
        // Each key press comes after the native 200 ms inventory key interval.
        final long[] now = {System.nanoTime()};
        final var screens = spy(new PlayerInventoryScreenTracker(user, () -> now[0] += TimeUnit.MILLISECONDS.toNanos(200)));
        doReturn(true).when(screens).enabled();
        when(user.get(PlayerInventoryScreenTracker.class)).thenReturn(screens);
        final var options = new InventoryOptionsStorage();
        options.applyInventory(new InventoryOptions(5, 0, filtering, 2, 2), false);
        when(user.get(InventoryOptionsStorage.class)).thenReturn(options);
        final var state = new NativePlayerRecipeState(user);
        when(user.get(NativePlayerRecipeState.class)).thenReturn(state);
        return new Installed(context, screens, state);
    }

    private static void populate(final PlayerRecipeModel model) {
        for (int frame = 0; frame < 20 && !model.collections().ready(); frame++) {
            model.tick(6);
        }
        assertTrue(model.collections().ready());
    }

    private static Context context(final boolean instabuild, final boolean filtering) throws Exception {
        final var inventory = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER - 1);
        final var items = inventory.items();
        final var recipes = new CraftingDataTracker(items.user());
        when(items.user().get(CraftingDataTracker.class)).thenReturn(recipes);
        final var abilities = RegisteredPlayerRecipeAvailabilityTest.playerAbilities(inventory);
        abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, instabuild);
        final var rules = mock(GameRulesStorage.class);
        when(items.user().get(GameRulesStorage.class)).thenReturn(rules);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        recipes.updateCraftingDataList(List.of(new CraftingDataStorage(RecipeType.SHAPED, 1,
                new ShapedRecipe("a", new UUID(0, 1), "crafting_table", 0, 1, 1,
                        List.of(new ItemDescriptor.ItemNameDescriptor("test:ordinary_1", 0, 1)),
                        List.of(new BedrockItem(IDENTIFIER)), false), false)), true);
        recipes.updateUnlockedRecipes(1, List.of("a"));
        inventory.inventory().getInventoryContainer().setItem(9, new BedrockItem(IDENTIFIER, (short) 0, (byte) 3));
        final var entries = new ArrayList<CreativeCatalog.Entry>();
        for (int metadata = 0; metadata < 4; metadata++) {
            entries.add(new CreativeCatalog.Entry(metadata + 1, 0,
                    new BedrockItem(IDENTIFIER, (short) metadata, (byte) 1), javaItem(), false, false));
        }
        items.setCreativeCatalog(List.of(new CreativeCatalog.Group(1, "g", new BedrockItem(IDENTIFIER), javaItem())), entries);
        final var primary = new AtomicInteger();
        final var secondary = new AtomicInteger();
        doAnswer(call -> {
            primary.incrementAndGet();
            return "stone";
        }).when(items).itemPrimaryName(any());
        doAnswer(call -> {
            secondary.incrementAndGet();
            return "other";
        }).when(items).itemSecondaryDescription(any());
        final var model = items.playerRecipeModel(inventory.owner(), filtering, true, new byte[0]);
        return new Context(inventory, items, abilities, model, primary, secondary);
    }

    private static StructuredItem javaItem() throws ReflectiveOperationException {
        final var data = new StructuredDataContainer();
        final var lookup = StructuredDataContainer.class.getDeclaredField("lookup");
        lookup.setAccessible(true);
        lookup.set(data, mock(FullMappings.class));
        return new StructuredItem(1, 1, data);
    }

    private static byte[] previewBytes(final Item item) {
        final var buffer = Unpooled.buffer();
        try {
            VersionedTypes.V26_3.item.write(buffer, item);
            return ByteBufUtil.getBytes(buffer);
        } finally {
            buffer.release();
        }
    }

    private record Installed(Context context, PlayerInventoryScreenTracker screens, NativePlayerRecipeState state) {
        private void acknowledge() {
            final var owner = new InventoryContainer(this.context.items.user(), (byte) 0, null,
                    this.context.inventory.inventory().getInventoryContainer());
            this.context.inventory.inventory().setCurrentContainer(owner);
            this.screens.opened();
        }
    }

    private record Context(PlayerRecipeAvailabilityTest.Context inventory, ItemRewriter items, PlayerAbilities abilities,
                           PlayerRecipeModel model, AtomicInteger primary, AtomicInteger secondary) { }

}
