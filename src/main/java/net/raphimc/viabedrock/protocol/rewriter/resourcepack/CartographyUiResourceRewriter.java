/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.rewriter.ResourcePackRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class CartographyUiResourceRewriter implements ResourcePackRewriter.Rewriter {

    public static final List<String> IMAGES = List.of("cartography_table_empty", "cartography_table_copy",
            "cartography_table_map", "cartography_table_zoom", "cartography_table_glass", "anvil-plus", "arrow");

    @Override
    public void submitTasks(final ResourcePackStorage storage, final Consumer<Supplier<Content>> submitter) {
        submitter.accept(() -> convert(storage));
    }

    public static Content convert(final ResourcePackStorage storage) {
        final Content output = new InMemoryContent();
        for (final String name : IMAGES) {
            for (final ResourcePack pack : storage.getPackStackTopToBottom()) {
                final var source = pack.content().getShortnameImage("textures/ui/" + name);
                if (source == null) {
                    continue;
                }
                final var image = source.getImage();
                if (image != null && image.getWidth() <= 1024 && image.getHeight() <= 1024) {
                    output.putPngImage("assets/viabedrock/textures/cartography/" + name + ".png", image);
                }
                break;
            }
        }
        return output;
    }

}
