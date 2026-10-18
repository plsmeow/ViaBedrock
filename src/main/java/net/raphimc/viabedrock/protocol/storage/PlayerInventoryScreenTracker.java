/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenClose;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenRequest;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenReady;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InteractPacketPayload_Action;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

/** Binds uncorrelated Bedrock open answers to the latest opening and retains retired openings until their answers arrive. */
public final class PlayerInventoryScreenTracker extends StoredObject {

    private static final long OPEN_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(5);
    /**
     * Bedrock 1.26.60.5 keeps no pending inventory open. Its request (0x14657d810) sends OpenInventory and then
     * ignores the inventory key until 0xbebc200 ns have passed.
     */
    private static final long OPEN_REPEAT_NANOS = TimeUnit.MILLISECONDS.toNanos(200);
    /**
     * Matches the inventory recovery bound. Queued inventory work waits for an open in flight until then.
     * Native has no such queue, and a newer opening sends its own open without waiting for this bound.
     */
    private static final long UNANSWERED_OPEN_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(10);
    private final LongSupplier clock;
    private long latestOpening;
    private boolean requested;
    private long inFlight;
    private long requestedSince;
    private long inFlightSince;
    private long unansweredOpening;
    private long openSentAt;
    private boolean openSent;
    private long nativeOpening;
    private long nativeGeneration;
    private InventoryTracker nativeInventory;
    private boolean advertised;
    private boolean deferredAdvertised;
    private boolean deferred;
    private long readyOpening;

    public PlayerInventoryScreenTracker(final UserConnection user) {
        this(user, System::nanoTime);
    }

    /** Reads the native inventory key interval and open timeouts from a {@link System#nanoTime()} compatible clock. */
    public PlayerInventoryScreenTracker(final UserConnection user, final LongSupplier clock) {
        super(user);
        this.clock = clock;
    }

    public boolean enabled() {
        final var channels = this.user().get(ChannelStorage.class);
        return channels != null && channels.hasChannel(PlayerInventoryScreenClose.CHANNEL)
                && this.user().getProtocolInfo().getClientState() == State.PLAY;
    }

    public void refreshCapability() {
        if (this.user().getProtocolInfo().getClientState() != State.PLAY) {
            this.advertised = false;
            this.deferredAdvertised = false;
            this.retire();
            return;
        }
        final boolean enabled = this.enabled();
        if (enabled != this.advertised) {
            this.advertised = enabled;
            this.advertise(PlayerInventoryScreenRequest.CHANNEL, enabled);
        }
        final boolean deferred = this.deferredEnabled();
        if (deferred != this.deferredAdvertised) {
            this.deferredAdvertised = deferred;
            this.advertise(PlayerInventoryScreenRequest.DEFERRED_CHANNEL, deferred);
            if (!deferred && this.deferred) {
                this.retire();
            }
        }
        if (!enabled) {
            this.retire();
        }
    }

    public void request(final PlayerInventoryScreenRequest request) {
        this.request(request, false);
    }

    private void advertise(final String channel, final boolean enabled) {
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, enabled ? "minecraft:register" : "minecraft:unregister");
        packet.write(Types.REMAINING_BYTES, channel.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
    }

    public boolean deferredEnabled() {
        final var channels = this.user().get(ChannelStorage.class);
        return this.enabled() && channels.hasChannel(PlayerInventoryScreenReady.CHANNEL);
    }

    public void request(final PlayerInventoryScreenRequest request, final boolean deferred) {
        if (!this.enabled() || deferred && !this.deferredEnabled()) {
            return;
        }
        if (request.open()) {
            if (request.opening() <= this.latestOpening) {
                if (deferred && this.deferred && this.requested && request.opening() == this.latestOpening
                        && this.inFlight == this.latestOpening && this.acceptsInventoryKey()) {
                    this.sendOpen();
                }
                return;
            }
            if (this.requests().isWaitingForDragClose()) {
                this.latestOpening = request.opening();
                this.sendClose(this.latestOpening);
                return;
            }
            this.requests().clearQueuedScreenInteractions();
            this.latestOpening = request.opening();
            this.requested = true;
            this.deferred = deferred;
            if (this.inventory().getPendingCloseContainer() != null) {
                // Native ignores a new inventory key until the previous close is acknowledged.
                this.retire();
                return;
            }
            if (!(this.inventory().getCurrentContainer() instanceof InventoryContainer) && !this.acceptsInventoryKey()) {
                this.retire();
                return;
            }
            this.requestedSince = this.clock.getAsLong();
            final var presentation = this.user().get(NativePlayerRecipeState.class);
            if (presentation != null) {
                presentation.openPlayer(this.latestOpening);
            }
        } else {
            if (request.opening() != this.latestOpening || !this.requested) {
                return;
            }
            final var owner = this.acknowledgedContainer(request.opening());
            this.requested = false;
            this.closePresentation();
            if (!this.requests().deferDragClose(owner, this::service)) {
                this.requests().clearQueuedScreenInteractions();
            }
        }
        this.service();
    }

    /** Ordinary close-zero packets cannot identify which of two player openings they belong to. */
    public boolean ownsClose() {
        return this.requested || this.inFlight != 0 || this.nativeOpening != 0;
    }

    public boolean hasPendingOpen() {
        return this.inFlight != 0;
    }

    public boolean acceptsClicks() {
        return this.requested && (this.inFlight == this.latestOpening
                || this.acknowledgedContainer(this.latestOpening) != null);
    }

    /** Presentation reads do not imply permission to submit an item request. */
    public boolean ownsPresentation(final long opening) {
        final var inventory = this.inventory();
        return opening > 0 && this.requested && opening == this.latestOpening && this.enabled()
                && !inventory.isNonInventoryScreenOpen()
                && (inventory.getCurrentContainer() == null || inventory.getCurrentContainer() instanceof InventoryContainer);
    }

    public InventoryContainer acknowledgedContainer(final long opening) {
        final var inventory = this.inventory();
        return opening != 0 && this.nativeOpening == opening && this.nativeGeneration != 0
                && inventory == this.nativeInventory && inventory.currentContainerGeneration() == this.nativeGeneration
                && inventory.getCurrentContainer() instanceof InventoryContainer owner ? owner : null;
    }

    /** Called after the native container is installed, before any queued Java clicks are replayed. */
    public void opened() {
        // An answer that arrives after the open was given up still belongs to that old opening.
        final long opening = this.inFlight != 0 ? this.inFlight : this.unansweredOpening;
        if (opening == 0) {
            return;
        }
        this.inFlight = 0;
        this.unansweredOpening = 0;
        this.nativeOpening = opening;
        this.nativeInventory = this.inventory();
        this.nativeGeneration = this.nativeInventory.currentContainerGeneration();
        if (this.enabled() && this.requested && opening == this.latestOpening) {
            this.requests().keepPlayerInventoryOpen();
            this.ready();
            return;
        }
        // Old screen clicks were discarded when its request retired. Later global offhand
        // actions can still use this acknowledgment, then close the temporary inventory.
        this.requests().openPlayerInventoryTemporarily();
    }

    /** The next request starts only after the previous native close acknowledgment. */
    public void closed(final boolean serverInitiated) {
        final long opening = this.nativeOpening;
        this.nativeOpening = 0;
        this.nativeGeneration = 0;
        this.nativeInventory = null;
        if (serverInitiated && opening != 0 && opening == this.latestOpening) {
            this.retire();
        }
        this.service();
    }

    public void retire() {
        if (this.requested) {
            this.requested = false;
            this.closePresentation();
            if (this.enabled()) {
                this.sendClose(this.latestOpening);
            }
        }
        this.requests().clearQueuedScreenInteractions();
        this.service();
    }

    public void recovering() {
        this.retire();
        this.unansweredOpening = 0;
        this.nativeOpening = 0;
        this.nativeGeneration = 0;
        this.nativeInventory = null;
    }

    public void tick(final long now) {
        if (this.inFlight != 0 && now - this.inFlightSince >= UNANSWERED_OPEN_TIMEOUT_NANOS) {
            // The server ignored the open. Stop holding queued work, and close a late answer as temporary.
            this.unansweredOpening = this.inFlight;
            this.inFlight = 0;
        }
        if (this.requested && (this.nativeOpening != this.latestOpening || this.inventory().getCurrentContainer() == null)
                && now - this.requestedSince >= OPEN_TIMEOUT_NANOS) {
            // Keep inFlight until the bound above: an ordinary late acknowledgment must not open a new screen.
            this.retire();
        }
        this.service();
    }

    private void sendClose(final long opening) {
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, PlayerInventoryScreenClose.CHANNEL);
        packet.write(PlayerInventoryScreenClose.TYPE, new PlayerInventoryScreenClose(opening));
        packet.send(BedrockProtocol.class);
    }

    private void service() {
        if (this.requests().isWaitingForDragClose()) {
            return;
        }
        final var inventory = this.inventory();
        if (this.nativeOpening != 0 && inventory.getCurrentContainer() instanceof InventoryContainer
                && (!this.requested || this.nativeOpening != this.latestOpening)) {
            this.requests().openPlayerInventoryTemporarily();
            this.requests().closeTemporaryInventoryIfIdle();
            return;
        }
        if (!this.requested || this.inFlight == this.latestOpening || inventory.getPendingCloseContainer() != null) {
            return;
        }
        if (!this.enabled() || this.requests().isRecovering()) {
            this.retire();
            return;
        }
        if (inventory.isNonInventoryScreenOpen()
                || inventory.getCurrentContainer() != null && !(inventory.getCurrentContainer() instanceof InventoryContainer)) {
            this.retire();
            return;
        }
        this.requests().keepPlayerInventoryOpen();
        if (inventory.getCurrentContainer() instanceof InventoryContainer) {
            // A temporary offhand opening can become the actual installed player screen.
            this.nativeOpening = this.latestOpening;
            this.nativeInventory = inventory;
            this.nativeGeneration = inventory.currentContainerGeneration();
            this.ready();
            return;
        }
        // An earlier open that got no answer does not hold back a newer one. Whichever answer arrives first opens it.
        final boolean send = this.inFlight != 0 || this.requests().beginInventoryOpen();
        this.inFlight = this.latestOpening;
        this.inFlightSince = this.clock.getAsLong();
        if (!send) {
            return;
        }
        this.sendOpen();
    }

    private boolean acceptsInventoryKey() {
        return !this.openSent || this.clock.getAsLong() - this.openSentAt >= OPEN_REPEAT_NANOS;
    }

    private void sendOpen() {
        this.openSent = true;
        this.openSentAt = this.clock.getAsLong();
        final var packet = PacketWrapper.create(ServerboundBedrockPackets.INTERACT, this.user());
        packet.write(Types.UNSIGNED_BYTE, (short) InteractPacketPayload_Action.OpenInventory.getValue());
        packet.write(BedrockTypes.UNSIGNED_VAR_LONG, this.user().get(EntityTracker.class).getClientPlayer().runtimeId());
        packet.write(BedrockTypes.OPTIONAL_POSITION_3F, null);
        packet.sendToServer(BedrockProtocol.class);
    }

    /** Called after the native presentation for an opening is published or can no longer be published. */
    public void presentationSettled(final long opening) {
        if (this.requested && opening == this.latestOpening && this.nativeOpening == opening) {
            this.ready();
        }
    }

    private void ready() {
        if (!this.deferred || this.readyOpening == this.latestOpening || !this.deferredEnabled()) {
            return;
        }
        final var presentation = this.user().get(NativePlayerRecipeState.class);
        if (presentation != null && presentation.awaitsPublication(this.latestOpening)) {
            // Native presents the player screen only after its collections settle. Until the first publication
            // reaches the client, the deferred screen stays closed instead of showing the Java inventory first.
            return;
        }
        this.readyOpening = this.latestOpening;
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, PlayerInventoryScreenReady.CHANNEL);
        packet.write(PlayerInventoryScreenReady.TYPE, new PlayerInventoryScreenReady(this.latestOpening));
        packet.send(BedrockProtocol.class);
    }

    private void closePresentation() {
        final var presentation = this.user().get(NativePlayerRecipeState.class);
        if (presentation != null) {
            presentation.closePlayer(this.latestOpening);
        }
    }

    private InventoryTracker inventory() {
        return this.user().get(InventoryTracker.class);
    }

    private InventoryRequestTracker requests() {
        return this.user().get(InventoryRequestTracker.class);
    }

}
