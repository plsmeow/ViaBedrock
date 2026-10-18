/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.provider;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.platform.providers.Provider;
import net.raphimc.viabedrock.api.resourcepack.BaseGameVersion;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;

import java.util.List;

/** Supplies licensed native images and actor resources missing from the bundled metadata packs. */
public class BuiltinResourcePackProvider implements Provider {

    /**
     * Called on the resource pack executor, where acquisition may block.
     * Return image and actor resource packs (plus manifests) in bottom-to-top order, or an empty list.
     * The packs supply lower-priority resources and are never advertised to the server.
     */
    public List<ResourcePack> load(final UserConnection user, final BaseGameVersion version) throws Exception {
        return BundledImagePacks.load().stream().filter(version::includes).toList();
    }

}
