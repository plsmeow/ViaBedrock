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
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import java.util.ArrayList;
import java.util.List;

public class AnvilContainer extends Container {

    private String renameText = "";

    public AnvilContainer(
            final UserConnection user, final byte containerId, final TextComponent title, final BlockPosition position) {
        super(user, containerId, ContainerType.ANVIL, title, position, 3, CustomBlockTags.ANVIL);
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return switch (slot) {
            case 1 -> new FullContainerName(ContainerEnumName.AnvilInputContainer, null);
            case 2 -> new FullContainerName(ContainerEnumName.AnvilMaterialContainer, null);
            case 50 -> new FullContainerName(ContainerEnumName.AnvilResultPreviewContainer, null);
            default ->
                    throw new IllegalArgumentException("Invalid slot for Anvil Container: " + slot);
        };
    }

    @Override
    public int javaSlot(final int slot) {
        return switch (slot) {
            case 1 -> 0;
            case 2 -> 1;
            case 50 -> 2;
            default -> super.javaSlot(slot);
        };
    }

    @Override
    public int bedrockSlot(final int slot) {
        return switch (slot) {
            case 0 -> 1;
            case 1 -> 2;
            case 2 -> 50;
            default -> super.bedrockSlot(slot);
        };
    }

    @Override
    protected int itemIndex(final int slot) {
        return switch (slot) {
            case 1 -> 0;
            case 2 -> 1;
            case 50 -> 2;
            default -> -1;
        };
    }

    @Override
    public boolean handleClick(
            final int revision,
            final short javaSlot,
            final byte button,
            final ContainerInput action) {
        if (javaSlot != 2) {
            return super.handleClick(revision, javaSlot, button, action);
        }
        if (action != ContainerInput.PICKUP || button != 0) {
            return false;
        }

        final InventoryTracker inventory = this.user.get(InventoryTracker.class);
        final BedrockItem input = this.getItem(1);
        final BedrockItem material = this.getItem(2);
        final BedrockItem result = this.getItem(50);
        if (input.isEmpty()
                || result.isEmpty()
                || !inventory.getHudContainer().getItem(0).isEmpty()) {
            return false;
        }
        if (input.netId() == null || (!material.isEmpty() && material.netId() == null)) {
            return false;
        }

        final InventoryRequestTracker requests = this.user.get(InventoryRequestTracker.class);
        final int requestId = requests.nextRequestId();
        final List<ItemStackRequestAction> actions = new ArrayList<>();
        actions.add(new ItemStackRequestAction.CraftRecipeOptionalAction(0, 0));
        if (!material.isEmpty()) {
            actions.add(
                    new ItemStackRequestAction.ConsumeAction(
                            1,
                            new ItemStackRequestSlotInfo(
                                    this.getFullContainerName(2), (byte) 2, material.netId())));
        }
        actions.add(
                new ItemStackRequestAction.ConsumeAction(
                        1,
                        new ItemStackRequestSlotInfo(
                                this.getFullContainerName(1), (byte) 1, input.netId())));
        actions.add(
                new ItemStackRequestAction.PlaceAction(
                        result.amount(),
                        new ItemStackRequestSlotInfo(
                                new FullContainerName(
                                        ContainerEnumName.CreatedOutputContainer, null),
                                (byte) 50,
                                requestId),
                        new ItemStackRequestSlotInfo(
                                inventory.getHudContainer().getFullContainerName(0), (byte) 0, 0)));

        final boolean rename = !this.renameText.isEmpty();
        final ItemStackRequestInfo request =
                new ItemStackRequestInfo(
                        requestId,
                        actions,
                        rename ? List.of(this.renameText) : List.of(),
                        rename
                                ? TextProcessingEventOrigin.AnvilText
                                : TextProcessingEventOrigin.unknown);
        requests.addRequest(
                new InventoryRequestStorage(
                        request,
                        revision,
                        inventory.getHudContainer().copy(),
                        List.of(this.copy())));
        this.setItem(1, this.itemAfterRemovingAmount(input, 1));
        if (!material.isEmpty()) {
            this.setItem(2, this.itemAfterRemovingAmount(material, 1));
        }
        inventory.getHudContainer().setItem(0, result.copy());
        PacketFactory.sendBedrockInventoryRequest(this.user, new ItemStackRequestInfo[] {request});
        return true;
    }

    public String getRenameText() {
        return this.renameText;
    }

    public void setRenameText(final String renameText) {
        this.renameText = renameText;
    }

}
