/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import net.raphimc.viabedrock.api.model.NativeCookingControl;
import net.raphimc.viabedrock.api.model.NativeCookingSourceAction;
import net.raphimc.viabedrock.api.model.NativeCookingSourceResult;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.api.model.NativeCookingBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleResult;
import net.raphimc.viabedrock.api.model.container.NativeBundleInputSession;
import net.raphimc.viabedrock.api.model.container.NativeBundleActionSession;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.model.NativeCookingQuery;
import net.raphimc.viabedrock.api.model.NativeCookingQueryResult;
import net.raphimc.viabedrock.api.model.NativeCookingAction;
import net.raphimc.viabedrock.api.model.NativeCookingActionResult;
import net.raphimc.viabedrock.api.model.NativeCookingMessage;
import net.raphimc.viabedrock.api.model.NativeCookingProgress;
import net.raphimc.viabedrock.api.model.container.CookingRecipeCatalog;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.api.resourcepack.ui.CookingNavigation;
import net.raphimc.viabedrock.api.resourcepack.ui.CookingRecipeOrder;
import net.raphimc.viabedrock.api.resourcepack.ui.CookingUi;
import net.raphimc.viabedrock.api.resourcepack.ui.NativeRecipeSearch;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FurnaceOptions;
import net.raphimc.viabedrock.protocol.model.ItemCookingProperties;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.ViaBedrock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.function.Supplier;
import java.util.function.Consumer;
import net.raphimc.viabedrock.api.model.NativeCookingHoldAction;
import net.raphimc.viabedrock.api.model.NativeCookingHoldResult;

/** Publishes one exact menu's authoritative cooking state; progress does not replace item authority. */
public final class NativeCookingUiState extends StoredObject {

    private long sequence;
    private InventoryTracker inventoryOwner;
    private FurnaceContainer container;
    private long generation;
    private ContainerUi.Title title;
    private CookingRecipeCatalog catalog;
    private CookingUi ui;
    private FurnaceOptions options;
    private NativeCookingMessage message;
    private BedrockItem[] stationItems;
    private BedrockItem[] playerItems;
    private BedrockItem[] cursorItems;
    private long dataRevision;
    private boolean publishing;
    private boolean handlingAction;
    private NativeCookingAction gesture;
    private NativeCookingAction focus;
    private Set<String> gestureCommands = Set.of();
    private long lastRequestSequence;
    private CookingUi.Selection selection = new CookingUi.Selection("", -1);
    private CookingUi.Selection publishedSelection;
    private boolean actionsAdvertised;
    private boolean queriesAdvertised;
    private boolean searchDirty;
    private HeldQuantity heldQuantity;
    private boolean holdsAdvertised;
    private boolean sourcesAdvertised;
    private NativeCookingSourceAction sourceDrawing;
    private boolean bundlesAdvertised;
    private NativeBundleInputSession bundleInputs;
    private final Map<CookingUi.Family, String> queries = new EnumMap<>(CookingUi.Family.class);

    public NativeCookingUiState(final UserConnection user) {
        super(user);
    }

    public static boolean enabled(final UserConnection user) {
        final var channels = user.get(ChannelStorage.class);
        return channels != null && channels.hasChannel(NativeCookingMessage.CHANNEL) && channels.hasChannel(NativeCookingProgress.CHANNEL)
                && ResourcePackStorage.nativeUiContext(user, NativeCookingMessage.CHANNEL) != 0
                && user.getProtocolInfo().getClientState() == State.PLAY
                && user.get(GameSessionStorage.class).isInventoryServerAuthoritative();
    }

    /** The client receives results; the core receives actions on a separate channel. */
    public static boolean actionsEnabled(final UserConnection user) {
        return enabled(user) && user.get(ChannelStorage.class).hasChannel(NativeCookingActionResult.CHANNEL);
    }

    public static boolean queriesEnabled(final UserConnection user) {
        return actionsEnabled(user) && user.get(ChannelStorage.class).hasChannel(NativeCookingQueryResult.CHANNEL);
    }

    public static boolean holdsEnabled(final UserConnection user) {
        return actionsEnabled(user) && user.get(ChannelStorage.class).hasChannel(NativeCookingHoldResult.CHANNEL);
    }

    public static boolean sourcesEnabled(final UserConnection user) {
        return actionsEnabled(user) && user.get(ChannelStorage.class).hasChannel(NativeCookingSourceResult.CHANNEL)
                && user.get(ChannelStorage.class).hasChannel(Container.INCREMENTAL_DRAG_CHANNEL);
    }

    private void refreshSourceCapability() {
        final boolean available = sourcesEnabled(this.user());
        if (!available) {
            this.clearSourceDrawing();
        }
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.sourcesAdvertised = false;
            return;
        }
        if (available == this.sourcesAdvertised) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, available ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, NativeCookingSourceAction.CHANNEL.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
        this.sourcesAdvertised = available;
    }

    public static boolean bundlesEnabled(final UserConnection user) {
        return actionsEnabled(user) && user.get(ChannelStorage.class).hasChannel(NativeCookingBundleResult.CHANNEL);
    }

    private void refreshBundleCapability() {
        final boolean available = bundlesEnabled(this.user());
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.bundlesAdvertised = false;
            return;
        }
        if (available == this.bundlesAdvertised) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, available ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, NativeCookingBundleAction.CHANNEL.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
        this.bundlesAdvertised = available;
    }

    private void refreshHoldCapability() {
        final boolean available = holdsEnabled(this.user());
        if (!available) {
            this.cancelHeldQuantity();
        }
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.holdsAdvertised = false;
            return;
        }
        if (available == this.holdsAdvertised) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, available ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, NativeCookingHoldAction.CHANNEL.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
        this.holdsAdvertised = available;
    }

    private void refreshQueryCapability() {
        final boolean available = queriesEnabled(this.user());
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.queriesAdvertised = false;
            return;
        }
        if (available == this.queriesAdvertised) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, available ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, NativeCookingQuery.CHANNEL.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
        this.queriesAdvertised = available;
    }

    public void refreshActionCapability() {
        this.refreshSourceCapability();
        this.refreshBundleCapability();
        this.refreshQueryCapability();
        this.refreshHoldCapability();
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.actionsAdvertised = false;
            this.clearActions();
            return;
        }
        final boolean available = actionsEnabled(this.user());
        if (!available) {
            this.clearActions();
        }
        if (available == this.actionsAdvertised) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, available ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, NativeCookingAction.CHANNEL.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
        this.actionsAdvertised = available;
    }

    private void clearActions() {
        this.clearSourceDrawing();
        this.cancelHeldQuantity();
        this.gesture = null;
        this.focus = null;
        this.gestureCommands = Set.of();
        this.selection = new CookingUi.Selection("", -1);
    }

    public static void sendOpening(final UserConnection user, final ContainerUi.Title title) {
        final var state = user.get(NativeCookingUiState.class);
        if (state == null) {
            return;
        }
        state.refreshActionCapability();
        if (enabled(user)) {
            state.publish(() -> state.begin(title));
        }
    }

    public static void sendUpdate(final UserConnection user) {
        final var state = user.get(NativeCookingUiState.class);
        if (state == null || state.container == null) {
            return;
        }
        if (enabled(user)) {
            state.publish(state::update);
        } else {
            state.refreshActionCapability();
            state.clear();
        }
    }

    /** Flush the genuine Java update before publishing the state derived from it. */
    public static void after(final PacketWrapper wrapper) {
        final var state = wrapper.user().get(NativeCookingUiState.class);
        if (state == null || state.container == null) {
            return;
        }
        if (!wrapper.isCancelled()) {
            wrapper.send(BedrockProtocol.class);
            wrapper.cancel();
        }
        sendUpdate(wrapper.user());
    }

    private void publish(final Supplier<Publication> update) {
        if (this.publishing || this.handlingAction) {
            return;
        }
        this.publishing = true;
        try {
            final var publication = update.get();
            if (publication == null) {
                return;
            }
            final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
            if (publication.message != null) {
                packet.write(Types.STRING, NativeCookingMessage.CHANNEL);
                packet.write(NativeCookingMessage.TYPE, publication.message);
            } else {
                packet.write(Types.STRING, NativeCookingProgress.CHANNEL);
                packet.write(NativeCookingProgress.TYPE, publication.progress);
            }
            packet.send(BedrockProtocol.class);
        } catch (final RuntimeException unsupported) {
            this.clear();
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unable to publish native cooking presentation", unsupported);
        } finally {
            this.publishing = false;
        }
    }

    /** Begin only for the currently opened menu, then wait for its first authoritative contents. */
    public Publication begin(final ContainerUi.Title title) {
        this.clear();
        final var inventory = this.user().get(InventoryTracker.class);
        if (!(inventory.getCurrentContainer() instanceof FurnaceContainer cooking)
                || inventory.getPendingCloseContainer() != null || this.sequence == Long.MAX_VALUE) {
            return null;
        }
        this.sequence++;
        this.inventoryOwner = inventory;
        this.container = cooking;
        this.generation = inventory.currentContainerGeneration();
        this.title = Objects.requireNonNull(title);
        return this.update();
    }

    public Publication update() {
        this.flushHeldQuantity();
        if (!this.ownsMenu()) {
            this.clear();
            return null;
        }
        if (this.container.serverRevision() == 0) {
            return null;
        }
        if (this.message == null || !this.currentAuthority()) {
            if (this.message != null && this.message.updateSequence() == Long.MAX_VALUE) {
                this.clear();
                return null;
            }
            return new Publication(this.snapshot(), null);
        }
        if (this.dataRevision != this.container.serverDataRevision()) {
            this.dataRevision = this.container.serverDataRevision();
            return new Publication(null, new NativeCookingProgress(this.message.menuId(), this.message.sequence(),
                    this.message.updateSequence(), this.dataRevision, CookingUi.Progress.fromProperties(this.container.getData())));
        }
        return null;
    }

    public boolean current(final NativeCookingControl control) {
        return this.message != null && this.currentAuthority()
                && NativeCookingControl.forMessage(this.message, control.mode()).equals(control);
    }

    public boolean current(final NativeCookingAction action) {
        return this.current(new NativeCookingControl(action.menuId(), action.sequence(), action.updateSequence(),
                action.menuRevision(), action.inventoryRevision(), action.cursorRevision(), NativeCookingControl.Mode.ACTIVATE));
    }

    /** Bind the first transfer to the shown frame; later drawing visits retain its native budget. */
    public boolean handleSourceAction(final NativeCookingSourceAction action) {
        if (this.handlingAction || this.publishing || !sourcesEnabled(this.user())
                || !this.ownsMenu() || action.requestSequence() <= this.lastRequestSequence) {
            return false;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        if (action.kind() == NativeCookingSourceAction.Kind.RETIRE) {
            if (!action.continues(this.sourceDrawing)) {
                return false;
            }
            this.sourceDrawing = null;
            this.lastRequestSequence = action.requestSequence();
            if (!this.container.hasSelectedSourceDrag()) {
                return true;
            }
            if (requests.hasPending()) {
                return requests.queueClick(this.container, 0, (short) -999, (byte) 2, ContainerInput.QUICK_CRAFT);
            }
            return this.container.handleClick(0, (short) -999, (byte) 2, ContainerInput.QUICK_CRAFT);
        }
        if (!this.current(action.source()) || this.gesture != null || this.focus != null || this.heldQuantity != null) {
            return false;
        }
        if (!requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return false;
        }
        this.handlingAction = true;
        this.lastRequestSequence = action.requestSequence();
        final var owner = this.container;
        final long generation = this.generation;
        final long sequence = this.sequence;
        try {
            final boolean accepted;
            if (action.kind() == NativeCookingSourceAction.Kind.TAP) {
                accepted = owner.handleNativeSourceTap(0, (short) action.sourceSlot(), (short) action.destinationSlot(), action.quantity());
            } else if (owner.beginNativeSourceDrag((short) action.sourceSlot(), action.quantity())) {
                this.sourceDrawing = action;
                accepted = owner.handleClick(0, (short) action.destinationSlot(), (byte) 1, ContainerInput.QUICK_CRAFT);
                if (!accepted) {
                    this.clearSourceDrawing();
                }
            } else {
                accepted = false;
            }
            return accepted && this.ownsMenu() && this.container == owner && this.generation == generation && this.sequence == sequence;
        } finally {
            this.handlingAction = false;
        }
    }

    private void clearSourceDrawing() {
        final boolean active = this.sourceDrawing != null;
        this.sourceDrawing = null;
        if (active && this.ownsMenu() && this.container.hasSelectedSourceDrag()) {
            this.container.cancelQuickCraft();
        }
    }

    /** Keep completion ordered behind the return request, using the server's renewed stack identity. */
    public void handleHoldAction(final NativeCookingHoldAction action, final Consumer<NativeCookingHoldResult> reply) {
        Objects.requireNonNull(reply);
        if (this.handlingAction || this.publishing || !holdsEnabled(this.user()) || !this.ownsMenu()
                || action.requestSequence() <= this.lastRequestSequence) {
            reply.accept(new NativeCookingHoldResult(action, false));
            return;
        }
        if (action.phase() != NativeCookingHoldAction.Phase.START) {
            final var held = this.heldQuantity;
            if (held == null || !action.continues(held.start)
                    || action.quantity() > held.sourceBefore.amount() + held.cursorBefore.amount()
                    || action.phase() == NativeCookingHoldAction.Phase.COMPLETE && held.completion() != null) {
                reply.accept(new NativeCookingHoldResult(action, false));
                return;
            }
            this.lastRequestSequence = action.requestSequence();
            if (action.phase() == NativeCookingHoldAction.Phase.RETIRE) {
                this.cancelHeldQuantity();
                reply.accept(new NativeCookingHoldResult(action, true));
                return;
            }
            held.queueCompletion(action, reply);
            this.flushHeldQuantity();
            return;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        if (this.heldQuantity != null || this.gesture != null || this.focus != null
                || !this.current(action.source()) || requests.isPredictingClick()) {
            reply.accept(new NativeCookingHoldResult(action, false));
            return;
        }
        final var source = this.container.getItemInJavaSlot((short) action.slot());
        final var cursor = this.inventoryOwner.getHudContainer().getItem(0);
        if (source == null || cursor.isEmpty()) {
            reply.accept(new NativeCookingHoldResult(action, false));
            return;
        }
        this.heldQuantity = new HeldQuantity(action, source, cursor, reply);
        this.lastRequestSequence = action.requestSequence();
        this.flushHeldQuantity();
    }

    private void flushHeldQuantity() {
        final var held = this.heldQuantity;
        if (held == null || this.handlingAction) {
            return;
        }
        if (!holdsEnabled(this.user()) || !this.ownsMenu()
                || this.sequence != held.start.source().sequence()
                || Byte.toUnsignedInt(this.container.javaContainerId()) != held.start.source().menuId()) {
            this.cancelHeldQuantity();
            return;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        if (!requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return;
        }
        if (held.item == null) {
            final var source = this.container.getItemInJavaSlot((short) held.start.slot());
            final var cursor = this.inventoryOwner.getHudContainer().getItem(0);
            if (!this.matchesHeldItem(source, held.sourceBefore) || !this.matchesHeldItem(cursor, held.cursorBefore)) {
                this.cancelHeldQuantity();
                return;
            }
            this.handlingAction = true;
            final boolean accepted;
            try {
                accepted = this.container.handleNativeCursorReturn(0, (short) held.start.slot());
            } finally {
                this.handlingAction = false;
            }
            if (!accepted) {
                this.cancelHeldQuantity();
                return;
            }
            if (this.heldQuantity != held) {
                return;
            }
            held.item = this.container.getItemInJavaSlot((short) held.start.slot());
            final var startReply = held.startReply;
            held.startReply = null;
            startReply.accept(new NativeCookingHoldResult(held.start, true));
            return;
        }
        if (held.completion() == null) {
            return;
        }
        final var item = this.container.getItemInJavaSlot((short) held.start.slot());
        final var cursor = this.inventoryOwner.getHudContainer().getItem(0);
        this.heldQuantity = null;
        boolean accepted = false;
        if (item != null && !item.isEmpty() && item.amount() == held.item.amount()
                && this.user().get(ItemRewriter.class).canMerge(item, held.item) && cursor.isEmpty()) {
            this.handlingAction = true;
            try {
                accepted = this.container.handleNativeQuantityPickup(0, (short) held.start.slot(), held.completion().quantity());
            } finally {
                this.handlingAction = false;
            }
        }
        held.reply(accepted);
    }

    private void cancelHeldQuantity() {
        final var held = this.heldQuantity;
        this.heldQuantity = null;
        if (held == null) {
            return;
        }
        if (held.startReply != null) {
            held.startReply.accept(new NativeCookingHoldResult(held.start, false));
        }
        held.reply(false);
    }

    private boolean matchesHeldItem(final BedrockItem current, final BedrockItem expected) {
        return current != null && (current.isEmpty() ? expected.isEmpty()
                : !expected.isEmpty() && current.amount() == expected.amount()
                    && this.user().get(ItemRewriter.class).canMerge(current, expected));
    }

    /** Admit one exact authored cell. Follow-up phases retire the original gesture without transferring again. */
    public boolean handleAction(final NativeCookingAction action) {
        if (this.handlingAction || this.publishing) {
            return false;
        }
        this.handlingAction = true;
        try {
            return this.applyAction(action);
        } finally {
            this.handlingAction = false;
        }
    }

    public NativeBundleActionSession.Outcome handleBundleAction(final NativeCookingBundleAction action) {
        if (this.handlingAction || this.publishing || !bundlesEnabled(this.user())
                || !this.current(action.source()) || action.requestSequence() <= this.lastRequestSequence
                || this.gesture != null || this.focus != null || this.heldQuantity != null) {
            return null;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        if (!requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return null;
        }
        this.handlingAction = true;
        this.lastRequestSequence = action.requestSequence();
        try {
            final var outcome = this.bundleInputs == null ? null : this.bundleInputs.execute(action);
            if (outcome != null) {
                final var inventory = this.user().get(InventoryTracker.class);
                PacketFactory.sendJavaContainerSetContent(this.user(), this.container);
                PacketFactory.sendJavaContainerSetContent(this.user(), inventory.getInventoryContainer());
            }
            return outcome;
        } finally {
            this.handlingAction = false;
        }
    }

    /** Search and recipe commands share one ordered input stream for this opening. */
    public boolean handleQuery(final NativeCookingQuery query) {
        if (this.handlingAction || this.publishing || !queriesEnabled(this.user())
                || !this.current(query.source()) || query.requestSequence() <= this.lastRequestSequence
                || this.gesture != null || this.focus != null || this.heldQuantity != null) {
            return false;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        if (!requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return false;
        }
        this.queries.put(this.family(), query.text());
        this.searchDirty = true;
        this.clearActions();
        this.lastRequestSequence = query.requestSequence();
        return true;
    }

    private boolean applyAction(final NativeCookingAction action) {
        if (this.heldQuantity != null || !this.user().get(GameSessionStorage.class).isInventoryServerAuthoritative()
                || !this.ownsMenu() || action.requestSequence() <= this.lastRequestSequence) {
            return false;
        }
        if (action.eventPhase() == 2 && this.focus != null && action.mode() == NativeCookingAction.Mode.PRIMARY) {
            if (!sameGesture(this.focus, action)) {
                return false;
            }
            this.focus = null;
            this.lastRequestSequence = action.requestSequence();
            return true;
        }
        if (action.eventPhase() != 0 && this.gesture != null && sameGesture(this.gesture, action)
                && this.gestureCommands.contains(action.mode().button())) {
            this.lastRequestSequence = action.requestSequence();
            if (action.eventPhase() == 2 && action.mode() != NativeCookingAction.Mode.TERTIARY) {
                this.gesture = null;
                this.gestureCommands = Set.of();
                this.selection = new CookingUi.Selection("", -1);
            }
            return true;
        }
        if (!this.current(action)) {
            return false;
        }
        final var view = this.message.view();
        final var scope = CookingUi.actionScope(this.ui.resolve(view), view.book());
        if (!scope.actions().getOrDefault(action.recipeId(), Set.of()).contains(action.mode().button())) {
            return false;
        }
        final var requests = this.user().get(InventoryRequestTracker.class);
        if (!requests.canStartRecipePlacement() || requests.isPredictingClick()) {
            return false;
        }
        if (action.mode() != NativeCookingAction.Mode.PRIMARY || action.eventPhase() != 0) {
            // The mode-two focus entry precedes selection and does not transfer the carried Item.
            if (this.gesture == null && this.focus == null && action.mode() == NativeCookingAction.Mode.PRIMARY
                    && action.controllerInputMode() == 2 && action.eventPhase() == 1) {
                this.focus = action;
            }
            this.lastRequestSequence = action.requestSequence();
            return true;
        }
        if (this.focus == null && !this.user().get(InventoryTracker.class).getHudContainer().getItem(0).isEmpty()) {
            return false;
        }
        final var expectedContainer = this.container;
        final long expectedGeneration = this.generation;
        final long expectedSequence = this.sequence;
        if (this.gesture != null || !this.container.handleNativeRecipeSelection(this.catalog, this.catalog.recipe(action.recipeId()), this.focus != null)) {
            return false;
        }
        if (!this.ownsMenu() || this.container != expectedContainer || this.generation != expectedGeneration
                || this.sequence != expectedSequence) {
            return false;
        }
        final List<CookingUi.Recipe> visible = view.book().recipes().stream()
                .filter(recipe -> view.book().visibleRecipes().contains(recipe.id())).toList();
        for (int index = 0; index < visible.size(); index++) {
            if (visible.get(index).id() == action.recipeId()) {
                this.selection = new CookingUi.Selection("recipe_book", index);
                break;
            }
        }
        this.focus = null;
        this.gesture = action;
        this.gestureCommands = scope.actions().get(action.recipeId());
        this.lastRequestSequence = action.requestSequence();
        return true;
    }

    private static boolean sameGesture(final NativeCookingAction original, final NativeCookingAction action) {
        return original.menuId() == action.menuId() && original.sequence() == action.sequence()
                && original.updateSequence() == action.updateSequence() && original.menuRevision() == action.menuRevision()
                && original.inventoryRevision() == action.inventoryRevision() && original.cursorRevision() == action.cursorRevision()
                && original.recipeId() == action.recipeId() && original.controllerInputMode() == action.controllerInputMode();
    }

    private boolean ownsMenu() {
        final var inventory = this.user().get(InventoryTracker.class);
        return this.container != null && inventory == this.inventoryOwner && inventory.getCurrentContainer() == this.container
                && inventory.currentContainerGeneration() == this.generation && inventory.getPendingCloseContainer() == null;
    }

    private boolean currentAuthority() {
        if (!this.ownsMenu() || this.catalog == null || !this.catalog.current(this.user().get(CraftingDataTracker.class))) {
            return false;
        }
        final var inventory = this.user().get(InventoryTracker.class);
        return !this.searchDirty && (this.bundleInputs == null || this.bundleInputs.current())
                && this.container.serverRevision() == this.message.menuRevision()
                && inventory.getInventoryContainer().serverRevision() == this.message.inventoryRevision()
                && inventory.getHudContainer().serverRevision() == this.message.cursorRevision()
                && Arrays.equals(this.stationItems, this.container.getItems())
                && Arrays.equals(this.playerItems, inventory.getInventoryContainer().getItems())
                && Arrays.equals(this.cursorItems, inventory.getHudContainer().getItems())
                && Objects.equals(this.message.view().book().searchText(), this.queries.getOrDefault(this.family(), ""))
                && Objects.equals(this.publishedSelection, this.selection)
                && Objects.equals(this.options, this.preferences())
                && this.ui == this.user().get(ResourcePackStorage.class).getCookingUi();
    }

    private NativeCookingMessage snapshot() {
        final var expectedContainer = this.container;
        final long expectedGeneration = this.generation;
        final long expectedSequence = this.sequence;
        final var inventory = this.user().get(InventoryTracker.class);
        final var items = this.user().get(ItemRewriter.class);
        final var catalog = this.container.recipeCatalog();
        final var ui = this.user().get(ResourcePackStorage.class).getCookingUi();
        final var options = this.preferences();
        final String query = this.queries.getOrDefault(this.family(), "");
        final var search = new NativeRecipeSearch(query, NativeRecipeSearch.Mode.COOKING);
        final var selectionBefore = this.selection;
        final var gesture = this.gesture;
        final BedrockItem[] stationItems = copy(this.container.getItems());
        final BedrockItem[] playerItems = copy(inventory.getInventoryContainer().getItems());
        final BedrockItem[] cursorItems = copy(inventory.getHudContainer().getItems());
        final long menuRevision = this.container.serverRevision();
        final long inventoryRevision = inventory.getInventoryContainer().serverRevision();
        final long cursorRevision = inventory.getHudContainer().serverRevision();
        final boolean filtering = options != null && options.filtering();
        final List<CookingUi.Recipe> recipes = new ArrayList<>();
        final Map<Integer, Item> previews = new HashMap<>();
        final Map<Integer, ItemCookingProperties.Category> categories = new HashMap<>();
        final Map<Integer, BedrockItem> outputs = new HashMap<>();
        for (final var entry : catalog.entries()) {
            final var recipe = entry.data().recipe();
            final BedrockItem output = ((ShapelessRecipe) recipe).getResults().getFirst();
            final String identifier = items.getItemRegistry().definition(output).identifier();
            final int evaluation = this.container.recipeAvailability(catalog, entry.data(), filtering, true);
            recipes.add(new CookingUi.Recipe(entry.id(), recipe.getUniqueId(), recipe.getPriority(), entry.unlocked(),
                    identifier.substring(identifier.indexOf(':') + 1), evaluation,
                    Map.of("#container_item_background", new JsonPrimitive(evaluation))));
            previews.put(entry.id(), items.javaItem(output.copy()));
            categories.put(entry.id(), items.cookingProperties(output).category());
            outputs.put(entry.id(), output);
        }
        final var ordered = CookingRecipeOrder.bookOrder(recipes, CookingUi.Recipe::uniqueId, CookingUi.Recipe::unlocked,
                CookingUi.Recipe::outputName, CookingUi.Recipe::priority);
        final int food = count(ordered, categories, ItemCookingProperties.Category.FOOD);
        final int ordinary = count(ordered, categories, ItemCookingProperties.Category.ITEMS);
        final int blocks = count(ordered, categories, ItemCookingProperties.Category.BLOCKS);
        final CookingUi.Family family = this.family();
        int tab = options == null ? 0 : options.leftTab();
        if (tab == 0) {
            tab = family == CookingUi.Family.FURNACE ? CookingNavigation.tabs(false, food, ordinary, blocks).getFirst() : 4;
        }
        final Set<Integer> visible = new HashSet<>();
        for (final var recipe : ordered) {
            if (tab == 4 ? search.matches(
                    () -> items.itemPrimaryName(outputs.get(recipe.id())).getBytes(StandardCharsets.UTF_8),
                    () -> items.itemSecondaryDescription(outputs.get(recipe.id())).getBytes(StandardCharsets.UTF_8))
                    : tab >= 1 && tab <= 3 && categoryTab(categories.get(recipe.id())) == tab) {
                visible.add(recipe.id());
            }
        }
        final List<CookingUi.Recipe> displayed = CookingRecipeOrder.visibleOrder(ordered, CookingUi.Recipe::evaluation, filtering)
                .stream().filter(recipe -> visible.contains(recipe.id())).toList();
        CookingUi.Selection selection = new CookingUi.Selection("", -1);
        if (gesture != null) {
            for (int index = 0; index < displayed.size(); index++) {
                if (displayed.get(index).id() == gesture.recipeId()) {
                    selection = new CookingUi.Selection("recipe_book", index);
                    break;
                }
            }
        }
        final var book = new CookingUi.Book(options == null ? 2 : options.layout(), false, tab, filtering,
                food, ordinary, blocks, CookingNavigation.tabLabel(tab, family, filtering), query, selection, recipes, visible);
        final List<ContainerUi.Slot> slots = new ArrayList<>(39);
        for (int slot = 0; slot < 3; slot++) {
            slots.add(new ContainerUi.Slot(slot, count(stationItems[slot], false)));
        }
        for (int slot = 0; slot < 36; slot++) {
            slots.add(new ContainerUi.Slot(slot + 3, count(playerItems[slot < 27 ? slot + 9 : slot - 27], false)));
        }
        final var view = new CookingUi.MenuView(Byte.toUnsignedInt(this.container.javaContainerId()), family, this.title, slots,
                count(cursorItems[0], true), CookingUi.Progress.fromProperties(this.container.getData()), book);
        final var next = NativeCookingMessage.create(this.user().get(ResourcePackStorage.class).getUiContextGeneration(), ui, view, expectedSequence,
                this.message == null ? 1 : this.message.updateSequence() + 1, menuRevision, inventoryRevision, cursorRevision, previews);
        if (this.container != expectedContainer || this.generation != expectedGeneration || this.sequence != expectedSequence
                || !this.ownsMenu() || !catalog.current(this.user().get(CraftingDataTracker.class))
                || menuRevision != this.container.serverRevision() || inventoryRevision != inventory.getInventoryContainer().serverRevision()
                || cursorRevision != inventory.getHudContainer().serverRevision()
                || !Arrays.equals(stationItems, this.container.getItems()) || !Arrays.equals(playerItems, inventory.getInventoryContainer().getItems())
                || !Arrays.equals(cursorItems, inventory.getHudContainer().getItems()) || !Objects.equals(options, this.preferences())
                || !query.equals(this.queries.getOrDefault(this.family(), ""))
                || gesture != this.gesture || !selectionBefore.equals(this.selection)
                || ui != this.user().get(ResourcePackStorage.class).getCookingUi()) {
            throw new IllegalStateException("Cooking authority changed during item conversion");
        }
        this.stationItems = stationItems;
        this.catalog = catalog;
        this.ui = ui;
        this.options = options;
        this.selection = selection;
        this.publishedSelection = selection;
        this.playerItems = playerItems;
        this.cursorItems = cursorItems;
        this.dataRevision = this.container.serverDataRevision();
        this.message = next;
        this.bundleInputs = NativeBundleInputSession.capture(this.user(), next);
        this.searchDirty = false;
        return next;
    }

    private FurnaceOptions preferences() {
        return this.user().get(InventoryOptionsStorage.class).options(switch (this.family()) {
            case FURNACE -> 1;
            case BLAST_FURNACE -> 2;
            case SMOKER -> 3;
        });
    }

    private CookingUi.Family family() {
        return switch (this.container.type()) {
            case FURNACE -> CookingUi.Family.FURNACE;
            case BLAST_FURNACE -> CookingUi.Family.BLAST_FURNACE;
            case SMOKER -> CookingUi.Family.SMOKER;
            default -> throw new IllegalStateException("Not a cooking menu");
        };
    }

    private static BedrockItem[] copy(final BedrockItem[] items) {
        return Arrays.stream(items).map(BedrockItem::copy).toArray(BedrockItem[]::new);
    }

    private static int categoryTab(final ItemCookingProperties.Category category) {
        return switch (category) {
            case FOOD -> 1;
            case ITEMS -> 2;
            case BLOCKS -> 3;
        };
    }

    private static int count(final List<CookingUi.Recipe> recipes, final Map<Integer, ItemCookingProperties.Category> categories,
                             final ItemCookingProperties.Category category) {
        return (int) recipes.stream().filter(recipe -> categories.get(recipe.id()) == category).count();
    }

    private static Map<String, JsonElement> count(final BedrockItem item, final boolean cursor) {
        return Map.of(cursor ? "#inventory_selected_item_stack_count" : "#inventory_stack_count", new JsonPrimitive(item.amount()));
    }

    public void clear() {
        this.clearSourceDrawing();
        this.inventoryOwner = null;
        this.container = null;
        this.title = null;
        this.catalog = null;
        this.ui = null;
        this.options = null;
        this.message = null;
        this.bundleInputs = null;
        this.stationItems = null;
        this.playerItems = null;
        this.cursorItems = null;
        this.clearActions();
        this.lastRequestSequence = 0;
        this.publishedSelection = null;
        this.searchDirty = false;
    }

    public record Publication(NativeCookingMessage message, NativeCookingProgress progress) {

        public Publication {
            if ((message == null) == (progress == null)) {
                throw new IllegalArgumentException("Cooking publication requires exactly one update");
            }
        }
    }

    private static final class HeldQuantity {
        private final NativeCookingHoldAction start;
        private final BedrockItem sourceBefore;
        private final BedrockItem cursorBefore;
        private BedrockItem item;
        private Consumer<NativeCookingHoldResult> startReply;
        private NativeCookingHoldAction completion;
        private Consumer<NativeCookingHoldResult> reply;

        private NativeCookingHoldAction completion() {
            return this.completion;
        }

        private void queueCompletion(final NativeCookingHoldAction action, final Consumer<NativeCookingHoldResult> callback) {
            this.completion = action;
            this.reply = callback;
        }

        private void reply(final boolean accepted) {
            final var callback = this.reply;
            final var action = this.completion;
            this.reply = null;
            this.completion = null;
            if (callback != null) {
                callback.accept(new NativeCookingHoldResult(action, accepted));
            }
        }

        private HeldQuantity(final NativeCookingHoldAction start, final BedrockItem source, final BedrockItem cursor,
                             final Consumer<NativeCookingHoldResult> reply) {
            this.start = start;
            this.sourceBefore = source.copy();
            this.cursorBefore = cursor.copy();
            this.startReply = reply;
        }
    }

}
