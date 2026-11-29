/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.type.Types;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.PositionTrackingStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.List;

public final class PositionTrackingPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.POSITION_TRACKING_DB_SERVER_BROADCAST, null, wrapper -> {
            wrapper.cancel();
            final int action = wrapper.read(Types.UNSIGNED_BYTE); // action
            final int handle = wrapper.read(BedrockTypes.VAR_INT); // tracking id
            final Tag data = wrapper.read(BedrockTypes.NETWORK_TAG); // position tracking data
            if (wrapper.user().get(PositionTrackingStorage.class).handleBroadcast(action, handle,
                    data instanceof CompoundTag compound ? compound : null)) {
                refreshCompasses(wrapper.user(), handle);
            }
        });
    }

    /** Java items carry the resolved target, so menus that show the handle are sent again. */
    private static void refreshCompasses(final UserConnection user, final int handle) {
        final InventoryTracker inventory = user.get(InventoryTracker.class);
        final List<Container> playerContainers = List.of(inventory.getInventoryContainer(), inventory.getOffhandContainer(),
                inventory.getArmorContainer(), inventory.getHudContainer());
        if (playerContainers.stream().anyMatch(container -> contains(container, handle))) {
            PacketFactory.sendJavaContainerSetContent(user, inventory.getInventoryContainer());
        }
        final Container current = inventory.getCurrentContainer();
        if (current != null && !playerContainers.contains(current) && contains(current, handle)) {
            PacketFactory.sendJavaContainerSetContent(user, current);
        }
    }

    private static boolean contains(final Container container, final int handle) {
        for (BedrockItem item : container.getItems()) {
            final Integer itemHandle = PositionTrackingStorage.trackingHandle(item.tag());
            if (itemHandle != null && itemHandle == handle) {
                return true;
            }
        }
        return false;
    }

    private PositionTrackingPackets() {
    }

}
