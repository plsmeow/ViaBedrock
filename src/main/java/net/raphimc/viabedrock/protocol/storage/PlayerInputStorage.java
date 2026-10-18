/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.PlayerInput;
import net.raphimc.viabedrock.api.model.ItemUsePrediction;
import net.raphimc.viabedrock.api.model.PlayerBlockUse;
import net.raphimc.viabedrock.api.model.BlockUsePrediction;
import net.raphimc.viabedrock.api.model.PlayerPrediction;
import net.raphimc.viabedrock.api.model.VehiclePrediction;
import net.raphimc.viabedrock.api.model.VehiclePredictionContext;
import net.raphimc.viabedrock.api.model.PlayerInputPermissions;
import net.raphimc.viabedrock.api.model.PlayerMiningInput;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerAuthInputData;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Set;

public final class PlayerInputStorage extends StoredObject {

    private PlayerInputPermissions permissions = PlayerInputPermissions.NONE;
    private boolean joined;
    private boolean separateRawInput;
    private PlayerInput standardInput = PlayerInput.NONE;
    private PlayerInput rawInput = PlayerInput.NONE;
    private int pressed;
    private int released;
    private ItemUsePrediction itemUsePrediction;

    public PlayerInputStorage(final UserConnection user) {
        super(user);
    }

    public void recordItemUsePrediction(final ItemUsePrediction prediction) {
        this.itemUsePrediction = prediction;
    }

    public ItemUsePrediction takeItemUsePrediction(final int sequence) {
        final ItemUsePrediction prediction = this.itemUsePrediction;
        this.itemUsePrediction = null;
        return prediction != null && prediction.sequence() == sequence ? prediction : null;
    }

    public void clearItemUsePrediction() {
        this.itemUsePrediction = null;
    }

    public PlayerInputPermissions permissions() {
        return this.permissions;
    }

    public void setPermissions(final PlayerInputPermissions permissions) {
        this.permissions = permissions;
    }

    public PlayerInput rawInput() {
        return this.rawInput;
    }

    public void recordStandardInput(final PlayerInput input) {
        this.standardInput = input;
        if (!this.separateRawInput) {
            this.updateRawInput(input);
        }
    }

    public void recordRawInput(final PlayerInput input) {
        this.separateRawInput = true;
        this.updateRawInput(input);
    }

    public void withdrawRawInput() {
        if (this.separateRawInput) {
            this.separateRawInput = false;
            this.rawInput = this.standardInput;
            this.pressed = 0;
            this.released = 0;
        }
    }

    private void updateRawInput(final PlayerInput input) {
        this.pressed |= input.flags() & ~this.rawInput.flags();
        this.released |= this.rawInput.flags() & ~input.flags();
        this.rawInput = input;
    }

    public Set<PlayerAuthInputData> takeButtonEvents() {
        final Set<PlayerAuthInputData> events = EnumSet.noneOf(PlayerAuthInputData.class);
        if (this.rawInput.jumping()) {
            events.add(PlayerAuthInputData.JumpCurrentRaw);
        }
        if (this.rawInput.sneaking()) {
            events.add(PlayerAuthInputData.SneakCurrentRaw);
        }
        if ((this.pressed & 16) != 0) {
            events.add(PlayerAuthInputData.JumpPressedRaw);
        }
        if ((this.released & 16) != 0) {
            events.add(PlayerAuthInputData.JumpReleasedRaw);
        }
        if ((this.pressed & 32) != 0) {
            events.add(PlayerAuthInputData.SneakPressedRaw);
        }
        if ((this.released & 32) != 0) {
            events.add(PlayerAuthInputData.SneakReleasedRaw);
        }
        this.pressed = 0;
        this.released = 0;
        return events;
    }

    public void markJoined() {
        this.joined = true;
    }

    public void sendSnapshot() {
        if (!this.joined || !this.user().get(ChannelStorage.class).hasChannel(PlayerInputPermissions.CHANNEL)) {
            return;
        }
        final PacketWrapper register = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        register.write(Types.STRING, "minecraft:register");
        final String vehicleChannel = this.user().get(ChannelStorage.class).hasChannel(VehiclePredictionContext.CHANNEL)
                ? "\0" + VehiclePrediction.CHANNEL : "";
        final GameSessionStorage session = this.user().get(GameSessionStorage.class);
        final String miningChannel = session != null && session.isBlockBreakingServerAuthoritative()
                ? "\0" + PlayerMiningInput.CHANNEL : "";
        register.write(Types.REMAINING_BYTES, (PlayerInput.CHANNEL + "\0" + PlayerPrediction.CHANNEL + "\0" + PlayerBlockUse.CHANNEL + "\0" + BlockUsePrediction.CHANNEL + "\0" + BlockUsePrediction.AIR_CHANNEL + "\0" + ItemUsePrediction.CHANNEL + vehicleChannel + miningChannel).getBytes(StandardCharsets.UTF_8));
        register.send(BedrockProtocol.class);
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, PlayerInputPermissions.CHANNEL);
        packet.write(PlayerInputPermissions.TYPE, this.permissions);
        packet.send(BedrockProtocol.class);
        final VehiclePredictionStorage vehicles = this.user().get(VehiclePredictionStorage.class);
        if (vehicles != null) {
            vehicles.sendSnapshot();
        }
    }

}
