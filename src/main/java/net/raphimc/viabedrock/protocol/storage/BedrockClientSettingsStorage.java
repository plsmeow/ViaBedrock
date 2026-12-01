package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import net.raphimc.viabedrock.api.ViaBedrockClientSettings;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.UiProfile;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.BuildPlatform;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ClientPlayMode;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InputMode;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.NewInteractionModel;

import java.util.UUID;

public record BedrockClientSettingsStorage(BuildPlatform devicePlatform, String deviceModel, UiProfile uiProfile, InputMode inputMode,
                                           ClientPlayMode playMode, NewInteractionModel interactionModel, String deviceId,
                                           UUID selfSignedId, long clientRandomId, String offlineXuid, String platformOnlineId,
                                           String platformOfflineId, String thirdPartyName, String languageCode, String skinId,
                                           String profileHash) implements StorableObject {

    public BedrockClientSettingsStorage() {
        this(ViaBedrockClientSettings.isSpoofEnabled());
    }

    private BedrockClientSettingsStorage(final boolean spoofEnabled) {
        this(spoofEnabled ? ViaBedrockClientSettings.getDevicePlatform() : BuildPlatform.Win32,
                spoofEnabled ? ViaBedrockClientSettings.getDeviceModel() : "MS-7E51 Micro-Star International Co., Ltd. (Unknown)",
                spoofEnabled ? ViaBedrockClientSettings.getUiProfile() : UiProfile.Classic,
                spoofEnabled ? ViaBedrockClientSettings.getInputMode() : InputMode.Mouse,
                spoofEnabled ? ViaBedrockClientSettings.getPlayMode() : ClientPlayMode.Screen,
                spoofEnabled ? ViaBedrockClientSettings.getInteractionModel() : NewInteractionModel.Touch,
                spoofEnabled ? formatDeviceId(ViaBedrockClientSettings.getDevicePlatform()) : null,
                spoofEnabled ? ViaBedrockClientSettings.getSelfSignedId() : null,
                spoofEnabled ? ViaBedrockClientSettings.getSpoofedClientRandomId() : 0,
                spoofEnabled ? ViaBedrockClientSettings.getOfflineXuid() : "",
                spoofEnabled ? ViaBedrockClientSettings.getPlatformOnlineId() : "",
                spoofEnabled ? ViaBedrockClientSettings.getPlatformOfflineId() : "",
                spoofEnabled ? ViaBedrockClientSettings.getThirdPartyName() : "",
                spoofEnabled ? ViaBedrockClientSettings.getLanguageCode() : "en_US",
                spoofEnabled ? ViaBedrockClientSettings.getSkinId() : "",
                spoofEnabled ? ViaBedrockClientSettings.getProfileHash() : "");
    }

    private static String formatDeviceId(final BuildPlatform platform) {
        final String override = ViaBedrockClientSettings.getDeviceIdOverride();
        if (!override.isEmpty()) {
            return override;
        }
        return ViaBedrockClientSettings.formatDeviceId(platform, ViaBedrockClientSettings.getSpoofedDeviceId());
    }

}
