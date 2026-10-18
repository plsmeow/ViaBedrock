/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.rewriter.ResourcePackRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

/**
 * Java font definitions for native UI fonts. UI images are not copied: clients resolve them from the accepted Bedrock
 * packs nested in the same Java pack through {@link net.raphimc.viabedrock.api.resourcepack.ui.UiTextureSources}.
 */
public final class JsonUiResourceRewriter implements ResourcePackRewriter.Rewriter {

    @Override
    public void submitTasks(final ResourcePackStorage storage, final Consumer<Supplier<Content>> submitter) {
        submitter.accept(() -> convert(storage));
    }

    public static Content convert(final ResourcePackStorage storage) {
        final Content result = new InMemoryContent();
        storage.getJsonUiProgram().fontResources().forEach(result::put);
        return result;
    }

}
