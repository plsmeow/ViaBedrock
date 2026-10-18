/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.*;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.model.CustomBlockProperties;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.definition.CustomBlockDefinition;
import net.raphimc.viabedrock.api.resourcepack.definition.TextureDefinitions;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockModel;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockTextures;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockResourceRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomBlockModelSelectionTest {

    @Test
    void atlasVariationsOverrideTheGroupPathWithoutShiftingAuxiliaryIndices() {
        final ResourcePack pack = pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB));
        pack.content().putString("textures/terrain_texture.json", """
                {"texture_data":{"stone":{"textures":[
                    {"path":"textures/blocks/ignored","variations":[
                        {"path":"textures/blocks/first"},{"path":"textures/blocks/alternate"}
                    ]},
                    "textures/blocks/second"
                ]}}}
                """);
        final var definitions = new TextureDefinitions(new ResourcePackStorage(List.of(pack)));

        assertEquals("textures/blocks/first", definitions.terrainTextures().get("stone"));
        assertEquals("textures/blocks/first", definitions.terrainTexture("stone", 0));
        assertEquals("textures/blocks/second", definitions.terrainTexture("stone", 1));
        assertNull(definitions.terrainTexture("stone", 2));
    }

    @Test
    void sharedGeometryKeepsCarrierMaterialsAndStateTransformsIndependent() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final var compiler = new CustomBlockModel.Compiler(storage,
                new CustomBlockTextures(storage));
        final CompoundTag original = components("geometry.test", "ruby", "opaque");
        final var first = compiler.compile("test:first", 42, original);
        final CompoundTag changed = components("geometry.test", "gold", "blend");
        final CompoundTag transform = new CompoundTag();
        transform.putFloat("TX", 3);
        changed.put("minecraft:transformation", transform);
        final var second = compiler.compile("test:second", 43, changed);
        assertEquals(CustomBlockModel.compile(storage, "test:second", 43, changed), second);
        assertNotEquals(first.modelJson(), second.modelJson());
        assertFalse(second.modelJson().contains("slot_42"));
        assertEquals("gold", second.textures().get("all"));
        assertEquals(first, compiler.compile("test:first", 42, original));
    }

    @Test
    void carriesServerPixelOffsetRangesWithoutApplyingThemToCullingOrModelVertices() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("geometry.test", "ruby", "opaque");
        final var baseline = CustomBlockModel.compile(storage, "test:block", 1, components);
        final CompoundTag offset = new CompoundTag();
        final CompoundTag axis = new CompoundTag();
        final CompoundTag range = new CompoundTag();
        range.putFloat("min", -3);
        range.putFloat("max", 3);
        axis.put("range", range);
        axis.putInt("steps", 5);
        offset.put("x", axis);
        components.put("minecraft:random_offset", offset);
        final var shifted = CustomBlockModel.compile(storage, "test:block", 1, components);
        assertEquals(new net.raphimc.viabedrock.api.model.CustomBlockOffset.Axis(-0.1875F, 0.1875F, 5), shifted.randomOffset().x());
        assertEquals(baseline.modelJson(), shifted.modelJson());
        assertEquals(baseline.collisionBoxes(), shifted.collisionBoxes());
        assertEquals(baseline.occluding(), shifted.occluding());
        final var metadata = net.raphimc.viabedrock.api.model.CustomBlockProperties.decode(
                net.raphimc.viabedrock.api.model.CustomBlockProperties.encode(List.of(shifted)));
        assertEquals(shifted.randomOffset(), metadata.get(1).randomOffset());
    }

    @Test
    void decodesCollisionFlagsAndEnabledEmptyBoxesFromTheNativeWireForm() throws Exception {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        final CompoundTag collision = new CompoundTag();
        collision.putByte("enabled", (byte) 1);
        collision.put("boxes", new ListTag<>(CompoundTag.class));
        components.put("minecraft:collision_box", collision);
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.NETWORK_TAG.write(buffer, components);
            final CompoundTag decoded = (CompoundTag) BedrockTypes.NETWORK_TAG.read(buffer);
            assertEquals(List.of(new CustomBlockVisual.Box(0, 0, 0, 1, 1, 1)),
                    CustomBlockModel.compile(storage, "test:block", 42, decoded).collisionBoxes());
            decoded.getCompoundTag("minecraft:collision_box").remove("enabled");
            assertTrue(CustomBlockModel.compile(storage, "test:block", 42, decoded).collisionBoxes().isEmpty());
            decoded.getCompoundTag("minecraft:collision_box").putInt("enabled", 1);
            assertTrue(CustomBlockModel.compile(storage, "test:block", 42, decoded).collisionBoxes().isEmpty());
        } finally {
            buffer.release();
        }
    }

    @Test
    void clampsCollisionEndpointsBeforeConvertingToBlockUnits() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        final CompoundTag collision = new CompoundTag();
        collision.putByte("enabled", (byte) 1);
        collision.put("boxes", new ListTag<>(List.of(collisionBox(-8, -2, 3, 24, 32, 12))));
        components.put("minecraft:collision_box", collision);
        assertEquals(List.of(new CustomBlockVisual.Box(0, 0, 0.1875, 1, 1.5, 0.75)),
                CustomBlockModel.compile(storage, "test:block", 42, components).collisionBoxes());
    }

    @Test
    void defaultsMissingAndNonFloatCollisionCoordinatesToZero() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        final CompoundTag box = collisionBox(0, 0, 0, 16, 16, 16);
        final CompoundTag collision = new CompoundTag();
        collision.putByte("enabled", (byte) 1);
        collision.put("boxes", new ListTag<>(List.of(box)));
        components.put("minecraft:collision_box", collision);
        box.remove("maxX");
        assertTrue(CustomBlockProperties.of(CustomBlockModel.compile(storage, "test:block", 42, components)).collisionBoxesAt(0, 0, 0).isEmpty());
        box.putInt("maxX", 16);
        assertTrue(CustomBlockProperties.of(CustomBlockModel.compile(storage, "test:block", 42, components)).collisionBoxesAt(0, 0, 0).isEmpty());
    }

    private static CompoundTag collisionBox(final float minX, final float minY, final float minZ,
                                             final float maxX, final float maxY, final float maxZ) {
        final CompoundTag box = new CompoundTag();
        box.putFloat("minX", minX);
        box.putFloat("minY", minY);
        box.putFloat("minZ", minZ);
        box.putFloat("maxX", maxX);
        box.putFloat("maxY", maxY);
        box.putFloat("maxZ", maxZ);
        return box;
    }

    @Test
    void retainsFlatCollisionBoundsUntilNativeVolumeQueries() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        for (int axis = 0; axis < 3; axis++) {
            final CompoundTag components = components("geometry.test", "ruby", "opaque");
            final CompoundTag shape = new CompoundTag();
            shape.putByte("enabled", (byte) 1);
            shape.put("origin", new ListTag<>(List.of(new FloatTag(-8), new FloatTag(0), new FloatTag(-8))));
            shape.put("size", new ListTag<>(List.of(new FloatTag(axis == 0 ? 0 : 16), new FloatTag(axis == 1 ? 0 : 16), new FloatTag(axis == 2 ? 0 : 16))));
            final CompoundTag collision = new CompoundTag();
            collision.putByte("enabled", (byte) 1);
            collision.put("boxes", new ListTag<>(List.of(collisionBox(0, 0, 0,
                    axis == 0 ? 0 : 16, axis == 1 ? 0 : 16, axis == 2 ? 0 : 16))));
            components.put("minecraft:collision_box", collision);
            components.put("minecraft:selection_box", shape);
            final var visual = CustomBlockModel.compile(storage, "test:block", 42, components);
            assertFalse(visual.collisionBoxes().isEmpty());
            assertTrue(CustomBlockProperties.of(visual).collisionBoxesAt(0, 0, 0).isEmpty());
            assertFalse(visual.selectionBoxes().isEmpty());
            assertTrue(CustomBlockProperties.of(visual).selectionBoxesAt(0, 0, 0).isEmpty());
            assertFalse(JsonParser.parseString(visual.modelJson()).getAsJsonObject().getAsJsonArray("elements").isEmpty());
        }
    }

    @Test
    void reflectsAndTransformsNativeSelectionCoordinates() {
        final CompoundTag selection = nativeSelection();
        assertEquals(List.of(new CustomBlockVisual.Box(0.125, 0.0625, 0.25, 0.375, 0.5625, 0.875)),
                selectionVisual(selection, null).selectionBoxes());
        final CompoundTag transform = unitScale();
        transform.putInt("RY", 1);
        assertEquals(List.of(new CustomBlockVisual.Box(0.24999997F, 0.0625F, 0.625F, 0.8749999F, 0.5625F, 0.875F)),
                selectionVisual(selection, transform).selectionBoxes());
    }

    @Test
    void clampsSelectionHeightToOneBlockAndPreservesFlatBounds() {
        final CompoundTag selection = nativeSelection();
        selection.put("origin", new ListTag<>(List.of(new FloatTag(-8), new FloatTag(16), new FloatTag(-8))));
        selection.put("size", new ListTag<>(List.of(new FloatTag(16), new FloatTag(16), new FloatTag(16))));
        final var visual = selectionVisual(selection, null);
        assertEquals(List.of(new CustomBlockVisual.Box(0, 1, 0, 1, 1, 1)), visual.selectionBoxes());
        assertTrue(CustomBlockProperties.of(visual).selectionBoxesAt(0, 64, 0).isEmpty());
    }

    @Test
    void defaultsShortAndNonFloatSelectionVectorsToZero() {
        final CompoundTag selection = nativeSelection();
        selection.put("origin", new ListTag<>(List.of(new FloatTag(2))));
        selection.put("size", new ListTag<>(List.of(new FloatTag(4))));
        assertEquals(List.of(new CustomBlockVisual.Box(0.125, 0, 0.5, 0.375, 0, 0.5)),
                selectionVisual(selection, null).selectionBoxes());
        selection.put("origin", new ListTag<>(List.of(new IntTag(2), new IntTag(1), new IntTag(-4))));
        selection.put("size", new ListTag<>(List.of(new IntTag(4), new IntTag(8), new IntTag(10))));
        assertEquals(List.of(new CustomBlockVisual.Box(0.5, 0, 0.5, 0.5, 0, 0.5)),
                selectionVisual(selection, null).selectionBoxes());
    }

    @Test
    void requiresByteEnabledAndBothSelectionVectors() {
        final CompoundTag selection = nativeSelection();
        selection.putByte("enabled", (byte) 0);
        assertTrue(selectionVisual(selection, null).selectionBoxes().isEmpty());
        selection.putInt("enabled", 1);
        assertTrue(selectionVisual(selection, null).selectionBoxes().isEmpty());
        selection.remove("enabled");
        assertTrue(selectionVisual(selection, null).selectionBoxes().isEmpty());
        selection.putByte("enabled", (byte) 1);
        selection.remove("origin");
        assertTrue(selectionVisual(selection, null).selectionBoxes().isEmpty());
    }

    private static CompoundTag nativeSelection() {
        final CompoundTag selection = new CompoundTag();
        selection.putByte("enabled", (byte) 1);
        selection.put("origin", new ListTag<>(List.of(new FloatTag(2), new FloatTag(1), new FloatTag(-4))));
        selection.put("size", new ListTag<>(List.of(new FloatTag(4), new FloatTag(8), new FloatTag(10))));
        return selection;
    }

    private static CustomBlockVisual selectionVisual(final CompoundTag selection, final CompoundTag transform) {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("geometry.test", "ruby", "opaque");
        components.put("minecraft:selection_box", selection);
        if (transform != null) {
            components.put("minecraft:transformation", transform);
        }
        return CustomBlockModel.compile(storage, "test:block", 42, components);
    }

    @Test
    void preservesLegacyBoundsWithoutPhysicalComponent() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("geometry.test", "ruby", "opaque");
        components.put("minecraft:transformation", new CompoundTag());
        final var visual = CustomBlockModel.compile(storage, "test:block", 42, components);
        final var unit = List.of(new CustomBlockVisual.Box(0, 0, 0, 1, 1, 1));
        assertEquals(unit, visual.collisionBoxes());
        assertEquals(unit, visual.selectionBoxes());
    }

    @Test
    void requiresIntegerQuarterTurnsForPhysicalBlockRotation() {
        final CompoundTag transform = unitScale();
        transform.putInt("RX", 1);
        assertEquals(new CustomBlockVisual.Box(0.125F, 0.12500003F, 0.0625F, 0.375F, 0.75F, 0.5625F),
                collisionVisual(transform).collisionBoxes().getFirst());
        transform.putFloat("RX", 0.5F);
        final var unchanged = new CustomBlockVisual.Box(0.125F, 0.0625F, 0.25F, 0.375F, 0.5625F, 0.875F);
        assertEquals(unchanged, collisionVisual(transform).collisionBoxes().getFirst());
        transform.putInt("RX", -1);
        assertEquals(unchanged, collisionVisual(transform).collisionBoxes().getFirst());
    }

    @Test
    void usesZeroForMissingAndNonFloatPhysicalScale() {
        final CompoundTag transform = unitScale();
        transform.remove("SX");
        assertTrue(CustomBlockProperties.of(collisionVisual(transform)).collisionBoxesAt(0, 64, 0).isEmpty());
        transform.putInt("SX", 1);
        assertTrue(CustomBlockProperties.of(collisionVisual(transform)).collisionBoxesAt(0, 64, 0).isEmpty());
    }

    @Test
    void preservesQuaternionAndPairedProjectionRoundingInPhysicalBounds() {
        final CompoundTag transform = unitScale();
        transform.putInt("RY", 1);
        assertEquals(new CustomBlockVisual.Box(0.24999997F, 0.0625F, 0.625F, 0.8749999F, 0.5625F, 0.875F),
                collisionVisual(transform).collisionBoxes().getFirst());
        transform.putInt("RX", 1);
        transform.putInt("RY", 2);
        assertEquals(new CustomBlockVisual.Box(0.625F, 0.12500003F, 0.4375F, 0.875F, 0.75F, 0.9375F),
                collisionVisual(transform).collisionBoxes().getFirst());
    }

    @Test
    void appliesScalePivotsAndTranslationBeforeWorldFloatRounding() {
        final CompoundTag transform = unitScale();
        transform.putFloat("TX", 0.1F);
        transform.putFloat("TY", 0.2F);
        transform.putFloat("TZ", 0.3F);
        transform.putFloat("SX", 0.5F);
        transform.putFloat("SY", 2F);
        transform.putFloat("SZ", -1F);
        transform.putFloat("SXP", 0.3F);
        transform.putFloat("SYP", 0.25F);
        transform.putFloat("SZP", -0.5F);
        final var properties = CustomBlockProperties.of(collisionVisual(transform));
        assertEquals(List.of(new CustomBlockVisual.Box(0.5625F, 63.575F, -0.575F, 0.6875F, 64.575F, 0.050000012F)),
                properties.cameraBoxesAt(0, 64, 0));
    }

    private static CompoundTag unitScale() {
        final CompoundTag transform = new CompoundTag();
        transform.putFloat("SX", 1F);
        transform.putFloat("SY", 1F);
        transform.putFloat("SZ", 1F);
        return transform;
    }

    private static CustomBlockVisual collisionVisual(final CompoundTag transform) {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("geometry.test", "ruby", "opaque");
        final CompoundTag collision = new CompoundTag();
        collision.putByte("enabled", (byte) 1);
        collision.put("boxes", new ListTag<>(List.of(collisionBox(2, 1, 4, 6, 9, 14))));
        components.put("minecraft:collision_box", collision);
        components.put("minecraft:transformation", transform);
        return CustomBlockModel.compile(storage, "test:block", 42, components);
    }

    @Test
    void preservesLegacyFullCubeBottomOrientationAndPhysicalProperties() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CustomBlockVisual modern = CustomBlockModel.compile(storage, "test:block", 1,
                components("minecraft:geometry.full_block", "ruby", "opaque"));
        for (String identifier : List.of("minecraft:geometry.full_block_v1", "geometry.full_block_v1")) {
            final CompoundTag components = components(identifier, "ruby", "opaque");
            for (boolean simple : new boolean[]{false, true}) {
                if (simple) {
                    components.putString("minecraft:geometry", identifier);
                }
                final CustomBlockVisual legacy = CustomBlockModel.compile(storage, "test:block", 1, components);
                assertNotNull(legacy);
                assertEquals(modern.collisionBoxes(), legacy.collisionBoxes());
                assertEquals(modern.selectionBoxes(), legacy.selectionBoxes());
                assertEquals(modern.occluding(), legacy.occluding());
                final JsonObject legacyModel = JsonParser.parseString(legacy.modelJson()).getAsJsonObject();
                final JsonObject modernModel = JsonParser.parseString(modern.modelJson()).getAsJsonObject();
                final JsonObject legacyFaces = legacyModel.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
                assertEquals(180, legacyFaces.getAsJsonObject("down").remove("rotation").getAsInt());
                assertEquals(modernModel, legacyModel);
            }
        }
    }

    @Test
    void preservesNetworkLightFilteringAndEmission() throws Exception {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        for (final String component : new String[]{"minecraft:block_light_filter", "minecraft:light_dampening"}) {
            for (final int filter : new int[]{0, 2, 15}) {
                for (final int emission : new int[]{0, 12, 15}) {
                    final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
                    final CompoundTag filtering = new CompoundTag();
                    filtering.putByte("lightLevel", (byte) filter);
                    components.put(component, filtering);
                    final CompoundTag emitting = new CompoundTag();
                    emitting.putByte("emission", (byte) emission);
                    components.put("minecraft:light_emission", emitting);
                    final var buffer = Unpooled.buffer();
                    try {
                        BedrockTypes.NETWORK_TAG.write(buffer, components);
                        final CompoundTag decoded = (CompoundTag) BedrockTypes.NETWORK_TAG.read(buffer);
                        final CustomBlockVisual visual = CustomBlockModel.compile(storage, "test:block", 1, decoded);
                        assertNotNull(visual);
                        assertEquals(filter, visual.lightDampening());
                        assertEquals(emission, visual.lightEmission());
                    } finally {
                        buffer.release();
                    }
                }
            }
        }
    }

    @Test
    void recognizedLightComponentsDefaultToZeroForMissingOrNonByteFields() throws Exception {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        for (final Tag field : new Tag[]{null, new IntTag(7), new FloatTag(7), new DoubleTag(7), new LongTag(7),
            new StringTag("7"), new ByteArrayTag(new byte[]{7}), new CompoundTag()}) {
            final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
            final CompoundTag emission = new CompoundTag();
            final CompoundTag dampening = new CompoundTag();
            if (field != null) {
                emission.put("emission", field.copy());
                dampening.put("lightLevel", field.copy());
            }
            components.put("minecraft:light_emission", emission);
            components.put("minecraft:light_dampening", dampening);
            final CustomBlockVisual visual = compileNetwork(storage, components);
            assertEquals(0, visual.lightEmission());
            assertEquals(0, visual.lightDampening());
        }
    }

    @Test
    void absentOrNonCompoundLightComponentsRetainFallbacks() throws Exception {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        for (final Tag component : new Tag[]{null, new ByteTag((byte) 7), new IntTag(7), new FloatTag(7),
            new StringTag("7"), new ByteArrayTag(new byte[]{7})}) {
            final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
            if (component != null) {
                components.put("minecraft:light_emission", component.copy());
                components.put("minecraft:light_dampening", component.copy());
            }
            final CustomBlockVisual visual = compileNetwork(storage, components);
            assertEquals(0, visual.lightEmission());
            assertEquals(15, visual.lightDampening());
        }
    }

    private static CustomBlockVisual compileNetwork(final ResourcePackStorage storage, final CompoundTag components) throws Exception {
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.NETWORK_TAG.write(buffer, components);
            final CustomBlockVisual visual = CustomBlockModel.compile(storage, "test:block", 1, (CompoundTag) BedrockTypes.NETWORK_TAG.read(buffer));
            assertNotNull(visual);
            return visual;
        } finally {
            buffer.release();
        }
    }

    @Test
    void resolvesLightPermutationsAndDefaultsWithoutMutatingBaseComponents() throws Exception {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag base = components("minecraft:geometry.full_block", "ruby", "opaque");
        final CustomBlockVisual defaultVisual = CustomBlockModel.compile(storage, "test:block", 1, base);
        assertEquals(15, defaultVisual.lightDampening());
        assertEquals(0, defaultVisual.lightEmission());
        final CompoundTag overlay = new CompoundTag();
        final CompoundTag filtering = new CompoundTag();
        filtering.putByte("lightLevel", (byte) 0);
        overlay.put("minecraft:block_light_filter", filtering);
        final CompoundTag emitting = new CompoundTag();
        emitting.putByte("emission", (byte) 12);
        overlay.put("minecraft:light_emission", emitting);
        final CompoundTag definition = new CompoundTag();
        definition.put("components", base);
        final ListTag<CompoundTag> permutations = new ListTag<>(CompoundTag.class);
        permutations.add(permutation("q.block_state('lit') == true", overlay));
        definition.put("permutations", permutations);
        final CustomBlockDefinition compiled = new CustomBlockDefinition(definition);
        final CompoundTag states = new CompoundTag();
        states.putByte("lit", (byte) 1);
        final CustomBlockVisual lit = CustomBlockModel.compile(storage, "test:block[lit=true]", 2, compiled.resolve(states));
        assertEquals(0, lit.lightDampening());
        assertEquals(12, lit.lightEmission());
        states.putByte("lit", (byte) 0);
        final CustomBlockVisual unlit = CustomBlockModel.compile(storage, "test:block[lit=false]", 3, compiled.resolve(states));
        assertEquals(defaultVisual.lightDampening(), unlit.lightDampening());
        assertEquals(defaultVisual.lightEmission(), unlit.lightEmission());
        states.putByte("lit", (byte) 1);
        final CompoundTag repeated = compiled.resolve(states);
        assertEquals(12, repeated.getCompoundTag("minecraft:light_emission").getNumberTag("emission").asInt());
        repeated.getCompoundTag("minecraft:light_emission").putInt("emission", 0);
        assertEquals(12, compiled.resolve(states).getCompoundTag("minecraft:light_emission").getNumberTag("emission").asInt());
    }

    @Test
    void classifiesActualPixelsAndRespectsPackPrecedence() {
        final BufferedImage pixels = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) {
            for (int x = 0; x < 2; x++) {
                pixels.setRGB(x, y, 0xFF123456);
            }
        }
        final ResourcePack opaque = pack(pixels);
        pixels.setRGB(1, 1, 0xFE123456);
        final ResourcePack partial = pack(pixels);
        final ResourcePackStorage overridden = new ResourcePackStorage(List.of(partial, opaque));
        final var textures = new CustomBlockTextures(overridden);
        assertFalse(textures.hasOpaquePixels(textures.get("ruby")));
        final ResourcePackStorage reverse = new ResourcePackStorage(List.of(opaque, partial));
        final var reversedTextures = new CustomBlockTextures(reverse);
        assertTrue(reversedTextures.hasOpaquePixels(reversedTextures.get("ruby")));
        assertFalse(textures.hasOpaquePixels(null));
        assertFalse(textures.hasOpaquePixels(new Content.LazyImage(new byte[]{1}, "png")));
    }

    @Test
    void resolvesEveryMatchingPermutationWithoutMutatingBaseComponents() throws Exception {
        final CompoundTag definition = new CompoundTag();
        definition.put("components", components("geometry.test", "ruby", "alpha_test"));
        final CompoundTag states = new CompoundTag();
        states.putString("part", "middle");
        states.putString("facing", "east");
        states.putByte("enabled", (byte) 1);
        final ListTag<CompoundTag> permutations = new ListTag<>(CompoundTag.class);
        final CompoundTag geometry = new CompoundTag();
        geometry.put("minecraft:geometry", geometry("geometry.middle"));
        permutations.add(permutation("q.block_state('part') == 'middle'", geometry));
        final CompoundTag transformation = new CompoundTag();
        final CompoundTag rotation = new CompoundTag();
        rotation.putInt("RY", 1);
        transformation.put("minecraft:transformation", rotation);
        permutations.add(permutation("query.block_property('facing') == 'east' && query.block_property('enabled') == true", transformation));
        final CompoundTag wrong = new CompoundTag();
        wrong.put("minecraft:geometry", geometry("geometry.wrong"));
        permutations.add(permutation("query.block_property('part') == 'left'", wrong));
        definition.put("permutations", permutations);

        final CompoundTag resolved = new CustomBlockDefinition(definition).resolve(states);
        assertEquals("geometry.middle", resolved.getCompoundTag("minecraft:geometry").getStringTag("identifier").getValue());
        assertEquals(1, resolved.getCompoundTag("minecraft:transformation").getIntTag("RY").asInt());
        assertEquals("geometry.test", definition.getCompoundTag("components").getCompoundTag("minecraft:geometry").getStringTag("identifier").getValue());
        assertNull(definition.getCompoundTag("components").get("minecraft:transformation"));
    }

    @Test
    void convertsBlockGeometryAndTransformsPhysicalBoundsInBlockUnits() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("geometry.test", "ruby", "alpha_test_single_sided");
        final CompoundTag collision = new CompoundTag();
        final CompoundTag box = new CompoundTag();
        box.putFloat("minX", 0);
        box.putFloat("minY", 0);
        box.putFloat("minZ", 0);
        box.putFloat("maxX", 8);
        box.putFloat("maxY", 8);
        box.putFloat("maxZ", 16);
        final ListTag<CompoundTag> boxes = new ListTag<>(CompoundTag.class);
        boxes.add(box);
        collision.putByte("enabled", (byte) 1);
        collision.put("boxes", boxes);
        components.put("minecraft:collision_box", collision);
        final CompoundTag transform = unitScale();
        transform.putInt("RY", 1);
        components.put("minecraft:transformation", transform);
        final CustomBlockVisual visual = CustomBlockModel.compile(storage, "test:bench[facing=east]", 123, components);
        assertNotNull(visual);
        final var model = JsonParser.parseString(visual.modelJson()).getAsJsonObject();
        assertEquals(1, model.getAsJsonArray("elements").size());
        assertEquals(123, visual.javaState());
        assertEquals("ruby", visual.terrainTexture());
        final var bounds = visual.collisionBoxes().get(0);
        assertEquals(0, bounds.minX(), 1E-8);
        assertEquals(1, bounds.maxX(), 1E-8);
        assertEquals(0.5, bounds.minZ(), 1E-8);
        assertEquals(1, bounds.maxZ(), 1E-8);
        assertEquals(0.5, bounds.maxY(), 1E-8);
        assertFalse(visual.occluding());
        assertParticleTexture(model);
        assertThrows(UnsupportedOperationException.class, () -> visual.collisionBoxes().clear());
    }

    @Test
    void scalesQuarterTurnedCubesAlongTheirTurnedAxesAndRejectsShear() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final var geometry = storage.getModels().blockModels().get("geometry.test").getParents().get(0);
        geometry.getRotation().set(0, 90, 0);
        final CompoundTag components = components("geometry.test", "ruby", "opaque");
        final CompoundTag transform = unitScale();
        transform.putFloat("SX", 0.5F);
        components.put("minecraft:transformation", transform);
        final var visual = CustomBlockModel.compile(storage, "test:bench", 1, components);
        assertNotNull(visual);
        final JsonObject element = JsonParser.parseString(visual.modelJson()).getAsJsonObject().getAsJsonArray("elements").get(0).getAsJsonObject();
        // The 16x8x16 cube turned a quarter about Y stays 16 wide along its local X, which now lies on world Z.
        // World X scaling therefore shrinks its local Z extent to 8.
        assertEquals(16, element.getAsJsonArray("to").get(0).getAsDouble() - element.getAsJsonArray("from").get(0).getAsDouble(), 1E-6);
        assertEquals(8, element.getAsJsonArray("to").get(1).getAsDouble() - element.getAsJsonArray("from").get(1).getAsDouble(), 1E-6);
        assertEquals(8, element.getAsJsonArray("to").get(2).getAsDouble() - element.getAsJsonArray("from").get(2).getAsDouble(), 1E-6);
        geometry.getRotation().set(0, 30, 0);
        assertThrows(IllegalArgumentException.class, () -> CustomBlockModel.compile(storage, "test:bench", 1, components));
        transform.putFloat("SZ", 0.5F);
        assertNotNull(CustomBlockModel.compile(storage, "test:bench", 1, components));
    }

    @Test
    void exportsBlendMaterialAndKeepsOpaqueFullCubeOcclusion() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final var opaque = CustomBlockModel.compile(storage, "test:block", 1, components("minecraft:geometry.full_block", "ruby", "alpha_test"));
        assertTrue(opaque.occluding());
        final var blend = CustomBlockModel.compile(storage, "test:block", 2, components("minecraft:geometry.full_block", "ruby", "blend"));
        assertFalse(blend.occluding());
        for (final var visual : List.of(opaque, blend)) {
            assertParticleTexture(JsonParser.parseString(visual.modelJson()).getAsJsonObject());
        }
        final var binding = JsonParser.parseString(blend.modelJson()).getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("down");
        assertTrue(binding.get("force_translucent").getAsBoolean());
        assertEquals("viabedrock:block/custom/slot_2/all", binding.get("sprite").getAsString());
    }

    @Test
    void preservesPerFaceMaterialsAndLegacyBlockTextures() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        final CompoundTag west = new CompoundTag();
        west.putString("texture", "gold");
        components.getCompoundTag("minecraft:material_instances").put("west", west);
        final var visual = CustomBlockModel.compile(storage, "test:block", 12, components);
        assertEquals("gold", visual.textures().get("west"));
        assertEquals("ruby", visual.textures().get("all"));
        final var model = JsonParser.parseString(visual.modelJson()).getAsJsonObject();
        assertEquals("viabedrock:block/custom/slot_12/west", model.getAsJsonObject("textures").get("west").getAsString());
        assertEquals("viabedrock:block/custom/slot_12/all", model.getAsJsonObject("textures").get("north").getAsString());

        final var legacy = CustomBlockModel.compile(storage, "test:legacy[unused=1]", 13, new CompoundTag());
        assertNotNull(legacy);
        assertEquals("gold", legacy.textures().get("up"));
        assertEquals("ruby", legacy.textures().get("side"));
    }

    @Test
    void partitionsFaceDimmingWithoutChangingGeometryOrLightEmission() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        final CompoundTag west = new CompoundTag();
        west.putString("texture", "gold");
        west.putByte("face_dimming", (byte) 0);
        components.getCompoundTag("minecraft:material_instances").put("west", west);
        final var visual = CustomBlockModel.compile(storage, "test:block", 12, components);
        final var elements = JsonParser.parseString(visual.modelJson()).getAsJsonObject().getAsJsonArray("elements");
        assertEquals(2, elements.size());
        final var shaded = elements.get(0).getAsJsonObject();
        final var unshaded = elements.get(1).getAsJsonObject();
        assertEquals(5, shaded.getAsJsonObject("faces").size());
        assertEquals(1, unshaded.getAsJsonObject("faces").size());
        assertTrue(unshaded.getAsJsonObject("faces").has("west"));
        assertFalse(shaded.has("shade_direction_override"));
        assertEquals("up", unshaded.get("shade_direction_override").getAsString());
        assertEquals(shaded.get("from"), unshaded.get("from"));
        assertEquals(shaded.get("to"), unshaded.get("to"));
        assertEquals(shaded.get("rotation"), unshaded.get("rotation"));
        assertTrue(visual.occluding());
        assertEquals(0, visual.lightEmission());

        components.getCompoundTag("minecraft:material_instances").getCompoundTag("*").putByte("face_dimming", (byte) 0);
        final var allUnshaded = CustomBlockModel.compile(storage, "test:block", 12, components);
        final var allElements = JsonParser.parseString(allUnshaded.modelJson()).getAsJsonObject().getAsJsonArray("elements");
        assertEquals(1, allElements.size());
        assertEquals(6, allElements.get(0).getAsJsonObject().getAsJsonObject("faces").size());
    }

    @Test
    void decodesSerializedFaceDimmingFromPackedBoolsBitZero() {
        // Protocol 2225 BDS definitions carry packed_bools 5 (enabled) or 4 (disabled) and no face_dimming field.
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        for (byte packed : new byte[]{4, 5}) {
            final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
            final CompoundTag material = components.getCompoundTag("minecraft:material_instances").getCompoundTag("*");
            material.putFloat("ambient_occlusion", 1F);
            material.putByte("packed_bools", packed);
            final var visual = CustomBlockModel.compile(storage, "test:packed", 12, components);
            final var elements = JsonParser.parseString(visual.modelJson()).getAsJsonObject().getAsJsonArray("elements");
            assertEquals(1, elements.size());
            final var element = elements.get(0).getAsJsonObject();
            assertEquals(6, element.getAsJsonObject("faces").size());
            assertEquals(packed == 4, element.has("shade_direction_override"));
            for (var face : element.getAsJsonObject("faces").entrySet()) {
                final var lighting = net.raphimc.viabedrock.api.model.CustomBlockLighting.fromJson(face.getValue().getAsJsonObject()
                        .getAsJsonObject(net.raphimc.viabedrock.api.model.CustomBlockLighting.KEY));
                assertEquals(packed == 5, lighting.faceDimming());
                assertEquals(1F, lighting.ambientOcclusion());
            }
        }
    }

    @Test
    void retainsIndependentFaceExponentsWithMixedAmbientOcclusion() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        final List<String> directions = List.of("down", "up", "north", "south", "west", "east");
        final float[] exponents = {0F, 0.25F, 0.5F, 1F, 2F, 10F};
        for (int index = 0; index < directions.size(); index++) {
            final CompoundTag material = components.getCompoundTag("minecraft:material_instances").getCompoundTag("*").copy();
            material.putFloat("ambient_occlusion", exponents[index]);
            material.putByte("face_dimming", (byte) (index % 2));
            components.getCompoundTag("minecraft:material_instances").put(directions.get(index), material);
        }
        final var visual = CustomBlockModel.compile(storage, "test:mixed", 12, components);
        final var model = JsonParser.parseString(visual.modelJson()).getAsJsonObject();
        assertTrue(model.get("ambientocclusion").getAsBoolean());
        int faceCount = 0;
        for (var element : model.getAsJsonArray("elements")) {
            for (var face : element.getAsJsonObject().getAsJsonObject("faces").entrySet()) {
                final int index = directions.indexOf(face.getKey());
                final var lighting = net.raphimc.viabedrock.api.model.CustomBlockLighting.fromJson(face.getValue().getAsJsonObject()
                        .getAsJsonObject(net.raphimc.viabedrock.api.model.CustomBlockLighting.KEY));
                assertEquals(exponents[index], lighting.ambientOcclusion());
                assertEquals(index % 2 != 0, lighting.faceDimming());
                faceCount++;
            }
        }
        assertEquals(6, faceCount);
        assertEquals(0, visual.lightEmission());
        assertTrue(visual.occluding());
        assertEquals(0F, components.getCompoundTag("minecraft:material_instances").getCompoundTag("down").getFloat("ambient_occlusion"));
    }

    @Test
    void rejectsInvalidMaterialExponentsBeforeExport() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final CompoundTag components = components("minecraft:geometry.full_block", "ruby", "opaque");
        for (float exponent : new float[]{-1F, 10.01F, Float.NaN, Float.POSITIVE_INFINITY}) {
            components.getCompoundTag("minecraft:material_instances").getCompoundTag("*").putFloat("ambient_occlusion", exponent);
            assertNull(CustomBlockModel.compile(storage, "test:invalid", 12, components));
        }
    }

    @Test
    void usesVanillaSpritesWhenServersOmitKnownVanillaAssets() {
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB))));
        final var visual = CustomBlockModel.compile(storage, "test:vanilla", 14,
                components("minecraft:geometry.full_block", "mushroom_block_skin_red", "opaque"));
        assertNotNull(visual);
        final var model = JsonParser.parseString(visual.modelJson()).getAsJsonObject();
        assertEquals("minecraft:block/red_mushroom_block", model.getAsJsonObject("textures").get("west").getAsString());
        assertTrue(visual.occluding());
        assertNull(CustomBlockModel.compile(storage, "test:missing", 15,
                components("minecraft:geometry.full_block", "missing_custom_texture", "opaque")));
    }

    @Test
    void resolvesEveryBooleanFaceCombination() throws Exception {
        final List<String> faces = List.of("up", "west", "east", "south", "down", "north");
        final CompoundTag definition = new CompoundTag();
        final ListTag<CompoundTag> permutations = new ListTag<>(CompoundTag.class);
        for (int mask = 0; mask < 64; mask++) {
            final StringBuilder condition = new StringBuilder();
            final CompoundTag overlay = new CompoundTag();
            overlay.putInt("face_mask", mask);
            for (int bit = 0; bit < faces.size(); bit++) {
                if (bit > 0) {
                    condition.append("&&");
                }
                if ((mask & (1 << bit)) == 0) {
                    condition.append('!');
                }
                condition.append("q.block_state('").append(faces.get(bit)).append("')");
            }
            permutations.add(permutation(condition.toString(), overlay));
        }
        definition.put("permutations", permutations);
        final CustomBlockDefinition compiled = new CustomBlockDefinition(definition);
        for (int mask = 0; mask < 64; mask++) {
            final CompoundTag states = new CompoundTag();
            for (int bit = 0; bit < faces.size(); bit++) {
                states.putByte(faces.get(bit), (byte) ((mask >>> bit) & 1));
            }
            assertEquals(mask, compiled.resolve(states).getIntTag("face_mask").asInt());
        }
    }

    @Test
    void convertsTextureAlphaAccordingToTheMaterialWithoutMutatingSource() {
        final BufferedImage pixels = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        pixels.setRGB(0, 0, 0x7F123456);
        pixels.setRGB(1, 0, 0x80123456);
        final ResourcePackStorage storage = new ResourcePackStorage(List.of(pack(pixels)));
        final var texture = new CustomBlockTextures(storage).get("ruby");
        final var cutout = CustomBlockResourceRewriter.materialTexture(texture, "alpha_test");
        assertEquals(0, cutout.getRGB(0, 0) >>> 24);
        assertEquals(255, cutout.getRGB(1, 0) >>> 24);
        assertEquals(255, CustomBlockResourceRewriter.materialTexture(texture, "opaque").getRGB(0, 0) >>> 24);
        assertEquals(127, CustomBlockResourceRewriter.materialTexture(texture, "blend").getRGB(0, 0) >>> 24);
        assertEquals(127, texture.getImage().getRGB(0, 0) >>> 24);
    }

    private static void assertParticleTexture(final JsonObject model) {
        final var textures = model.getAsJsonObject("textures");
        final var particle = textures.get("particle");
        assertNotNull(particle);
        assertTrue(textures.entrySet().stream().filter(entry -> !entry.getKey().equals("particle"))
                .map(entry -> entry.getValue().isJsonObject() ? entry.getValue().getAsJsonObject().get("sprite") : entry.getValue())
                .anyMatch(particle::equals));
    }

    private static CompoundTag permutation(final String condition, final CompoundTag components) {
        final CompoundTag result = new CompoundTag();
        result.putString("condition", condition);
        result.put("components", components);
        return result;
    }

    private static CompoundTag geometry(final String identifier) {
        final CompoundTag result = new CompoundTag();
        result.putString("identifier", identifier);
        return result;
    }

    private static CompoundTag components(final String geometry, final String texture, final String method) {
        final CompoundTag material = new CompoundTag();
        material.putString("texture", texture);
        material.putString("render_method", method);
        final CompoundTag materials = new CompoundTag();
        materials.put("*", material);
        final CompoundTag result = new CompoundTag();
        result.put("minecraft:material_instances", materials);
        result.put("minecraft:geometry", geometry(geometry));
        return result;
    }

    private static ResourcePack pack(final BufferedImage pixels) {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"test\"}}");
        content.putString("textures/terrain_texture.json", "{\"texture_data\":{\"ruby\":{\"textures\":\"textures/blocks/ruby\"},\"gold\":{\"textures\":\"textures/blocks/gold\"}}}");
        content.putPngImage("textures/blocks/ruby.png", pixels);
        content.putPngImage("textures/blocks/gold.png", pixels);
        content.putString("blocks.json", "{\"format_version\":\"1.1.0\",\"test:legacy\":{\"textures\":{\"side\":\"ruby\",\"up\":\"gold\",\"down\":\"ruby\"}}}");
        content.putString("models/blocks/test.json", "{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":{\"identifier\":\"geometry.test\",\"texture_width\":64,\"texture_height\":64},\"bones\":[{\"name\":\"root\",\"pivot\":[0,0,0],\"cubes\":[{\"origin\":[-8,0,-8],\"size\":[16,8,16],\"uv\":[0,0]}]}]}]}");
        return new ResourcePack(content);
    }

}
