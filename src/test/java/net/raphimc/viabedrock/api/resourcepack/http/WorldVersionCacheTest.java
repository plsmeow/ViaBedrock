/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.http;

import net.raphimc.viabedrock.api.resourcepack.BaseGameVersion;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WorldVersionCacheTest {

    @Test
    void separatesIdenticalResourceBytesWhenTheirWorldContextsDiffer() throws Exception {
        final var first = ResourcePackStorage.nativeActors(List.of(), BaseGameVersion.parse("1.20.0"));
        final var second = ResourcePackStorage.nativeActors(List.of(), BaseGameVersion.CURRENT);
        final var repeat = ResourcePackStorage.nativeActors(List.of(), BaseGameVersion.parse("1.20.0.99"));
        assertNotEquals(ConvertedResourcePackCache.fingerprint(first), ConvertedResourcePackCache.fingerprint(second));
        assertEquals(ConvertedResourcePackCache.fingerprint(first), ConvertedResourcePackCache.fingerprint(repeat));
    }

}
