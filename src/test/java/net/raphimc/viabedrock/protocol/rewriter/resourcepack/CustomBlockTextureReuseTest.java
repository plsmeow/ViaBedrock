/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.google.common.collect.HashBiMap;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.rewriter.ResourcePackRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomBlockTextureReuseTest {

    private static final int[] PIXELS = {0x00123456, 0x7F224466, 0x804080C0, 0xFFABCDEF};

    @Test
    void compilesRepeatedStatesAndAliasesFromOneImageLookupPerPass() {
        final CountingContent content = content(PIXELS);
        final ResourcePackStorage storage = storage(content);
        final CustomBlockTextures textures = new CustomBlockTextures(storage);
        for (int state = 0; state < 12; state++) {
            final var visual = CustomBlockModel.compile(storage, textures, "test:block[variant=" + state + "]", state,
                    components(state % 2 == 0 ? "skin" : "alias", "alpha_test"));
            assertNotNull(visual);
            assertFalse(visual.occluding());
        }
        assertEquals(1, content.lookups);
        assertTrue(textures.hasVisiblePixels(textures.get("skin"), "blend"));
        assertFalse(textures.hasOpaquePixels(textures.get("alias")));
        assertEquals(1, content.lookups);
    }

    @Test
    void resolvesTheTopPackAndDoesNotReuseImagesAcrossDifferentStacks() {
        final CountingContent lower = content(new int[]{0xFF112233});
        final CountingContent upper = content(new int[]{0xFFABCDEF});
        final var overlaid = new CustomBlockTextures(new ResourcePackStorage(List.of(new ResourcePack(upper), new ResourcePack(lower))));
        assertEquals(0xFFABCDEF, overlaid.get("skin").getImage().getRGB(0, 0));
        final var replaced = new CustomBlockTextures(storage(lower));
        assertEquals(0xFF112233, replaced.get("skin").getImage().getRGB(0, 0));
    }

    @Test
    void preservesPixelsAndMaterialThresholdsAcrossRasterLayouts() {
        for (int type : new int[]{BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_4BYTE_ABGR}) {
            final BufferedImage source = new BufferedImage(2, 2, type);
            source.setRGB(0, 0, 2, 2, PIXELS, 0, 2);
            final Content.LazyImage texture = new Content.LazyImage(new byte[0], "png") {
                @Override
                public BufferedImage getImage() {
                    return source;
                }
            };
            assertPixels(new int[]{0xFF123456, 0xFF224466, 0xFF4080C0, 0xFFABCDEF}, CustomBlockResourceRewriter.materialTexture(texture, "opaque"));
            for (String method : List.of("alpha_test", "alpha_test_single_sided")) {
                assertPixels(new int[]{0x00123456, 0x00224466, 0xFF4080C0, 0xFFABCDEF}, CustomBlockResourceRewriter.materialTexture(texture, method));
            }
            assertPixels(PIXELS, CustomBlockResourceRewriter.materialTexture(texture, "blend"));
            assertPixels(PIXELS, source);
        }
    }

    @Test
    void exportsOnlySupplementalBlockResourcesWhileSharingSpritesAndRetainingMaterialAndParticleReferences() throws Exception {
        final CountingContent content = content(PIXELS);
        content.put("textures/blocks/copy.png", content.get("textures/blocks/skin.png"));
        final ResourcePackStorage storage = storage(content);
        final Map<Integer, CustomBlockVisual> visuals = new LinkedHashMap<>();
        final String[] methods = {"opaque", "opaque", "alpha_test", "alpha_test_single_sided", "blend", "opaque"};
        for (int i = 0; i < methods.length; i++) {
            visuals.put(42 + i, CustomBlockModel.compile(storage, "test:block", 42 + i, components(i == 5 ? "copy" : "skin", methods[i])));
        }
        storage.setCustomBlockVisuals(visuals);
        final Field states = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaBlockStates");
        states.setAccessible(true);
        final Object previous = states.get(BedrockProtocol.MAPPINGS);
        final Content converted;
        try {
            states.set(BedrockProtocol.MAPPINGS, HashBiMap.create());
            storage.getConverterData().put("ce_base_scale", 2.5F);
            converted = ResourcePackRewriter.customBlocksToJava(storage);
            assertEquals(Map.of("ce_base_scale", 2.5F), storage.getConverterData());
            assertTrue(converted.contains("pack.mcmeta"));
            assertTrue(converted.getFilesDeep("", "").stream().allMatch(path -> path.equals("pack.mcmeta")
                    || path.equals("assets/viabedrock/custom_blocks.json") || path.equals("assets/viabedrock/block_culling.json")
                    || path.startsWith("assets/viabedrock/models/block/custom/") || path.startsWith("assets/viabedrock/textures/block/custom/")
                    || path.startsWith("assets/minecraft/blockstates/")));
        } finally {
            states.set(BedrockProtocol.MAPPINGS, previous);
        }
        assertEquals(3, converted.getFilesDeep("assets/viabedrock/textures/block/custom/", ".png").size());
        final List<String> sprites = new ArrayList<>();
        for (int i = 0; i < methods.length; i++) {
            final JsonObject model = converted.getJson("assets/viabedrock/models/block/custom/slot_" + (42 + i) + ".json");
            final JsonObject textures = model.getAsJsonObject("textures");
            final String sprite;
            if (methods[i].equals("blend")) {
                final JsonObject reference = textures.getAsJsonObject("north");
                assertTrue(reference.get("force_translucent").getAsBoolean());
                sprite = reference.get("sprite").getAsString();
            } else {
                sprite = textures.get("north").getAsString();
            }
            assertEquals(sprite, textures.get("particle").getAsString());
            final String path = "assets/viabedrock/textures/" + sprite.substring("viabedrock:".length()) + ".png";
            final BufferedImage image = converted.getImage(path).getImage();
            assertPixels(i == 2 || i == 3 ? new int[]{0x00123456, 0x00224466, 0xFF4080C0, 0xFFABCDEF}
                    : i == 4 ? PIXELS : new int[]{0xFF123456, 0xFF224466, 0xFF4080C0, 0xFFABCDEF}, image);
            sprites.add(sprite);
        }
        assertEquals(sprites.get(0), sprites.get(1));
        assertEquals(sprites.get(0), sprites.get(5));
        assertEquals(sprites.get(2), sprites.get(3));
        assertNotEquals(sprites.get(0), sprites.get(2));
        assertNotEquals(sprites.get(2), sprites.get(4));
    }

    private static void assertPixels(final int[] expected, final BufferedImage image) {
        assertArrayEquals(expected, image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()));
    }

    private static ResourcePackStorage storage(final CountingContent content) {
        return new ResourcePackStorage(List.of(new ResourcePack(content)));
    }

    private static CountingContent content(final int[] pixels) {
        final CountingContent content = new CountingContent();
        content.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"test\"}}");
        content.putString("textures/terrain_texture.json", """
                {"texture_data":{"skin":{"textures":"textures/blocks/skin"},"alias":{"textures":"textures/blocks/skin"},"copy":{"textures":"textures/blocks/copy"}}}
                """);
        final BufferedImage image = new BufferedImage(pixels.length == 1 ? 1 : 2, pixels.length == 1 ? 1 : 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, image.getWidth(), image.getHeight(), pixels, 0, image.getWidth());
        content.putPngImage("textures/blocks/skin.png", image);
        return content;
    }

    private static CompoundTag components(final String texture, final String method) {
        final CompoundTag result = new CompoundTag();
        result.putString("minecraft:geometry", "minecraft:geometry.full_block");
        final CompoundTag material = new CompoundTag();
        material.putString("texture", texture);
        material.putString("render_method", method);
        final CompoundTag materials = new CompoundTag();
        materials.put("*", material);
        result.put("minecraft:material_instances", materials);
        return result;
    }

    private static final class CountingContent extends InMemoryContent {

        private int lookups;

        @Override
        public LazyImage getShortnameImage(final String path) {
            this.lookups++;
            return super.getShortnameImage(path);
        }
    }

}
