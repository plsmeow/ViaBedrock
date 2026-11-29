/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.NumberTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.model.CauldronLiquidMessage;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.model.BaseGameVersion;
import net.raphimc.viabedrock.protocol.rewriter.BlockEntityRewriter;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;

import java.util.Map;

/**
 * Java cauldrons have no block entity, so the native liquid color travels on its own channel. A client without
 * that channel keeps the Java water color, as before.
 */
public class CauldronBlockEntityRewriter implements BlockEntityRewriter.Rewriter {

    /** Native MobEffect setup selects the current effect colors from this base game version on. */
    private static final BaseGameVersion CURRENT_EFFECT_COLORS = BaseGameVersion.parse("1.20.0");

    @Override
    public BlockEntity toJava(final UserConnection user, final BedrockBlockEntity bedrockBlockEntity) {
        final ChannelStorage channels = user.get(ChannelStorage.class);
        if (channels != null && channels.hasChannel(CauldronLiquidMessage.CHANNEL)
                && user.getProtocolInfo().getServerState() == State.PLAY) {
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
            packet.write(Types.STRING, CauldronLiquidMessage.CHANNEL);
            final GameSessionStorage gameSession = user.get(GameSessionStorage.class);
            final BaseGameVersion version = gameSession == null ? null : gameSession.getBedrockBaseGameVersion();
            packet.write(CauldronLiquidMessage.TYPE, liquid(bedrockBlockEntity.position(), bedrockBlockEntity.tag(), version));
            packet.send(BedrockProtocol.class);
        }
        return null;
    }

    /**
     * Follows the native cauldron color selection: a potion (PotionId 0 to 63) wins, then a "CustomColor" dye,
     * and otherwise the cauldron keeps its liquid color. A world whose base game version is below 1.20.0 mixes the
     * older native effect colors.
     */
    static CauldronLiquidMessage liquid(final BlockPosition position, final CompoundTag tag, final BaseGameVersion baseGameVersion) {
        final int potionId = tag.get("PotionId") instanceof NumberTag id ? id.asShort() : -1;
        if (potionId >= 0) {
            final String potion = javaPotion(potionId);
            // The native table has 64 slots; an id it leaves empty mixes no effects.
            return CauldronLiquidMessage.potion(position, potion == null ? "minecraft:water" : potion,
                    baseGameVersion != null && baseGameVersion.isLowerThan(CURRENT_EFFECT_COLORS));
        }
        if (tag.get("CustomColor") instanceof NumberTag color) {
            return CauldronLiquidMessage.dye(position, color.asInt() | 0xFF000000);
        }
        return CauldronLiquidMessage.water(position);
    }

    private static String javaPotion(final int potionId) {
        final Map<Integer, BedrockMappingData.JavaItemMapping> potions = BedrockProtocol.MAPPINGS.getBedrockToJavaMetaItems().get("minecraft:potion");
        final BedrockMappingData.JavaItemMapping mapping = potions == null ? null : potions.get(potionId);
        return mapping != null && mapping.overrideTag() != null && mapping.overrideTag().get("Potion") instanceof StringTag potion
                ? potion.getValue() : null;
    }

}
