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

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.model.CustomBlockProperties;
import net.raphimc.viabedrock.api.model.CustomBlockCulling;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.rewriter.ResourcePackRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Exports resolved Bedrock block visuals on unused Java carrier states. */
public class CustomBlockResourceRewriter implements ResourcePackRewriter.Rewriter {

    public static List<Integer> availableStates() {
        final Set<BlockState> occupied = new HashSet<>(BedrockProtocol.MAPPINGS.getBedrockToJavaBlockStates().values());
        return BedrockProtocol.MAPPINGS.getJavaBlockStates().entrySet().stream()
                .filter(entry -> CustomBlockStateDefinitions.carrier(entry.getKey()))
                .filter(entry -> !occupied.contains(entry.getKey()))
                .sorted(Comparator.<Map.Entry<BlockState, Integer>>comparingInt(entry -> carrierOrder(entry.getKey()))
                        .thenComparingInt(Map.Entry::getValue))
                .map(Map.Entry::getValue).toList();
    }

    /** Reserved platform states come first because they have no vanilla behavior to hide. */
    private static int carrierOrder(final BlockState state) {
        if (CustomBlockStateDefinitions.reserved(state)) {
            return -1;
        }
        return switch (state.namespacedIdentifier()) {
            case "minecraft:note_block" -> 0;
            case "minecraft:redstone_wire" -> 1;
            default -> 2;
        };
    }

    /** Vanilla terrain assets are available in the Java client even when omitted from the server pack. */
    public static String vanillaTexture(final String texture) {
        final String renamed = switch (texture) {
            case "mushroom_block_skin_red" -> "red_mushroom_block";
            case "mushroom_block_skin_brown" -> "brown_mushroom_block";
            case "mushroom_block_inside" -> "mushroom_block_inside";
            case "mushroom_block_skin_stem" -> "mushroom_stem";
            case "obsidian", "crying_obsidian" -> texture;
            default -> null;
        };
        return renamed == null ? null : "minecraft:block/" + renamed;
    }

    @Override
    public void submitTasks(final ResourcePackStorage storage, final Consumer<Supplier<Content>> submitter) {
        if (!storage.getCustomBlockVisuals().isEmpty()) {
            submitter.accept(() -> convertVisuals(storage));
        }
    }

    private static Content convertVisuals(final ResourcePackStorage storage) {
        final Content result = new InMemoryContent();
        final CustomBlockTextures textures = new CustomBlockTextures(storage);
        final Map<Content.LazyImage, Map<String, String>> exported = new IdentityHashMap<>();
        result.putJson(CustomBlockProperties.RESOURCE_PATH, CustomBlockProperties.encode(storage.getCustomBlockVisuals().values()));
        result.putJson(CustomBlockCulling.RESOURCE_PATH, CustomBlockCulling.encode(storage.getCustomBlockVisuals()));
        for (CustomBlockVisual visual : storage.getCustomBlockVisuals().values()) {
            final Map<String, String> replacements = new HashMap<>();
            for (Map.Entry<String, String> texture : visual.textures().entrySet()) {
                final Content.LazyImage image = textures.get(texture.getValue());
                if (image == null) {
                    continue; // This model references a vanilla Java sprite.
                }
                if (image.getImage() == null) {
                    continue; // The sprite stays unresolved, so Java draws it as missing like Bedrock does.
                }
                final String method = visual.textureRenderMethods().get(texture.getKey());
                final String pixels = method.startsWith("alpha_test") ? "alpha_test" : method;
                final String sprite = exported.computeIfAbsent(image, ignored -> new HashMap<>())
                        .computeIfAbsent(pixels, ignored -> exportTexture(result, image, method));
                replacements.put("viabedrock:block/custom/slot_" + visual.javaState() + '/' + texture.getKey(), sprite);
            }
            final JsonObject model = JsonParser.parseString(visual.modelJson()).getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : model.getAsJsonObject("textures").entrySet()) {
                if (entry.getValue().isJsonObject()) {
                    final JsonObject reference = entry.getValue().getAsJsonObject();
                    final String replacement = replacements.get(reference.get("sprite").getAsString());
                    if (replacement != null) {
                        reference.addProperty("sprite", replacement);
                    }
                } else {
                    final String replacement = replacements.get(entry.getValue().getAsString());
                    if (replacement != null) {
                        entry.setValue(new JsonPrimitive(replacement));
                    }
                }
            }
            result.putJson("assets/viabedrock/models/block/custom/slot_" + visual.javaState() + ".json", model);
        }
        final Map<Integer, String> models = new LinkedHashMap<>();
        storage.getCustomBlockVisuals().keySet().forEach(state -> models.put(state, "viabedrock:block/custom/slot_" + state));
        writeStateDefinitions(result, models);
        return result;
    }

    public static BufferedImage materialTexture(final Content.LazyImage texture, final String method) {
        final BufferedImage source = texture.getImage();
        final BufferedImage result = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final int[] row = new int[source.getWidth()];
        for (int y = 0; y < source.getHeight(); y++) {
            source.getRGB(0, y, row.length, 1, row, 0, row.length);
            for (int x = 0; x < row.length; x++) {
                row[x] = (row[x] & 0xFFFFFF) | materialAlpha(row[x], method) << 24;
            }
            result.setRGB(0, y, row.length, 1, row, 0, row.length);
        }
        return result;
    }

    private static int materialAlpha(final int pixel, final String method) {
        return method.equals("opaque") ? 255 : method.startsWith("alpha_test") ? (pixel >>> 24 >= 128 ? 255 : 0) : pixel >>> 24;
    }

    private static String exportTexture(final Content result, final Content.LazyImage texture, final String method) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            ImageIO.write(materialTexture(texture, method), "png", output);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
        final byte[] png = bytes.toByteArray();
        final String hash;
        try {
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
        final String path = "block/custom/shared/" + hash;
        result.put("assets/viabedrock/textures/" + path + ".png", png);
        return "viabedrock:" + path;
    }

    private static void writeStateDefinitions(final Content result, final Map<Integer, String> models) {
        CustomBlockStateDefinitions.create(BedrockProtocol.MAPPINGS.getJavaBlockStates(), models).forEach((block, definition) -> {
            final int separator = block.indexOf(':');
            final String path = separator < 0 ? "minecraft/blockstates/" + block
                    : block.substring(0, separator) + "/blockstates/" + block.substring(separator + 1);
            result.putJson("assets/" + path + ".json", definition);
        });
    }

}
