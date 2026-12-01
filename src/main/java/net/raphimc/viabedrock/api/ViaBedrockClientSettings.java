package net.raphimc.viabedrock.api;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.UiProfile;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.BuildPlatform;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ClientPlayMode;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InputMode;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.NewInteractionModel;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

public final class ViaBedrockClientSettings {

    private static final String DEFAULT_DEVICE_MODEL = "MS-7E51 Micro-Star International Co., Ltd. (Unknown)";
    private static volatile boolean spoofEnabled;
    private static volatile BuildPlatform devicePlatform = BuildPlatform.Win32;
    private static volatile String deviceModel = DEFAULT_DEVICE_MODEL;
    private static volatile UiProfile uiProfile = UiProfile.Classic;
    private static volatile InputMode inputMode = InputMode.Mouse;
    private static volatile ClientPlayMode playMode = ClientPlayMode.Normal;
    private static volatile NewInteractionModel interactionModel = NewInteractionModel.Crosshair;
    private static volatile byte[] spoofedDeviceId = generateSpoofedDeviceId();
    private static volatile long spoofedClientRandomId = new SecureRandom().nextLong(1, Long.MAX_VALUE);
    private static volatile String deviceIdOverride = "";
    private static volatile UUID selfSignedId;
    private static volatile String offlineXuid = "";
    private static volatile String platformOnlineId = "";
    private static volatile String platformOfflineId = "";
    private static volatile String thirdPartyName = "";
    private static volatile String languageCode = "en_US";
    private static volatile String skinId = "";
    private static volatile String profileHash = "";

    private ViaBedrockClientSettings() {
    }

    public static boolean isSpoofEnabled() {
        return spoofEnabled;
    }

    public static void setSpoofEnabled(final boolean enabled) {
        spoofEnabled = enabled;
    }

    public static BuildPlatform getDevicePlatform() {
        return devicePlatform;
    }

    public static void setDevicePlatform(final BuildPlatform platform) {
        if (platform != null) {
            devicePlatform = platform;
        }
    }

    public static String getDeviceModel() {
        return deviceModel;
    }

    public static void setDeviceModel(final String model) {
        if (model != null && !model.isBlank()) {
            deviceModel = model;
        }
    }

    public static UiProfile getUiProfile() {
        return uiProfile;
    }

    public static void setUiProfile(final UiProfile profile) {
        uiProfile = profile;
    }

    public static InputMode getInputMode() {
        return inputMode;
    }

    public static void setInputMode(final InputMode mode) {
        inputMode = mode;
    }

    public static ClientPlayMode getPlayMode() {
        return playMode;
    }

    public static void setPlayMode(final ClientPlayMode mode) {
        playMode = mode;
    }

    public static NewInteractionModel getInteractionModel() {
        return interactionModel;
    }

    public static void setInteractionModel(final NewInteractionModel model) {
        interactionModel = model;
    }

    public static String formatDeviceId(final BuildPlatform platform, final byte[] deviceId) {
        return switch (platform) {
            case iOS -> HexFormat.of().withUpperCase().formatHex(deviceId, 0, 16);
            case Sony -> UUID.nameUUIDFromBytes(deviceId).toString();
            case Xbox -> Base64.getEncoder().encodeToString(deviceId);
            default -> HexFormat.of().formatHex(deviceId, 0, 16);
        };
    }

    public static byte[] getSpoofedDeviceId() {
        return spoofedDeviceId.clone();
    }

    public static void setSpoofedDeviceId(final byte[] deviceId) {
        if (deviceId != null && deviceId.length == 32) {
            spoofedDeviceId = deviceId.clone();
        }
    }

    public static long getSpoofedClientRandomId() {
        return spoofedClientRandomId;
    }

    public static void setSpoofedClientRandomId(final long clientRandomId) {
        if (clientRandomId > 0) {
            spoofedClientRandomId = clientRandomId;
        }
    }

    public static String getDeviceIdOverride() {
        return deviceIdOverride;
    }

    public static void setDeviceIdOverride(final String value) {
        deviceIdOverride = value.trim();
    }

    public static UUID getSelfSignedId() {
        return selfSignedId;
    }

    public static void setSelfSignedId(final UUID value) {
        selfSignedId = value;
    }

    public static String getOfflineXuid() {
        return offlineXuid;
    }

    public static void setOfflineXuid(final String value) {
        final String xuid = value.trim();
        if (!xuid.isEmpty()) {
            if (!xuid.matches("[0-9]{1,20}") || Long.parseUnsignedLong(xuid) == 0) {
                throw new IllegalArgumentException("Offline XUID must be a nonzero unsigned 64-bit decimal number");
            }
        }
        offlineXuid = xuid;
    }

    public static String getPlatformOnlineId() {
        return platformOnlineId;
    }

    public static void setPlatformOnlineId(final String value) {
        platformOnlineId = value.trim();
    }

    public static String getPlatformOfflineId() {
        return platformOfflineId;
    }

    public static void setPlatformOfflineId(final String value) {
        platformOfflineId = value.trim();
    }

    public static String getThirdPartyName() {
        return thirdPartyName;
    }

    public static void setThirdPartyName(final String value) {
        thirdPartyName = value.trim();
    }

    public static String getLanguageCode() {
        return languageCode;
    }

    public static void setLanguageCode(final String value) {
        languageCode = value.isBlank() ? "en_US" : value.trim();
    }

    public static String getSkinId() {
        return skinId;
    }

    public static void setSkinId(final String value) {
        skinId = value.trim();
    }

    public static String getProfileHash() {
        return profileHash;
    }

    public static void setProfileHash(final String value) {
        profileHash = value.trim();
    }

    private static byte[] generateSpoofedDeviceId() {
        final byte[] deviceId = new byte[32];
        new SecureRandom().nextBytes(deviceId);
        return deviceId;
    }

}
