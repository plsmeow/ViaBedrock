/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.GsonUtil;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryAction;
import net.raphimc.viabedrock.api.model.NativeBundleAction;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryMessage;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryResult;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.NativeBundleInputSession;
import net.raphimc.viabedrock.api.model.container.NativeBundleActionSession;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCrafting;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.api.resourcepack.ui.PlayerInventoryUi;
import net.raphimc.viabedrock.api.resourcepack.ui.RecipeCollection;
import net.raphimc.viabedrock.api.util.JavaItems;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.NativeSort;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.CreativeInventoryModel;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.InventoryOptions;
import net.raphimc.viabedrock.protocol.model.NativeCraftingContext;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeContext;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeModel;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.GameTypeRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

/** Retains the installed player/workbench model without granting it item-request ownership. */
public final class NativePlayerRecipeState extends StoredObject {

    static final int FRAMES_PER_GAME_TICK = 3;

    private long opening;
    private PlayerRecipeContext context;
    private PlayerRecipeModel model;
    private byte[] query = new byte[0];
    private CreativeCatalog catalog;
    private InventoryOptions preferences;
    private Inputs inputs;
    private NativePlayerInventoryMessage publication;
    private NativeBundleInputSession bundleInputs;
    private JsonUiProgram publishedProgram;
    private boolean publicationFailed;
    private boolean presentationDirty = true;
    private boolean actionsAdvertised;
    private long lastRequest;
    private CraftingDataTracker.RecipePreview craftingPreview;

    public NativePlayerRecipeState(final UserConnection user) {
        super(user);
    }

    public void openPlayer(final long opening) {
        if (this.opening == opening && this.model() != null) {
            return;
        }
        this.begin(PlayerRecipeContext.forPlayerOpening(this.user(), this.user().get(PlayerInventoryScreenTracker.class), opening));
        this.opening = opening;
    }

    public void containerOpened(final Container container) {
        if (!this.user().get(PlayerInventoryScreenTracker.class).enabled()) {
            this.clear();
        } else if (container instanceof CraftingTableContainer) {
            this.begin(PlayerRecipeContext.forContainer(this.user(), container));
        } else if (!(container instanceof InventoryContainer)) {
            this.clear();
        }
    }

    private void begin(final PlayerRecipeContext context) {
        this.clear();
        context.requireCurrent();
        this.context = context;
        this.preferences = this.user().get(InventoryOptionsStorage.class).inventoryOptions();
        final var items = this.user().get(ItemRewriter.class);
        this.catalog = items.creativeCatalog();
        // The native player profile exists before this controller reads its filtering policy.
        this.model = items.playerRecipeModel(context, this.preferences.filtering(), true, this.query);
    }

    /** A deferred player screen waits for this opening's first publication while one can still be made. */
    public boolean awaitsPublication(final long opening) {
        return this.opening == opening && this.model() != null && !this.context.workbench() && this.actionsEnabled()
                && !this.publicationFailed && (this.publication == null || this.publication.opening() != opening);
    }

    public void closePlayer(final long opening) {
        if (this.opening == opening) {
            this.clear();
        }
    }

    /** Null means the presentation retired; it never means that an empty catalog was substituted. */
    public PlayerRecipeModel model() {
        if (this.context != null && !this.context.isCurrent()) {
            this.clear();
        }
        return this.model;
    }

    public InventoryOptions preferences() {
        return this.preferences;
    }

    public void tick() {
        this.refreshCapability();
        if (this.model() == null) {
            return;
        }
        final var items = this.user().get(ItemRewriter.class);
        final var preferences = this.user().get(InventoryOptionsStorage.class).inventoryOptions();
        if (items.creativeCatalog() != this.catalog) {
            this.catalog = items.creativeCatalog();
            this.model.replaceCatalog(items);
            this.inputs = null;
            this.craftingPreview = null;
        }
        if (preferences.filtering() != this.preferences.filtering()) {
            this.model.reinstallPolicies(preferences.filtering());
        }
        this.preferences = preferences;
        final var rules = this.user().get(GameRulesStorage.class);
        final var player = this.user().get(EntityTracker.class).getClientPlayer();
        final var session = this.user().get(GameSessionStorage.class);
        final var inputs = new Inputs(this.context.sources(true), this.context.recipeTags(this.user().get(CraftingDataTracker.class)),
                this.user().get(CraftingDataTracker.class).catalogRevision(),
                this.user().get(EntityTracker.class).getClientPlayer().abilities().getBooleanValue(AbilitiesIndex.Instabuild),
                rules != null && Boolean.TRUE.equals(rules.getGameRule("recipesUnlock")),
                rules != null && Boolean.TRUE.equals(rules.getGameRule("doLimitedCrafting")), preferences,
                player.gameType(), session == null ? null : session.getLevelGameType());
        if (!Objects.equals(this.inputs, inputs)) {
            if (this.inputs != null && (this.inputs.recipes != inputs.recipes || this.inputs.gameType != inputs.gameType
                    || this.inputs.levelGameType != inputs.levelGameType)) {
                this.craftingPreview = null;
            }
            this.model.collections().invalidateAll();
            this.inputs = inputs;
            this.presentationDirty = true;
            this.publicationFailed = false;
        }
        // Population advances against the retained native player-profile tab. Native spends one budget per
        // controller tick, which runs every rendered frame; a 60 fps client runs three frames per game tick.
        boolean changed = false;
        for (int frame = 0; frame < FRAMES_PER_GAME_TICK; frame++) {
            changed |= this.model.tick(preferences.leftTab());
        }
        if (changed) {
            this.presentationDirty = true;
        }
        this.publish();
    }

    public boolean actionsEnabled() {
        final var channels = this.user().get(ChannelStorage.class);
        return channels != null && channels.hasChannel(NativePlayerInventoryMessage.CHANNEL)
                && channels.hasChannel(NativePlayerInventoryResult.CHANNEL)
                && ResourcePackStorage.nativeUiContext(this.user(), NativePlayerInventoryMessage.CHANNEL) != 0
                && this.user().get(GameSessionStorage.class) != null && this.user().get(GameSessionStorage.class).isInventoryServerAuthoritative()
                && this.user().getProtocolInfo().getClientState() == State.PLAY;
    }

    /** Invoked on the same inventory tick after source and retained-collection updates. */
    private void publish() {
        if (!this.actionsEnabled() || this.publicationFailed || !this.model.collections().settled()) {
            return;
        }
        final var inventory = this.user().get(InventoryTracker.class);
        final long generation = this.context.workbench() ? inventory.currentContainerGeneration()
                : this.user().get(PlayerInventoryScreenTracker.class).acknowledgedContainer(this.opening) == null ? 0 : inventory.currentContainerGeneration();
        final var resources = this.user().get(ResourcePackStorage.class);
        final var program = resources.getJsonUiProgram();
        final boolean bundleChanged = this.bundleInputs != null && !this.bundleInputs.current();
        if (!this.presentationDirty && !bundleChanged && program == this.publishedProgram && this.publication != null && this.publication.generation() == generation) {
            return;
        }
        try {
            final var snapshot = this.snapshot(generation);
            final int menuId = this.context.workbench() ? Byte.toUnsignedInt(inventory.getCurrentContainer().javaContainerId()) : 0;
            final int uiContext = resources.getUiContextGeneration();
            if (uiContext == 0 || !new PlayerInventoryUi(program).presents(this.context.workbench())) {
                throw new IllegalArgumentException("Missing authored player inventory host");
            }
            final var message = new NativePlayerInventoryMessage(uiContext, menuId, this.opening, generation,
                    this.publication == null ? 1 : Math.incrementExact(this.publication.revision()),
                    GsonUtil.getGson().toJson(snapshot.state), snapshot.items, snapshot.craftingPreview);
            this.context.requireCurrent();
            if (this.publication == null || !message.snapshot().equals(this.publication.snapshot())
                    || !JavaItems.same(message.items(), this.publication.items())
                    || !JavaItems.same(message.craftingPreview(), this.publication.craftingPreview())
                    || generation != this.publication.generation() || program != this.publishedProgram
                    || uiContext != this.publication.context() || bundleChanged) {
                final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
                packet.write(Types.STRING, NativePlayerInventoryMessage.CHANNEL);
                packet.write(NativePlayerInventoryMessage.TYPE, message);
                packet.send(BedrockProtocol.class);
                this.publication = message;
                this.bundleInputs = NativeBundleInputSession.capture(this.user(), message);
            }
            this.publishedProgram = program;
            this.presentationDirty = false;
        } catch (final RuntimeException unsupported) {
            this.publicationFailed = true;
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unable to publish authored player inventory", unsupported);
        }
        if (!this.context.workbench()) {
            this.user().get(PlayerInventoryScreenTracker.class).presentationSettled(this.opening);
        }
    }

    public NativePlayerInventoryMessage publication() {
        return this.model() == null ? null : this.publication;
    }

    private void refreshCapability() {
        final boolean available = this.actionsEnabled();
        if (available == this.actionsAdvertised) {
            return;
        }
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.actionsAdvertised = false;
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, available ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, (NativePlayerInventoryAction.CHANNEL + "\0" + NativePlayerInventoryAction.AUTO_DESTROY_CHANNEL
                + "\0" + NativeBundleAction.CHANNEL + "\0" + NativeBundleAction.SELECTION_CHANNEL).getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
        this.actionsAdvertised = available;
    }

    /** Refresh before admitting a command: an older preview cannot authorize a changed source or opening. */
    public NativeBundleActionSession.Outcome handleBundleAction(final NativeBundleAction action) {
        this.tick();
        final var message = this.publication();
        if (!this.actionsEnabled() || !action.belongsTo(message, this.lastRequest) || !this.canRequest(message)) {
            return null;
        }
        this.lastRequest = action.request();
        final var result = this.bundleInputs == null ? null : this.bundleInputs.execute(action);
        if (result == null) {
            return null;
        }
        this.presentationDirty = true;
        final var inventory = this.user().get(InventoryTracker.class);
        PacketFactory.sendJavaContainerSetContent(this.user(), inventory.getCurrentContainer());
        if (inventory.getCurrentContainer() != inventory.getInventoryContainer()) {
            PacketFactory.sendJavaContainerSetContent(this.user(), inventory.getInventoryContainer());
        }
        return result;
    }

    /** Refresh before admitting a command: an older preview cannot authorize a changed source or opening. */
    public boolean handleAction(final NativePlayerInventoryAction action) {
        this.tick();
        final var message = this.publication();
        if (!this.actionsEnabled() || !action.belongsTo(message, this.lastRequest)) {
            return false;
        }
        this.lastRequest = action.request();
        if (action.kind() == NativePlayerInventoryAction.Kind.PREFERENCES) {
            final var options = this.user().get(InventoryOptionsStorage.class);
            options.applyInventory(action.options(), this.context.workbench());
            final var packet = PacketWrapper.create(ServerboundBedrockPackets.SET_PLAYER_INVENTORY_OPTIONS, this.user());
            packet.write(BedrockTypes.INVENTORY_OPTIONS, action.options());
            packet.sendToServer(BedrockProtocol.class);
            options.sendJavaSettings(this.user());
            this.presentationDirty = true;
            return true;
        }
        if (action.kind() == NativePlayerInventoryAction.Kind.SEARCH) {
            this.model.updateQuery(action.query());
            this.presentationDirty = true;
            return true;
        }
        final var state = message.state();
        if (action.kind() == NativePlayerInventoryAction.Kind.AUTO_DESTROY) {
            return state.creative() && !state.workbench() && state.effectiveLayout() == 3 && this.canRequest(message)
                    && this.destroyCreativeHotbar(action.target() - 36);
        }
        if (action.target() >= state.cells().size() || state.cells().get(action.target()).id() != action.target()
                || state.cells().get(action.target()).disabled() && action.kind() != NativePlayerInventoryAction.Kind.PRIMARY) {
            return false;
        }
        final var view = Arrays.stream(CreativeInventoryModel.View.values()).filter(value -> value.leftTab() == state.leftTab()).findFirst().orElse(null);
        if (view == null) {
            return false;
        }
        final var collection = this.model.collections().collection(view);
        if (action.target() >= collection.snapshot().rows().size()) {
            return false;
        }
        final var row = collection.snapshot().rows().get(action.target());
        if (row instanceof RecipeCollection.Header<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> header) {
            if (state.cells().get(action.target()).disabled() || action.kind() != NativePlayerInventoryAction.Kind.PRIMARY) {
                return false;
            }
            final boolean changed = collection.toggleHeader(header.group()) != null;
            this.presentationDirty |= changed;
            return changed;
        }
        final var entry = row instanceof RecipeCollection.Item<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> item
                ? item.entry() : ((RecipeCollection.Member<CreativeCatalog.CollectionEntry, CreativeCatalog.Group>) row).entry();
        final var inventory = this.user().get(InventoryTracker.class);
        if (!this.canRequest(message)) {
            return false;
        }
        final var owner = inventory.getCurrentContainer();
        this.model.selectOutput(entry.item());
        this.presentationDirty = true;
        if (state.creative()) {
            return action.kind() == NativePlayerInventoryAction.Kind.BULK ? this.placeCreative(entry)
                    : this.pickCreative(entry, action.kind() == NativePlayerInventoryAction.Kind.SECONDARY);
        }
        if (action.kind() == NativePlayerInventoryAction.Kind.BULK) {
            return this.placeSurvival(entry);
        }
        if (action.kind() == NativePlayerInventoryAction.Kind.SECONDARY && !state.creative()) {
            return true;
        }
        if (action.kind() != NativePlayerInventoryAction.Kind.PRIMARY) {
            return false;
        }
        final var recipes = this.user().get(CraftingDataTracker.class);
        final var preview = recipes.playerRecipePreview(entry.item(), this.context);
        if (preview == null) {
            return false;
        }
        this.craftingPreview = preview;
        if (state.cells().get(action.target()).disabled()) {
            return true;
        }
        final boolean placed = owner instanceof InventoryContainer player ? player.handleRecipePlacement(preview.recipe(), true)
                : owner instanceof CraftingTableContainer table && table.handleRecipePlacement(preview.recipe(), true);
        if (placed) {
            PacketFactory.sendJavaContainerSetContent(this.user(), owner);
            PacketFactory.sendJavaContainerSetContent(this.user(), inventory.getInventoryContainer());
        }
        return true;
    }

    private boolean canRequest(final NativePlayerInventoryMessage message) {
        final var inventory = this.user().get(InventoryTracker.class);
        final var requests = this.user().get(InventoryRequestTracker.class);
        return message.generation() != 0 && inventory.currentContainerGeneration() == message.generation()
                && requests.canStartRecipePlacement() && !requests.isPredictingClick()
                && (this.context.workbench() || this.user().get(PlayerInventoryScreenTracker.class).acknowledgedContainer(this.opening) == inventory.getCurrentContainer());
    }

    private boolean placeSurvival(final CreativeCatalog.CollectionEntry entry) {
        final var inventory = this.user().get(InventoryTracker.class);
        final var owner = inventory.getCurrentContainer();
        final var recipes = this.user().get(CraftingDataTracker.class);
        final var items = this.user().get(ItemRewriter.class);
        for (final var data : NativeSort.sorted(recipes.outputCandidates(entry.item(), this.context.recipeTags(recipes)),
                Comparator.comparingInt(candidate -> candidate.recipe().getPriority()))) {
            final var rules = this.user().get(GameRulesStorage.class);
            if (rules != null && Boolean.TRUE.equals(rules.getGameRule("recipesUnlock")) && !recipes.isRecipeUnlocked(data)) {
                continue;
            }
            final var candidate = recipes.playerRecipeCandidate(data);
            if (candidate.requiresCraftingTable() && !this.context.workbench()) {
                continue;
            }
            final List<BedrockItem> results = switch (data.recipe()) {
                case ShapedRecipe shaped -> shaped.getResults();
                case ShapelessRecipe shapeless -> shapeless.getResults();
                default -> List.of();
            };
            if (results.isEmpty()) {
                continue;
            }
            final var plan = NativeRecipeCrafting.plan(data.networkId(), candidate.recipe(), this.context.sources(false),
                    owner, inventory, results, items, (index, source) -> recipes.craftDescriptor(data, index, source));
            if (plan == null) {
                continue;
            }
            final var requests = this.user().get(InventoryRequestTracker.class);
            final int id = requests.nextRequestId();
            final var request = new ItemStackRequestInfo(id, plan.actions(id), List.of(), TextProcessingEventOrigin.unknown);
            final var player = inventory.getInventoryContainer();
            requests.addRequest(new InventoryRequestStorage(request, 0, inventory.getHudContainer().copy(),
                    owner == player ? List.of(player.copy()) : List.of(owner.copy(), player.copy())));
            requests.setPredictingClick(true);
            try {
                plan.apply();
                if (owner instanceof CraftingTableContainer table) {
                    table.refreshOutput();
                } else if (owner instanceof InventoryContainer playerOwner) {
                    playerOwner.refreshCraftingOutput();
                }
            } finally {
                requests.setPredictingClick(false);
            }
            PacketFactory.sendBedrockInventoryRequest(this.user(), new ItemStackRequestInfo[] {request});
            PacketFactory.sendJavaContainerSetContent(this.user(), inventory.getHudContainer());
            PacketFactory.sendJavaContainerSetContent(this.user(), player);
            PacketFactory.sendJavaContainerSetContent(this.user(), owner);
            return true;
        }
        return false;
    }

    /** The catalog-only toolbar discards its selected stack without touching the held item. */
    private boolean destroyCreativeHotbar(final int slot) {
        final var tracker = this.user().get(InventoryTracker.class);
        final var inventory = tracker.getInventoryContainer();
        final var previous = inventory.getItem(slot);
        if (previous.isEmpty()) {
            return true;
        }
        if (previous.netId() == null || !inventory.canDiscardItem(slot, previous.amount())) {
            return false;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        final int id = requests.nextRequestId();
        final var action = new ItemStackRequestAction.DestroyAction(previous.amount(), inventory.requestSlotInfo(slot, previous.netId()));
        final var request = new ItemStackRequestInfo(id, List.of(action), List.of(), TextProcessingEventOrigin.unknown);
        requests.addRequest(new InventoryRequestStorage(request, 0, tracker.getHudContainer().copy(), List.of(inventory.copy())));
        requests.setPredictingClick(true);
        try {
            inventory.setItem(slot, BedrockItem.empty());
        } finally {
            requests.setPredictingClick(false);
        }
        PacketFactory.sendBedrockInventoryRequest(this.user(), new ItemStackRequestInfo[] {request});
        PacketFactory.sendJavaContainerSetContent(this.user(), inventory);
        return true;
    }

    /** Primary takes/discards a stack; secondary takes/discards one item. */
    private boolean pickCreative(final CreativeCatalog.CollectionEntry entry, final boolean secondary) {
        final var inventory = this.user().get(InventoryTracker.class);
        final var hud = inventory.getHudContainer();
        if (entry.catalogEntry() == null) {
            return false;
        }
        final var previous = hud.getItem(0);
        final var requests = this.user().get(InventoryRequestTracker.class);
        final int id;
        final BedrockItem cursor;
        final List<ItemStackRequestAction> actions;
        if (!previous.isEmpty()) {
            final int count = secondary ? 1 : previous.amount();
            if (previous.netId() == null || !hud.canDiscardItem(0, count)) {
                return false;
            }
            id = requests.nextRequestId();
            cursor = previous.amount() == count ? BedrockItem.empty() : previous.copy();
            if (!cursor.isEmpty()) {
                cursor.setAmount(previous.amount() - count);
            }
            actions = List.of(new ItemStackRequestAction.DestroyAction(count,
                    hud.requestSlotInfo(0, previous.netId())));
        } else {
            final var result = entry.catalogEntry().bedrockItem().copy();
            final int count = Math.min(secondary ? 1 : 255, this.user().get(ItemRewriter.class).maxStackSize(result));
            if (count <= 0) {
                return false;
            }
            cursor = result.copy();
            cursor.setAmount(count);
            if (!hud.canPlaceItem(0, cursor, count)) {
                return false;
            }
            id = requests.nextRequestId();
            actions = List.of(
                    new ItemStackRequestAction.CraftCreativeAction(entry.catalogEntry().netId(), 1),
                    new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(result.copy()), 1),
                    new ItemStackRequestAction.TakeAction(count,
                            new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, id),
                            hud.requestSlotInfo(0, 0)));
        }
        final var request = new ItemStackRequestInfo(id, actions, List.of(), TextProcessingEventOrigin.unknown);
        requests.addRequest(new InventoryRequestStorage(request, 0, hud.copy(), List.of()));
        requests.setPredictingClick(true);
        try {
            hud.setItem(0, cursor);
        } finally {
            requests.setPredictingClick(false);
        }
        PacketFactory.sendBedrockInventoryRequest(this.user(), new ItemStackRequestInfo[] {request});
        PacketFactory.sendJavaContainerSetContent(this.user(), hud);
        return true;
    }

    /** Native Creative auto-place preserves the cursor and fills existing stacks before empty slots. */
    private boolean placeCreative(final CreativeCatalog.CollectionEntry entry) {
        if (entry.catalogEntry() == null) {
            return false;
        }
        final var tracker = this.user().get(InventoryTracker.class);
        final var inventory = tracker.getInventoryContainer();
        final var items = this.user().get(ItemRewriter.class);
        final var result = entry.catalogEntry().bedrockItem().copy();
        final int maximum = Math.min(255, items.maxStackSize(result));
        if (maximum <= 0) {
            return false;
        }
        final var stack = result.copy();
        stack.setAmount(maximum);
        final var placements = new ArrayList<CreativePlacement>();
        int remaining = maximum;
        for (final boolean merge : new boolean[] {true, false}) {
            for (int slot = 0; slot < inventory.size() && remaining > 0; slot++) {
                final var previous = inventory.getItem(slot);
                if (merge ? previous.isEmpty() || previous.netId() == null || !items.canMerge(stack, previous)
                        : !previous.isEmpty()) {
                    continue;
                }
                final int count = Math.min(remaining, maximum - previous.amount());
                if (count <= 0 || !inventory.canPlaceItem(slot, stack, count)) {
                    continue;
                }
                final var next = previous.isEmpty() ? result.copy() : previous.copy();
                next.setAmount(previous.amount() + count);
                placements.add(new CreativePlacement(slot, count, previous.isEmpty() ? 0 : previous.netId(), next));
                remaining -= count;
            }
        }
        if (placements.isEmpty()) {
            return true;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        final int id = requests.nextRequestId();
        final var output = new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, id);
        final var actions = new ArrayList<ItemStackRequestAction>();
        actions.add(new ItemStackRequestAction.CraftCreativeAction(entry.catalogEntry().netId(), 1));
        actions.add(new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(result.copy()), 1));
        for (final var placement : placements) {
            actions.add(new ItemStackRequestAction.PlaceAction(placement.count(), output,
                    inventory.requestSlotInfo(placement.slot(), placement.networkId())));
        }
        final var request = new ItemStackRequestInfo(id, actions, List.of(), TextProcessingEventOrigin.unknown);
        requests.addRequest(new InventoryRequestStorage(request, 0, tracker.getHudContainer().copy(), List.of(inventory.copy())));
        requests.setPredictingClick(true);
        try {
            for (final var placement : placements) {
                inventory.setItem(placement.slot(), placement.next());
            }
        } finally {
            requests.setPredictingClick(false);
        }
        PacketFactory.sendBedrockInventoryRequest(this.user(), new ItemStackRequestInfo[] {request});
        PacketFactory.sendJavaContainerSetContent(this.user(), inventory);
        return true;
    }

    private Presentation snapshot(final long generation) {
        final var items = this.user().get(ItemRewriter.class);
        final var recipes = this.user().get(CraftingDataTracker.class);
        final var resources = this.user().get(ResourcePackStorage.class);
        final var catalog = items.creativeCatalog();
        final boolean creative = GameTypeRewriter.isCreativeMode(this.inputs.gameType, this.inputs.levelGameType);
        // Native 1.26.60.5 tab callbacks (0x145030b20 and siblings) show every recipe category unless the recipesUnlock
        // game rule (rule 4, read into the controller at 0x13b8) applies to a non-Creative player. Then a tab needs an
        // unlocked recipe in its category. The craftable-only filter never hides a tab.
        final var rules = this.user().get(GameRulesStorage.class);
        final boolean unlockGated = !creative && rules != null && Boolean.TRUE.equals(rules.getGameRule("recipesUnlock"));
        final boolean instabuild = this.user().get(EntityTracker.class).getClientPlayer().abilities().getBooleanValue(AbilitiesIndex.Instabuild);
        final List<String> tabContexts = this.context.recipeTags(recipes);
        final var counts = new ArrayList<Integer>();
        for (final var view : List.of(CreativeInventoryModel.View.CONSTRUCTION, CreativeInventoryModel.View.EQUIPMENT,
                CreativeInventoryModel.View.ITEMS, CreativeInventoryModel.View.NATURE)) {
            this.model.refresh(view, false);
            if (unlockGated) {
                // A tab can contain unlocked workbench recipes even while the personal grid cannot show/craft them.
                // Row eligibility and request admission retain their actual grid and source checks.
                counts.add(Math.toIntExact(this.model.collections().entries(view).stream()
                        .map(CreativeCatalog.CollectionEntry::item)
                        .filter(output -> !output.isEmpty() && items.getItemRegistry().definition(output) != null)
                        .filter(output -> instabuild || !recipes.outputCandidates(output, tabContexts).isEmpty()
                                && recipes.isOutputUnlocked(output, tabContexts))
                        .count()));
            } else {
                // An ungated tab is always shown, even when its category is empty.
                counts.add(Math.max(1, this.model.collections().entries(view).size()));
            }
        }
        final int tab = this.preferences.leftTab();
        final var active = Arrays.stream(CreativeInventoryModel.View.values()).filter(view -> view.leftTab() == tab).findFirst().orElse(null);
        final var cells = new ArrayList<PlayerInventoryUi.Cell>();
        final Map<Integer, Item> previews = new HashMap<>();
        if (active != null) {
            this.model.refresh(active, false);
            final var collection = this.model.collections().collection(active);
            for (final var row : collection.snapshot().rows()) {
                final CreativeCatalog.CollectionEntry entry = switch (row) {
                    case RecipeCollection.Item<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> item -> item.entry();
                    case RecipeCollection.Member<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> member -> member.entry();
                    case RecipeCollection.Header<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> _ -> null;
                };
                final CreativeCatalog.Group group = switch (row) {
                    case RecipeCollection.Header<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> header -> header.group();
                    case RecipeCollection.Member<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> member -> member.group();
                    default -> null;
                };
                final BedrockItem output = entry == null ? group.bedrockIcon() : entry.item();
                final int state = this.model.availability(active, output);
                final int id = cells.size();
                final int modifier = row instanceof RecipeCollection.Header<?, ?> header ? header.expanded() ? 2 : 1 : 0;
                final int source = entry != null && entry.catalogEntry() != null ? entry.catalogEntry().netId() : 0;
                final boolean disabled = !creative && collection.disabled(id, new RecipeCollection.Eligibility<CreativeCatalog.CollectionEntry, CreativeCatalog.Group>() {
                    @Override
                    public int evaluate(final RecipeCollection.Row<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> ignored) {
                        return state;
                    }

                    @Override
                    public boolean represents(final CreativeCatalog.CollectionEntry representative, final CreativeCatalog.Group header) {
                        return representative.item().amount() == header.bedrockIcon().amount()
                                && items.matchesStackQuery(representative.item(), header.bedrockIcon());
                    }
                });
                final boolean needsTable = !this.context.workbench() && recipes.outputCandidates(output, this.context.recipeTags(recipes)).stream()
                        .anyMatch(data -> data.recipe() instanceof ShapedRecipe shaped
                                ? shaped.getWidth() >= 3 || shaped.getHeight() >= 3 : recipes.recipeIngredients(data).size() >= 5);
                final var preview = items.javaItem(output.copy());
                if (preview.isEmpty()) {
                    throw new IllegalArgumentException("Unrepresentable player recipe preview");
                }
                previews.put(id, preview);
                final String texture = disabled ? "textures/ui/recipe_book_red_button" : state == 1
                        ? "textures/ui/recipe_book_light_button" : "textures/ui/recipe_book_item_bg";
                cells.add(new PlayerInventoryUi.Cell(id, source, group == null ? -1 : catalog.groups().indexOf(group), modifier,
                        state, this.model.outputCount(output), disabled, needsTable,
                        group == null ? "" : resources.getTexts().translate(group.name()), Map.of(
                            "#recipe_hover_text", new JsonPrimitive(items.itemPrimaryName(output)),
                            "#container_item_background_texture", new JsonPrimitive(texture))));
            }
        }
        final boolean filtering = this.preferences.filtering();
        final String key = switch (tab) {
            case 1 -> "craftingScreen.tab.construction";
            case 2 -> "craftingScreen.tab.equipment";
            case 3 -> "craftingScreen.tab.items";
            case 4 -> "craftingScreen.tab.nature";
            case 5 -> "craftingScreen.tab." + (creative ? filtering ? "craftableItems" : "allItems" : filtering ? "craftableRecipes" : "allRecipes");
            case 6 -> "craftingScreen.tab.survival";
            default -> "";
        };
        String label = "container.crafting";
        final var anchor = this.context.craftingAnchor();
        if (anchor.position() != null) {
            final int state = this.user().get(ChunkTracker.class).getBlockState(anchor.position());
            final var components = this.user().get(BlockStateRewriter.class).blockComponents(state);
            if (components != null && components.get("minecraft:crafting_table") instanceof CompoundTag crafting) {
                final String name = NativeCraftingContext.read(crafting).tableName();
                if (!name.isEmpty()) {
                    label = name;
                }
            }
        }
        final var state = new PlayerInventoryUi.State(this.context.workbench(), creative,
                this.preferences.inventoryLayout(), this.preferences.craftingLayout(),
                tab, this.preferences.rightTab(), filtering, NbtUtf8.decode(this.model.query()),
                key.isEmpty() ? "" : resources.getTexts().translate(key), resources.getTexts().translate(label), counts, cells, "", -1);
        final Map<Integer, Item> crafting = new HashMap<>();
        if (!creative && generation != 0 && this.craftingPreview != null) {
            this.craftingPreview.slots().forEach((slot, item) -> {
                final var translated = items.javaItem(item);
                if (translated.isEmpty()) {
                    return;
                }
                crafting.put(slot, translated);
            });
            if (!crafting.containsKey(0)) {
                crafting.clear();
            }
        }
        return new Presentation(state, previews, crafting);
    }

    private void clear() {
        // The text survives menu closure; collections and item authority still belong to one opening.
        if (this.model != null) {
            this.query = this.model.query();
        }
        this.opening = 0;
        this.lastRequest = 0;
        this.craftingPreview = null;
        this.context = null;
        this.model = null;
        this.catalog = null;
        this.preferences = null;
        this.inputs = null;
        this.publication = null;
        this.bundleInputs = null;
        this.publishedProgram = null;
        this.presentationDirty = true;
        this.publicationFailed = false;
    }

    private record Presentation(PlayerInventoryUi.State state, Map<Integer, Item> items, Map<Integer, Item> craftingPreview) { }

    private record Inputs(List<NativeRecipeCounter.Source> sources, List<String> tags, long recipes,
                          boolean instabuild, boolean unlocks, boolean limitedCrafting, InventoryOptions preferences, GameType gameType, GameType levelGameType) { }

    private record CreativePlacement(int slot, int count, int networkId, BedrockItem next) { }

}
