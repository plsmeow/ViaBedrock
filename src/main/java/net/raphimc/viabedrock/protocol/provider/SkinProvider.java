/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.protocol.provider;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.platform.providers.Provider;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.model.NativeSkinFragment;
import net.raphimc.viabedrock.api.modinterface.BedrockSkinUtilityInterface;
import net.raphimc.viabedrock.api.modinterface.ViaBedrockUtilityInterface;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.DataValues;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.MemoryTier;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GraphicsMode;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.protocol.storage.AuthData;
import net.raphimc.viabedrock.protocol.storage.BedrockClientSettingsStorage;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.NativeSkinStorage;
import net.raphimc.viabedrock.protocol.storage.SkinChangeStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerListStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.HandshakeStorage;
import net.raphimc.viabedrock.protocol.types.primitive.ImageType;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class SkinProvider implements Provider {

    public Map<String, Object> getClientPlayerSkin(final UserConnection user) {
        final AuthData authData = user.get(AuthData.class);
        final BedrockClientSettingsStorage settings = user.get(BedrockClientSettingsStorage.class);
        final Map<String, Object> claims = new HashMap<>();

        { // Skin claims
            final Content skinPackContent = BedrockProtocol.MAPPINGS.getBedrockSkinPacks().get(DataValues.VANILLA_SKIN_PACK_KEY).content();
            final BufferedImage skin = skinPackContent.getImage("steve.png").getImage();
            final JsonObject skinGeometry = skinPackContent.getSortedJson("geometry.json");

            claims.put("SkinId", settings.skinId().isEmpty() ? UUID.randomUUID().toString() : settings.skinId());
            claims.put("SkinData", Base64.getEncoder().encodeToString(ImageType.getImageData(skin)));
            claims.put("SkinImageWidth", skin.getWidth());
            claims.put("SkinImageHeight", skin.getHeight());
            claims.put("SkinGeometryData", Base64.getEncoder().encodeToString(skinGeometry.toString().getBytes(StandardCharsets.UTF_8)));
            claims.put("SkinGeometryDataEngineVersion", Base64.getEncoder().encodeToString("0.0.0".getBytes(StandardCharsets.UTF_8)));
            claims.put("SkinResourcePatch", Base64.getEncoder().encodeToString("{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}".getBytes(StandardCharsets.UTF_8)));
            claims.put("SkinAnimationData", "");
            claims.put("SkinColor", "#0");
            claims.put("PremiumSkin", false);
            claims.put("PersonaSkin", false);
            claims.put("TrustedSkin", false);
            claims.put("OverrideSkin", false);
            claims.put("ArmSize", "wide");
            claims.put("AnimatedImageData", new ArrayList<>());
            claims.put("PersonaPieces", new ArrayList<>());
            claims.put("PieceTintColors", new ArrayList<>());
        }
        { // Cape claims
            claims.put("CapeId", "");
            claims.put("CapeData", "");
            claims.put("CapeImageWidth", 0);
            claims.put("CapeImageHeight", 0);
            claims.put("CapeOnClassicSkin", false);
        }
        { // Session claims
            final HandshakeStorage handshakeStorage = user.get(HandshakeStorage.class);
            claims.put("ServerAddress", handshakeStorage.hostname() + ":" + handshakeStorage.port());
            claims.put("ThirdPartyName", settings.thirdPartyName().isEmpty() ? user.getProtocolInfo().getUsername() : settings.thirdPartyName());
        }
        { // Client claims
            claims.put("GameVersion", ProtocolConstants.BEDROCK_VERSION_NAME);
            claims.put("LanguageCode", settings.languageCode());
            claims.put("GraphicsMode", GraphicsMode.Fancy.getValue());
            claims.put("GuiScale", -1);
            claims.put("UIProfile", settings.uiProfile().getValue());
            claims.put("ClientRandomId", authData.getClientRandomId());
            claims.put("SelfSignedId", settings.selfSignedId() != null ? settings.selfSignedId() : authData.getSelfSignedId());
            claims.put("IsEditorMode", false);
            claims.put("FilterProfanity", false);
        }
        { // Device claims
            claims.put("DeviceId", settings.deviceId() != null ? settings.deviceId() : authData.getDeviceId().toString().replace("-", ""));
            claims.put("DeviceModel", settings.deviceModel());
            claims.put("DeviceOS", settings.devicePlatform().getValue());
            claims.put("CurrentInputMode", settings.inputMode().getValue());
            claims.put("DefaultInputMode", settings.inputMode().getValue());
        }
        { // Hardware claims
            claims.put("MemoryTier", MemoryTier.SuperHigh.ordinal());
            claims.put("MaxViewDistance", 96);
            claims.put("CompatibleWithClientSideChunkGen", false);
        }
        { // Platform claims
            claims.put("PlatformType", 0);
            claims.put("PlatformOfflineId", settings.platformOfflineId());
            claims.put("PlatformOnlineId", settings.platformOnlineId());
        }
        { // @since 26.40
            claims.put("ClientEditorConnectionIntent", 0);
            claims.put("ClientIsEditorCapable", false);
            claims.put("ProfileHash", settings.profileHash());
        }

        return claims;
    }

    public void setSkin(final UserConnection user, final UUID playerUuid, final SkinData skin) {
        final EntityTracker entities = user.get(EntityTracker.class);
        final var entry = user.get(PlayerListStorage.class).getPlayer(playerUuid);
        final boolean local = isLocalPlayer(playerUuid, user.getProtocolInfo().getUuid(),
                entry == null ? null : entry.key(), entities == null ? null : entities.getClientPlayer().abilities().entityUniqueId());
        user.get(NativeSkinStorage.class).update(playerUuid, local, skin);
        final SkinChangeStorage changes = user.get(SkinChangeStorage.class);
        if (changes != null) {
            changes.confirm(playerUuid, skin);
        }
        final ChannelStorage channelStorage = user.get(ChannelStorage.class);
        if (channelStorage.hasChannel(NativeSkinFragment.CHANNEL)) {
            return;
        }
        if (channelStorage.hasChannel(ViaBedrockUtilityInterface.CHANNEL)) {
            ViaBedrockUtilityInterface.sendSkin(user, playerUuid, skin);
        } else if (channelStorage.hasChannel(BedrockSkinUtilityInterface.CHANNEL)) {
            BedrockSkinUtilityInterface.sendSkin(user, playerUuid, skin);
        }
    }

    static boolean isLocalPlayer(final UUID player, final UUID loginPlayer, final Long actorId, final Long localActorId) {
        return player.equals(loginPlayer) || actorId != null && actorId.equals(localActorId);
    }

}
