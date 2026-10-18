/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2025 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.model.container.block;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;

import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.CookingRecipeAvailability;
import net.raphimc.viabedrock.api.model.container.CookingRecipeCatalog;
import net.raphimc.viabedrock.api.model.container.CookingRecipeSources;
import net.raphimc.viabedrock.api.model.container.CookingRecipeInputs;
import net.raphimc.viabedrock.api.model.container.FurnaceRecipePlacement;
import net.raphimc.viabedrock.api.model.container.NativeCookingRecipeSelection;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.Function;

public class FurnaceContainer extends Container {

    private NativeCookingRecipeSelection.Selection nativeSelection = new NativeCookingRecipeSelection.Selection();

    public FurnaceContainer(
            final UserConnection user, final byte containerId, final TextComponent title, final BlockPosition position) {
        super(
                user,
                containerId,
                ContainerType.FURNACE,
                title,
                position,
                3,
                CustomBlockTags.FURNACE);
    }

    public FurnaceContainer(
            final UserConnection user,
            final byte containerId,
            final ContainerType type,
            final TextComponent title,
            final BlockPosition position,
            final String... validBlockTags) {
        super(user, containerId, type, title, position, 3, validBlockTags);
    }

    public boolean acceptsRecipe(final CraftingDataStorage data) {
        if (data == null || !(data.recipe() instanceof ShapelessRecipe recipe)
                || recipe.getIngredients().size() != 1 || recipe.getResults().isEmpty()) {
            return false;
        }
        final String tag = switch (this.type()) {
            case FURNACE -> "furnace";
            case BLAST_FURNACE -> "blast_furnace";
            case SMOKER -> "smoker";
            default -> throw new IllegalStateException("Not a cooking container");
        };
        return tag.equals(recipe.getRecipeTag());
    }

    public boolean handleRecipePlacement(final CraftingDataStorage data, final boolean maxItems) {
        final InventoryTracker inventory = this.user.get(InventoryTracker.class);
        final InventoryRequestTracker requests = this.user.get(InventoryRequestTracker.class);
        if (inventory.getCurrentContainer() != this || inventory.getPendingCloseContainer() != null
                || !requests.canStartRecipePlacement()
                || !inventory.getHudContainer().getItem(0).isEmpty()) {
            return false;
        }
        final List<BedrockItem> inputs = this.recipeInputs(data);
        if (inputs == null || this.recipeAvailability(inputs, false, false) >= 2) {
            return false;
        }
        final InventoryContainer player = inventory.getInventoryContainer();
        final var items = this.user.get(ItemRewriter.class);
        final var plan = FurnaceRecipePlacement.plan(data, this, player, maxItems,
                items::maxStackSize, items::recipeKey, items::canMerge,
                candidate -> inputs.stream().anyMatch(input -> items.matchesRecipeStack(input, candidate)));
        if (plan == null) {
            return false;
        }
        if (!plan.hasTransfers()) {
            return true;
        }
        final int requestId = requests.nextRequestId();
        final ItemStackRequestInfo request = new ItemStackRequestInfo(requestId,
                plan.actions(requestId), List.of(), TextProcessingEventOrigin.unknown);
        requests.addRequest(new InventoryRequestStorage(request, 0,
                inventory.getHudContainer().copy(), List.of(this.copy(), player.copy())));
        plan.apply(this, player);
        PacketFactory.sendJavaContainerSetContent(this.user, this);
        PacketFactory.sendJavaContainerSetContent(this.user, player);
        PacketFactory.sendBedrockInventoryRequest(this.user, new ItemStackRequestInfo[]{request});
        return true;
    }

    public CookingRecipeCatalog recipeCatalog() {
        return new CookingRecipeCatalog(this.user, this);
    }

    /** Execute the authored primary selection independently of Java's recipe-book quantity mode. */
    public boolean handleNativeRecipeSelection(final CookingRecipeCatalog catalog, final CraftingDataStorage data, final boolean focused) {
        final var inventory = this.user.get(InventoryTracker.class);
        final var requests = this.user.get(InventoryRequestTracker.class);
        final var session = this.user.get(GameSessionStorage.class);
        if (session == null || !session.isInventoryServerAuthoritative()
                || inventory.getCurrentContainer() != this || inventory.getPendingCloseContainer() != null
                || !requests.canStartRecipePlacement() || requests.isPredictingClick()
                || !focused && !inventory.getHudContainer().getItem(0).isEmpty() || !this.acceptsRecipe(data)) {
            return false;
        }
        final var inputs = catalog.inputs(data);
        final var items = this.user.get(ItemRewriter.class);
        final var output = ((ShapelessRecipe) data.recipe()).getResults().getFirst();
        final var player = inventory.getInventoryContainer();
        final var stationBefore = Arrays.stream(this.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);
        final var playerBefore = Arrays.stream(player.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);
        final var cursor = inventory.getHudContainer();
        final long cursorRevision = cursor.serverRevision();
        final var cursorBefore = Arrays.stream(cursor.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);
        final var plan = NativeCookingRecipeSelection.plan(this, player, inputs, output, this.nativeSelection,
                items::maxStackSize, items::recipeKey, items::matchesRecipeStack, items::matchesStackQuery, items::canMerge);
        if (plan == null || !catalog.current(this.user.get(CraftingDataTracker.class))
                || inventory != this.user.get(InventoryTracker.class) || inventory.getCurrentContainer() != this
                || inventory.getPendingCloseContainer() != null || !requests.canStartRecipePlacement()
                || !Arrays.equals(stationBefore, this.getItems()) || !Arrays.equals(playerBefore, player.getItems())
                || cursor.serverRevision() != cursorRevision || !Arrays.equals(cursorBefore, cursor.getItems())) {
            return false;
        }
        for (final var transfer : plan.transfers()) {
            for (final var slot : List.of(transfer.source(), transfer.destination())) {
                final var item = slot.owner().getItem(slot.index());
                if (!item.isEmpty() && (item.netId() == null || item.netId() <= 0)) {
                    return false;
                }
            }
        }
        if (!plan.transfers().isEmpty()) {
            final var batch = new ArrayList<InventoryRequestStorage>();
            final var changed = new HashMap<PhysicalSlot, Integer>();
            requests.setPredictingClick(true);
            try {
                for (final var transfer : plan.transfers()) {
                    final int id = requests.nextRequestId();
                    final var source = transfer.source();
                    final var destination = transfer.destination();
                    final var from = source.owner().getItem(source.index());
                    final var to = destination.owner().getItem(destination.index());
                    final var action = new ItemStackRequestAction.PlaceAction(transfer.count(),
                            nativeSlot(source, changed.get(new PhysicalSlot(source.owner(), source.index()))),
                            nativeSlot(destination, changed.get(new PhysicalSlot(destination.owner(), destination.index()))));
                    final var request = new InventoryRequestStorage(new ItemStackRequestInfo(id, List.of(action),
                            List.of(), TextProcessingEventOrigin.unknown), 0, inventory.getHudContainer().copy(),
                            List.of(this.copy(), player.copy()));
                    final var moved = to.isEmpty() ? from.copy() : to.copy();
                    moved.setAmount(to.amount() + transfer.count());
                    moved.setNetId(id);
                    final var remaining = NativeCookingRecipeSelection.remainder(from, transfer.count());
                    remaining.setNetId(id);
                    source.owner().setItem(source.index(), remaining);
                    destination.owner().setItem(destination.index(), moved);
                    changed.put(new PhysicalSlot(source.owner(), source.index()), id);
                    changed.put(new PhysicalSlot(destination.owner(), destination.index()), id);
                    request.capturePrediction(inventory);
                    batch.add(request);
                }
                requests.sendTransferBatch(batch);
            } catch (final RuntimeException error) {
                this.setItems(stationBefore);
                player.setItems(playerBefore);
                throw error;
            } finally {
                requests.setPredictingClick(false);
            }
            PacketFactory.sendJavaContainerSetContent(this.user, this);
            PacketFactory.sendJavaContainerSetContent(this.user, player);
        }
        this.nativeSelection = plan.selection();
        return true;
    }

    private static ItemStackRequestSlotInfo nativeSlot(final NativeCookingRecipeSelection.Slot slot, final Integer changedId) {
        final var item = slot.owner().getItem(slot.index());
        return new ItemStackRequestSlotInfo(new FullContainerName(slot.collection(), null), (byte) slot.index(),
                changedId != null ? changedId : item.isEmpty() ? 0 : item.netId());
    }

    /** Native output availability includes all matching unlocked alternatives at this station. */
    public int recipeAvailability(final CraftingDataStorage data, final boolean filtering, final boolean includeCursor) {
        return this.recipeAvailability(this.recipeCatalog(), data, filtering, includeCursor);
    }

    public int recipeAvailability(final CookingRecipeCatalog catalog, final CraftingDataStorage data,
                                  final boolean filtering, final boolean includeCursor) {
        final List<BedrockItem> inputs = this.acceptsRecipe(data) && catalog.current(this.user.get(CraftingDataTracker.class))
                ? catalog.inputs(data) : null;
        return inputs != null ? this.recipeAvailability(inputs, filtering, includeCursor) : filtering ? 3 : 2;
    }

    private List<BedrockItem> recipeInputs(final CraftingDataStorage data) {
        if (!this.acceptsRecipe(data)) {
            return null;
        }
        final var recipe = (ShapelessRecipe) data.recipe();
        final var items = this.user.get(ItemRewriter.class);
        final BedrockItem output = recipe.getResults().getFirst();
        final var definition = items.getItemRegistry().definition(output);
        if (output.isEmpty() || definition == null || "minecraft:air".equals(definition.identifier())) {
            return null;
        }
        return CookingRecipeInputs.expand(this.user, recipe.getIngredients().getFirst());
    }

    private int recipeAvailability(final List<BedrockItem> inputs, final boolean filtering, final boolean includeCursor) {
        final var items = this.user.get(ItemRewriter.class);
        final var inventory = this.user.get(InventoryTracker.class);
        final BedrockItem[] player = inventory.getInventoryContainer().getItems();
        final var providers = List.of(new BedrockItem[]{this.getItem(0)}, new BedrockItem[]{this.getItem(1)},
                Arrays.copyOfRange(player, 0, 9), Arrays.copyOfRange(player, 9, 36),
                includeCursor ? new BedrockItem[]{inventory.getHudContainer().getItem(0)} : new BedrockItem[0]);
        return CookingRecipeAvailability.evaluate(true, filtering, inputs, input ->
                CookingRecipeSources.collect(providers, Function.identity(), items::recipeKey,
                        item -> items.matchesRecipeStack(input, item)));
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return switch (slot) {
            case 0 -> new FullContainerName(ContainerEnumName.FurnaceIngredientContainer, null);
            case 1 -> new FullContainerName(ContainerEnumName.FurnaceFuelContainer, null);
            case 2 -> new FullContainerName(ContainerEnumName.FurnaceResultContainer, null);
            default ->
                    throw new IllegalArgumentException(
                            "Invalid slot for Furnace Container: " + slot);
        };
    }

    @Override
    public boolean canPlaceItem(final int slot, final BedrockItem item, final int amount) {
        // Only the Bedrock server fills the result slot. An empty swap still takes the output.
        return (slot != 2 || item.isEmpty()) && super.canPlaceItem(slot, item, amount);
    }

    @Override
    public short translateContainerData(final int containerData) {
        return switch (containerData) {
            case 0 -> 2; // Progress arrow
            case 1 -> 0; // Fuel progress
            case 2 -> 1; // Max fuel progress
            case 3 -> 3; // Max progress arrow
            default -> -1; // Unknown
        };
    }

    private record PhysicalSlot(Container owner, int slot) { }

}
