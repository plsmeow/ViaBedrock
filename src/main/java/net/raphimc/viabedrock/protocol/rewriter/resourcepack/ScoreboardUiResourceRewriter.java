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
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.definition.ScoreboardUiDefinitions;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.rewriter.ResourcePackRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ScoreboardUiResourceRewriter implements ResourcePackRewriter.Rewriter {

    @Override
    public void submitTasks(final ResourcePackStorage storage, final Consumer<Supplier<Content>> submitter) {
        submitter.accept(() -> convert(storage));
    }

    public static Content convert(final ResourcePackStorage storage) {
        final Content output = new InMemoryContent();
        final JsonArray images = new JsonArray();
        for (ScoreboardUiDefinitions.SidebarImage image : storage.getScoreboardUi().images()) {
            for (ResourcePack pack : storage.getPackStackTopToBottom()) {
                if (!pack.content().contains(image.sourcePath())) {
                    continue;
                }
                final String texturePath = "assets/viabedrock/" + image.texture().substring("viabedrock:".length());
                final BufferedImage original = pack.content().getImage(image.sourcePath()).getImage();
                output.putPngImage(texturePath, original);
                // Vanilla Java has a nine-pixel header. Keep its fallback compact, while the
                // add-on draws the original texture at the separately advertised authored size.
                final BufferedImage stretched = new BufferedImage(image.width(), image.height(), BufferedImage.TYPE_INT_ARGB);
                final var graphics = stretched.createGraphics();
                try {
                    final float scale = Math.min((float) image.width() / image.sourceWidth(), (float) image.height() / image.sourceHeight());
                    final int width = image.keepRatio() ? Math.round(image.sourceWidth() * scale) : image.width();
                    final int height = image.keepRatio() ? Math.round(image.sourceHeight() * scale) : image.height();
                    graphics.drawImage(original, (image.width() - width) / 2, (image.height() - height) / 2, width, height, null);
                } finally {
                    graphics.dispose();
                }
                final String fallback = image.texture().replace(".png", "_font.png");
                output.putPngImage("assets/viabedrock/" + fallback.substring("viabedrock:".length()), stretched);
                final JsonObject provider = new JsonObject();
                provider.addProperty("type", "bitmap");
                provider.addProperty("file", fallback.replace("viabedrock:textures/", "viabedrock:"));
                provider.addProperty("height", 9);
                provider.addProperty("ascent", 8);
                final JsonArray characters = new JsonArray();
                characters.add(ScoreboardUiDefinitions.IMAGE_CHARACTER);
                provider.add("chars", characters);
                final JsonArray providers = new JsonArray();
                providers.add(provider);
                final JsonObject font = new JsonObject();
                font.add("providers", providers);
                output.putJson("assets/viabedrock/font/" + image.font().substring("viabedrock:".length()) + ".json", font);
                final JsonObject entry = new JsonObject();
                entry.addProperty("font", image.font());
                entry.addProperty("texture", image.texture());
                entry.addProperty("width", image.width());
                entry.addProperty("height", image.height());
                entry.addProperty("source_width", image.sourceWidth());
                entry.addProperty("source_height", image.sourceHeight());
                entry.addProperty("keep_ratio", image.keepRatio());
                entry.addProperty("row_height", image.rowHeight());
                entry.addProperty("offset_x", image.offsetX());
                entry.addProperty("offset_y", image.offsetY());
                if (image.background() != null) {
                    final var background = image.background();
                    final String backgroundTexture = image.texture().replace(".png", "_background.png");
                    for (final ResourcePack backgroundPack : storage.getPackStackTopToBottom()) {
                        if (backgroundPack.content().contains(background.sourcePath())) {
                            output.putPngImage("assets/viabedrock/" + backgroundTexture.substring("viabedrock:".length()),
                                    backgroundPack.content().getImage(background.sourcePath()).getImage());
                            break;
                        }
                    }
                    final JsonObject panel = new JsonObject();
                    panel.addProperty("texture", backgroundTexture);
                    panel.addProperty("alpha", background.alpha());
                    panel.addProperty("base_width", background.baseWidth());
                    panel.addProperty("base_height", background.baseHeight());
                    panel.addProperty("slice", background.slice());
                    panel.addProperty("padding_x", background.paddingX());
                    panel.addProperty("padding_y", background.paddingY());
                    panel.addProperty("row_offset_x", background.rowOffsetX());
                    panel.addProperty("row_offset_y", background.rowOffsetY());
                    entry.add("background", panel);
                }
                images.add(entry);
                break;
            }
        }
        if (!images.isEmpty()) {
            final JsonObject metadata = new JsonObject();
            metadata.addProperty("format", 1);
            metadata.addProperty("bedrock_protocol", ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            metadata.add("images", images);
            output.putJson("assets/viabedrock/scoreboard_ui.json", metadata);
        }
        return output;
    }

}
