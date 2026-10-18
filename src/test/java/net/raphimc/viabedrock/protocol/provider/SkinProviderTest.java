/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.provider;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SkinProviderTest {

    @Test
    void identifiesTheLocalBedrockActorWhenTheJavaLoginUuidDiffers() {
        final UUID bedrock = UUID.randomUUID();
        final UUID javaPlayer = UUID.randomUUID();
        assertTrue(SkinProvider.isLocalPlayer(bedrock, javaPlayer, -21474836474L, -21474836474L));
        assertFalse(SkinProvider.isLocalPlayer(bedrock, javaPlayer, -21474836475L, -21474836474L));
        assertFalse(SkinProvider.isLocalPlayer(bedrock, javaPlayer, null, -21474836474L));
        assertTrue(SkinProvider.isLocalPlayer(bedrock, bedrock, null, null));
        assertFalse(SkinProvider.isLocalPlayer(bedrock, javaPlayer, null, null));
    }

}
