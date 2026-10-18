/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 * Portions Copyright (C) 2026 Peaks2000 - https://github.com/Peaks2000/ViaBedrock
 *
 * The pending-close guard in setCurrentContainerClosed is adapted from Peaks2000's ViaBedrock fork:
 * https://github.com/Peaks2000/ViaBedrock/commit/481a1b66e7f6f87a03cd8924148d22ae8cd6979d
 * Modified by StackAnvil in 2026: reworded the explanatory comment.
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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.fastutil.ints.IntObjectPair;

import net.lenni0451.mcstructs_bedrock.forms.Form;
import net.lenni0451.mcstructs_bedrock.forms.types.ActionForm;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSection;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.ContainerOpenContext;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.entity.MerchantContainer;
import net.raphimc.viabedrock.api.model.container.InputContainer;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.model.container.player.ArmorContainer;
import net.raphimc.viabedrock.api.model.container.player.HudContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.container.player.OffhandContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ModalFormCancelReason;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomItemTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;

public class InventoryTracker extends StoredObject {

    private boolean cursorItemDrag;
    private final InventoryContainer inventoryContainer = new InventoryContainer(this.user());
    private final OffhandContainer offhandContainer = new OffhandContainer(this.user());
    private final ArmorContainer armorContainer = new ArmorContainer(this.user());
    private final HudContainer hudContainer = new HudContainer(this.user());
    private final Map<FullContainerName, BundleContainer> dynamicContainerRegistry =
            new HashMap<>();

    private int legacyRequestIdCounter = -2;
    private Container currentContainer = null;
    private Container pendingCloseContainer = null;
    private long lastContainerGeneration;
    private long currentContainerGeneration;
    private long pendingCloseContainerGeneration;
    private ContainerOpenContext currentContainerOpenContext;
    private ContainerOpenContext pendingCloseContainerOpenContext;
    private IntObjectPair<Form> currentForm = null;
    private List<Integer> currentFormTextLimits = List.of();

    public InventoryTracker(final UserConnection user) {
        super(user);
    }

    public int nextLegacyRequestId() {
        this.legacyRequestIdCounter = Math.min(this.legacyRequestIdCounter, -2) - 2;
        return this.legacyRequestIdCounter;
    }

    public Container getContainerClientbound(
            final byte containerId,
            final FullContainerName containerName,
            final BedrockItem storageItem) {
        if (containerId == this.inventoryContainer.containerId()) {
            return this.inventoryContainer;
        }
        if (containerId == this.offhandContainer.containerId()) {
            return this.offhandContainer;
        }
        if (containerId == this.armorContainer.containerId()) {
            return this.armorContainer;
        }
        if (containerId == this.hudContainer.containerId()) {
            return this.hudContainer;
        }
        if (containerId == ContainerID.CONTAINER_ID_REGISTRY.getValue()
                && containerName != null
                && containerName.name() == ContainerEnumName.DynamicContainer) {
            final String itemTag =
                    BedrockProtocol.MAPPINGS
                            .getBedrockCustomItemTags()
                            .get(
                                    this.user()
                                            .get(ItemRewriter.class)
                                            .itemIdentifier(storageItem));
            if (!storageItem.isEmpty() && CustomItemTags.BUNDLE.equals(itemTag)) {
                return this.dynamicContainerRegistry.computeIfAbsent(
                        containerName, cn -> new BundleContainer(this.user(), cn));
            } else {
                return null;
            }
        }
        if (this.currentContainer != null && containerId == this.currentContainer.containerId()) {
            return this.currentContainer;
        }
        return null;
    }

    public Container getContainerClientboundSlot(
            final byte containerId,
            final int slot,
            final FullContainerName containerName,
            final BedrockItem storageItem) {
        if (containerId == this.hudContainer.containerId()
                && this.currentContainer != null) {
            // Servers send player UI slots with the zero name and no dynamic id. That value carries no owner.
            final FullContainerName slotName =
                    FullContainerName.EMPTY.equals(containerName) ? null : containerName;
            if (slot == 50 && slotName == null) {
                return this.hudContainer;
            }
            final FullContainerName currentSlotName;
            try {
                currentSlotName = this.currentContainer.getFullContainerName(slot);
            } catch (final IllegalArgumentException exception) {
                return this.hudContainer;
            }
            if (currentSlotName.name() != ContainerEnumName.LevelEntityContainer
                    && currentSlotName.name() != ContainerEnumName.CreatedOutputContainer
                    && (slotName == null || currentSlotName.equals(slotName))
                    && this.currentContainer.javaSlot(slot) >= 0
                    && this.currentContainer.javaSlot(slot) < this.currentContainer.javaSize()) {
                return this.currentContainer;
            }
        }
        return this.getContainerClientbound(containerId, containerName, storageItem);
    }

    public Container getContainerServerbound(final byte containerId) {
        if (this.currentContainer != null
                && containerId == this.currentContainer.javaContainerId()) {
            return this.currentContainer;
        }
        return null;
    }

    public Container getContainerFromName(final FullContainerName name, final int slot) {
        if (name == null) {
            return null;
        }
        return switch (name.name()) {
            case InventoryContainer, HotbarContainer, CombinedHotbarAndInventoryContainer ->
                this.inventoryContainer;
            case ArmorContainer -> this.armorContainer;
            case OffhandContainer -> this.offhandContainer;
            case CursorContainer -> this.hudContainer;
            case CraftingInputContainer, CreatedOutputContainer, CraftingOutputPreviewContainer ->
                this.currentContainer != null
                                && this.currentContainer.ownsBedrockSlot(name, slot)
                        ? this.currentContainer
                        : this.hudContainer.ownsBedrockSlot(name, slot) ? this.hudContainer : null;
            case DynamicContainer -> this.dynamicContainerRegistry.get(name);
            default ->
                this.currentContainer != null
                                    && this.currentContainer.ownsBedrockSlot(name, slot)
                            ? this.currentContainer
                            : null;
        };
    }

    public BundleContainer getDynamicContainer(final FullContainerName containerName) {
        return this.dynamicContainerRegistry.get(containerName);
    }

    public void removeDynamicContainer(final FullContainerName containerName) {
        this.dynamicContainerRegistry.remove(containerName);
    }

    /** Close only the current menu whose actor owner was removed, retaining its ordinary close acknowledgment. */
    public void actorRemoved(final long actorUniqueId) {
        final Container owner = this.currentContainer;
        final ContainerOpenContext context = this.currentContainerOpenContext;
        if (owner == null || context == null || context.actorUniqueId() == -1 || context.actorUniqueId() != actorUniqueId) {
            return;
        }
        PacketFactory.sendJavaContainerClose(this.user(), Byte.toUnsignedInt(owner.javaContainerId()));
        InventoryPackets.handleContainerClose(this.user(), owner);
    }

    public void markPendingClose(final Container container) {
        if (this.pendingCloseContainer != null) {
            throw new IllegalStateException("There is already another container pending close");
        }
        this.clearQueuedScreenInteractions();
        if (this.currentContainer == container) {
            this.pendingCloseContainerGeneration = this.currentContainerGeneration;
            this.pendingCloseContainerOpenContext = this.currentContainerOpenContext;
            this.clearNativeContainerActions();
            this.currentContainer = null;
            this.currentContainerGeneration = 0;
            this.currentContainerOpenContext = null;
        }
        this.pendingCloseContainer = container;
        this.updateInventoryOptions();
    }

    public void setCurrentContainerClosed(final boolean serverInitiated) {
        this.clearQueuedScreenInteractions();
        // A dimension change can close a container whose Java close is still pending. That close already reached Bedrock.
        if (serverInitiated && this.currentContainer != null) {
            PacketFactory.sendBedrockContainerClose(
                    this.user(), this.currentContainer.containerId(), ContainerType.NONE);
        }
        this.clearNativeContainerActions();
        this.currentContainer = null;
        this.pendingCloseContainer = null;
        this.currentContainerGeneration = 0;
        this.pendingCloseContainerGeneration = 0;
        this.currentContainerOpenContext = null;
        this.pendingCloseContainerOpenContext = null;
        this.updateInventoryOptions();
        final InventoryRequestTracker requests = this.user().get(InventoryRequestTracker.class);
        if (requests != null) {
            requests.drainQueuedInteractions();
        }
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        if (screens != null) {
            screens.closed(serverInitiated);
        }
    }

    public void closeScreenForInventoryRecovery() {
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        if (screens != null) {
            screens.recovering();
        }
        this.clearQueuedInteractions();
        if (this.currentContainer != null) {
            if (this.currentContainer.type() != ContainerType.INVENTORY) {
                PacketFactory.sendJavaContainerClose(
                        this.user(), this.currentContainer.javaContainerId());
            }
            PacketFactory.sendBedrockContainerClose(
                    this.user(), this.currentContainer.containerId(), ContainerType.NONE);
        }
        this.clearNativeContainerActions();
        this.currentContainer = null;
        this.pendingCloseContainer = null;
        this.currentContainerGeneration = 0;
        this.pendingCloseContainerGeneration = 0;
        this.currentContainerOpenContext = null;
        this.pendingCloseContainerOpenContext = null;
        this.updateInventoryOptions();
    }

    public void setCursorItemDrag(final boolean dragging) {
        if (this.cursorItemDrag == dragging) {
            return;
        }
        PacketFactory.sendBedrockCursorItemDrag(this.user(), dragging);
        this.cursorItemDrag = dragging;
    }

    public void cancelQuickCraft() {
        this.inventoryContainer.cancelQuickCraft();
        if (this.currentContainer != null && this.currentContainer != this.inventoryContainer) {
            this.currentContainer.cancelQuickCraft();
        }
    }

    private void clearQueuedScreenInteractions() {
        this.cancelQuickCraft();
        final InventoryRequestTracker requestTracker = this.user().get(InventoryRequestTracker.class);
        if (requestTracker != null) {
            requestTracker.clearQueuedScreenInteractions();
            requestTracker.keepPlayerInventoryOpen();
        }
    }

    private void clearQueuedInteractions() {
        final InventoryRequestTracker requestTracker = this.user().get(InventoryRequestTracker.class);
        if (requestTracker != null) {
            requestTracker.clearQueuedInteractions();
            requestTracker.keepPlayerInventoryOpen();
        }
    }

    public void closeTemporaryPlayerInventory() {
        if (!(this.currentContainer instanceof InventoryContainer)) {
            throw new IllegalStateException("A temporary player inventory is not open");
        }
        this.markPendingClose(this.currentContainer);
        PacketFactory.sendBedrockContainerClose(
                this.user(), this.pendingCloseContainer.containerId(), ContainerType.NONE);
    }

    /** A server form replaces the inventory screen before its close acknowledgement arrives. */
    public void closeContainerForForm() {
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        if (screens != null) {
            screens.retire();
        }
        if (this.currentContainer != null) {
            this.forceCloseCurrentContainer();
        }
    }

    public void closeCurrentForm() {
        if (this.currentForm == null) {
            throw new IllegalStateException("There is no form currently open");
        }
        final PacketWrapper modalFormResponse =
                PacketWrapper.create(ServerboundBedrockPackets.MODAL_FORM_RESPONSE, this.user());
        modalFormResponse.write(BedrockTypes.UNSIGNED_VAR_INT, this.currentForm.leftInt()); // id
        modalFormResponse.write(Types.BOOLEAN, false); // has response
        modalFormResponse.write(Types.BOOLEAN, true); // has cancel reason
        modalFormResponse.write(
                Types.BYTE, (byte) ModalFormCancelReason.UserClosed.getValue()); // cancel reason
        modalFormResponse.sendToServer(BedrockProtocol.class);
        this.currentForm = null;
    }

    public void tick() {
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        if (screens != null) {
            screens.tick(System.nanoTime());
        }
        this.user().get(InventoryRequestTracker.class).tick();
        final var playerRecipes = this.user().get(NativePlayerRecipeState.class);
        if (playerRecipes != null) {
            playerRecipes.tick();
        }
        if (this.currentContainer instanceof InputContainer temporary && temporary.isClosing()) {
            return;
        }
        if (this.currentContainer instanceof MerchantContainer merchant) {
            final EntityTracker entities = this.user().get(EntityTracker.class);
            final var actor = entities.getEntityByUid(merchant.traderId());
            if (actor == null || actor.position().distanceTo(entities.getClientPlayer().position()) > 6) {
                this.forceCloseCurrentContainer();
                return;
            }
            merchant.updateActorState(actor);
        }
        if (this.currentContainer != null && this.currentContainer.position() != null) {
            if (this.currentContainer.type() == ContainerType.INVENTORY) {
                return;
            }

            this.currentContainer.resolveBlockBinding();
            if (!this.currentContainer.isBlockBound()) {
                return;
            }

            final ChunkTracker chunkTracker = this.user().get(ChunkTracker.class);
            final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);
            final int blockState = chunkTracker.getBlockState(this.currentContainer.position());
            final String tag = blockStateRewriter.tag(blockState);
            final BedrockChunkSection section = chunkTracker.getChunkSection(this.currentContainer.position());
            if (section != null && !section.hasPendingBlockUpdates()
                    && !this.currentContainer.isValidBlockTag(tag)) {
                ViaBedrock.getPlatform()
                        .getLogger()
                        .log(
                                Level.INFO,
                                "Closing "
                                        + this.currentContainer.type()
                                        + " because block state is not valid for container type: "
                                        + blockState);
                this.forceCloseCurrentContainer();
                return;
            }

            final EntityTracker entityTracker = this.user().get(EntityTracker.class);
            final Position3f containerPosition =
                    new Position3f(
                            this.currentContainer.position().x() + 0.5F,
                            this.currentContainer.position().y() + 0.5F,
                            this.currentContainer.position().z() + 0.5F);
            final Position3f playerPosition = entityTracker.getClientPlayer().position();
            if (playerPosition.distanceTo(containerPosition) > 6) {
                ViaBedrock.getPlatform()
                        .getLogger()
                        .log(
                                Level.INFO,
                                "Closing "
                                        + this.currentContainer.type()
                                        + " because player is too far away ("
                                        + playerPosition.distanceTo(containerPosition)
                                        + " > 6)");
                this.forceCloseCurrentContainer();
            }
        }
    }

    public boolean isContainerOpen() {
        return this.currentContainer != null || this.pendingCloseContainer != null;
    }

    public boolean isNonInventoryScreenOpen() {
        final NpcDialogueStorage npcDialogue = this.user().get(NpcDialogueStorage.class);
        final DataDrivenUiStorage dataDrivenUi = this.user().get(DataDrivenUiStorage.class);
        return this.currentForm != null || npcDialogue != null && npcDialogue.current() != null
                || dataDrivenUi != null && dataDrivenUi.screen() != null;
    }

    public boolean isAnyScreenOpen() {
        return this.isContainerOpen() || this.isNonInventoryScreenOpen();
    }

    public InventoryContainer getInventoryContainer() {
        return this.inventoryContainer;
    }

    public OffhandContainer getOffhandContainer() {
        return this.offhandContainer;
    }

    public ArmorContainer getArmorContainer() {
        return this.armorContainer;
    }

    public HudContainer getHudContainer() {
        return this.hudContainer;
    }

    public Container getCurrentContainer() {
        return this.currentContainer;
    }

    /** Capture the native grid, hotbar, inventory and optional cursor collections in order. */
    public List<NativeRecipeCounter.Source> craftingSources(final Container owner, final boolean includeCursor) {
        if (owner == null || owner != this.currentContainer) {
            throw new IllegalStateException("Recipe sources require the current container owner");
        }
        final List<BedrockItem> grid = new ArrayList<>();
        if (owner instanceof CraftingTableContainer) {
            for (int slot = 32; slot <= 40; slot++) {
                grid.add(owner.getItem(slot));
            }
        } else if (owner instanceof InventoryContainer) {
            for (int slot = 28; slot <= 31; slot++) {
                grid.add(this.hudContainer.getItem(slot));
            }
        } else {
            throw new IllegalArgumentException("Container has no native crafting input collection");
        }
        return this.craftingSources(grid, includeCursor);
    }

    /** Read-only presentation data; item actions still require an acknowledged container owner. */
    public List<NativeRecipeCounter.Source> playerCraftingSources(final boolean includeCursor) {
        final List<BedrockItem> grid = new ArrayList<>();
        for (int slot = 28; slot <= 31; slot++) {
            grid.add(this.hudContainer.getItem(slot));
        }
        return this.craftingSources(grid, includeCursor);
    }

    private List<NativeRecipeCounter.Source> craftingSources(final List<BedrockItem> grid, final boolean includeCursor) {
        final List<BedrockItem> inventory = Arrays.asList(this.inventoryContainer.getItems());
        return List.of(
                new NativeRecipeCounter.Source(ContainerEnumName.CraftingInputContainer, grid),
                new NativeRecipeCounter.Source(ContainerEnumName.HotbarContainer, inventory.subList(0, 9)),
                new NativeRecipeCounter.Source(ContainerEnumName.InventoryContainer, inventory.subList(9, inventory.size())),
                new NativeRecipeCounter.Source(ContainerEnumName.CursorContainer,
                        includeCursor ? List.of(this.hudContainer.getItem(0)) : List.of()));
    }

    public void setCurrentContainer(final Container container) {
        this.setCurrentContainer(container, null);
    }

    public void setCurrentContainer(final Container container, final ContainerOpenContext openContext) {
        Objects.requireNonNull(container, "container");
        if (this.isContainerOpen()) {
            throw new IllegalStateException("There is already another container open");
        }
        final long generation = Math.incrementExact(this.lastContainerGeneration);
        this.clearNativeContainerActions();
        this.currentContainer = container;
        this.lastContainerGeneration = generation;
        this.currentContainerGeneration = generation;
        this.currentContainerOpenContext = openContext;
        this.updateInventoryOptions();
        final var playerRecipes = this.user() == null ? null : this.user().get(NativePlayerRecipeState.class);
        if (playerRecipes != null) {
            playerRecipes.containerOpened(container);
        }
    }

    private void updateInventoryOptions() {
        final var preferences = this.user() == null ? null : this.user().get(InventoryOptionsStorage.class);
        if (preferences != null && preferences.projectInventory(
                this.currentContainer != null && this.currentContainer.type() == ContainerType.WORKBENCH)) {
            preferences.sendJavaSettings(this.user());
        }
    }

    private void clearNativeContainerActions() {
        final var state = this.user() == null ? null : this.user().get(NativeContainerUiState.class);
        if (state != null) {
            state.clearActions();
        }
        final var cooking = this.user() == null ? null : this.user().get(NativeCookingUiState.class);
        if (cooking != null) {
            cooking.clear();
        }
    }

    public long currentContainerGeneration() {
        return this.currentContainerGeneration;
    }

    long latestContainerGeneration() {
        return this.lastContainerGeneration;
    }

    public ContainerOpenContext currentContainerOpenContext() {
        return this.currentContainerOpenContext;
    }

    /** Adds a later CONTAINER_OPEN to the same mount opened by UPDATE_EQUIP. */
    public void retainCurrentContainerOpenContext(final Container container, final ContainerOpenContext openContext) {
        if (container != this.currentContainer || container == null) {
            throw new IllegalStateException("Container opening no longer belongs to the current menu");
        }
        this.currentContainerOpenContext = Objects.requireNonNull(openContext, "openContext");
    }

    public long pendingCloseContainerGeneration() {
        return this.pendingCloseContainerGeneration;
    }

    public ContainerOpenContext pendingCloseContainerOpenContext() {
        return this.pendingCloseContainerOpenContext;
    }

    public Container getPendingCloseContainer() {
        return this.pendingCloseContainer;
    }

    public IntObjectPair<Form> getCurrentForm() {
        return this.currentForm;
    }

    public void setCurrentForm(final IntObjectPair<Form> currentForm) {
        this.currentForm = currentForm;
        this.currentFormTextLimits = List.of();
    }

    /** Length limits of the text values that the presented action form submits, in response order. */
    public List<Integer> getCurrentFormTextLimits() {
        return this.currentFormTextLimits;
    }

    public void setCurrentFormTextLimits(final List<Integer> limits) {
        if (this.currentForm == null || !limits.isEmpty() && !(this.currentForm.right() instanceof ActionForm)) {
            throw new IllegalStateException("Text values require a current action form");
        }
        this.currentFormTextLimits = List.copyOf(limits);
    }

    private void forceCloseCurrentContainer() {
        if (this.currentContainer instanceof InputContainer temporary) {
            PacketFactory.sendJavaContainerClose(this.user(), temporary.javaContainerId());
            temporary.beginClose();
            return;
        }
        this.markPendingClose(this.currentContainer);
        final var screens = this.user().get(PlayerInventoryScreenTracker.class);
        if (!(this.pendingCloseContainer instanceof InventoryContainer) || screens == null || !screens.ownsClose()) {
            PacketFactory.sendJavaContainerClose(
                    this.user(), this.pendingCloseContainer.javaContainerId());
        }
        PacketFactory.sendBedrockContainerClose(
                this.user(), this.pendingCloseContainer.containerId(), ContainerType.NONE);
    }

}
