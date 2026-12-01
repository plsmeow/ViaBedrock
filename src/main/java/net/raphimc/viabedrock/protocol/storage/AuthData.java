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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import net.raphimc.viabedrock.api.util.CryptUtil;
import net.raphimc.viabedrock.api.util.Fnv1;
import net.raphimc.viabedrock.api.util.Jwt;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public class AuthData implements StorableObject {

    private final String multiplayerToken;
    private final Jwt multiplayerTokenJwt;
    private final KeyPair sessionKeyPair;

    private UUID deviceId;
    private UUID selfSignedId;
    private Long clientRandomId;
    private String skinJwt;
    private BedrockClientSettingsStorage clientSettings;

    public AuthData(final String multiplayerToken, final KeyPair sessionKeyPair) {
        this.multiplayerToken = multiplayerToken;
        this.multiplayerTokenJwt = Jwt.parse(multiplayerToken);
        this.sessionKeyPair = sessionKeyPair;
    }

    public AuthData(final String multiplayerToken, final KeyPair sessionKeyPair, final UUID deviceId) {
        this(multiplayerToken, sessionKeyPair);
        this.deviceId = deviceId;
    }

    @Deprecated(forRemoval = true)
    public AuthData(final String mojangJwt, final String identityJwt, final String multiplayerToken, final KeyPair sessionKeyPair, final UUID deviceId) {
        this(multiplayerToken, sessionKeyPair, deviceId);
    }

    /** Creates one offline identity for transport signaling and the subsequent game login. */
    public static AuthData createSelfSigned(final String username) {
        final BedrockClientSettingsStorage settings = new BedrockClientSettingsStorage();
        final Instant now = Instant.now();
        final KeyPair sessionKeyPair = CryptUtil.generateEcdsa384KeyPair();
        final String encodedPublicKey = Base64.getEncoder().encodeToString(sessionKeyPair.getPublic().getEncoded());
        final long rawXuid = Fnv1.fnv1_64(username.getBytes(StandardCharsets.UTF_8));
        final String xuid = settings.offlineXuid().isEmpty() ? String.valueOf(Math.abs(rawXuid)) : settings.offlineXuid();
        final UUID selfSignedId = settings.selfSignedId() != null ? settings.selfSignedId()
                : UUID.nameUUIDFromBytes(("pocket-auth-1-xuid:" + xuid).getBytes(StandardCharsets.UTF_8));
        final String multiplayerToken = Jwts.builder()
            .signWith(sessionKeyPair.getPrivate(), Jwts.SIG.ES384)
            .header().add("x5u", encodedPublicKey).and()
            .claim(Claims.AUDIENCE, "api://auth-minecraft-services/multiplayer") // audience
            .claim("cpk", encodedPublicKey) // client public key
            .claim("leguuid", selfSignedId)
            .claim("mid", Long.toHexString(rawXuid).toUpperCase(Locale.ROOT)) // PlayFab entity id
            .claim("nid", "") // ?
            .claim("nname", "") // ?
            .claim("pid", "") // ?
            .claim("pname", "") // ?
            .claim("xid", xuid) // xuid
            .claim("xname", username) // display name
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(365, ChronoUnit.DAYS)))
            .compact();
        final AuthData authData = new AuthData(multiplayerToken, sessionKeyPair);
        authData.clientSettings = settings;
        authData.setSelfSignedId(selfSignedId);
        return authData;
    }

    public BedrockClientSettingsStorage getClientSettings() {
        return this.clientSettings;
    }

    public String getMultiplayerToken() {
        return this.multiplayerToken;
    }

    public KeyPair getSessionKeyPair() {
        return this.sessionKeyPair;
    }

    public UUID getDeviceId() {
        return this.deviceId;
    }

    public void setDeviceId(final UUID deviceId) {
        this.deviceId = deviceId;
    }

    public UUID getSelfSignedId() {
        return this.selfSignedId;
    }

    public void setSelfSignedId(final UUID selfSignedId) {
        this.selfSignedId = selfSignedId;
    }

    public Long getClientRandomId() {
        return this.clientRandomId;
    }

    public void setClientRandomId(final Long clientRandomId) {
        this.clientRandomId = clientRandomId;
    }

    public String getSkinJwt() {
        return this.skinJwt;
    }

    public void setSkinJwt(final String skinJwt) {
        this.skinJwt = skinJwt;
    }

    public String getDisplayName() {
        return this.multiplayerTokenJwt.payload().get("xname").getAsString();
    }

    public String getXuid() {
        return this.multiplayerTokenJwt.payload().get("xid").getAsString();
    }

}
