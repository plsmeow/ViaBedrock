/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import net.raphimc.viabedrock.api.model.CustomBlockOffset;
import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.libs.gson.*;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.model.CustomBlockCulling;
import net.raphimc.viabedrock.api.model.CustomBlockLighting;
import net.raphimc.viabedrock.api.util.JsonUtil;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;

import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Comparator;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;
import org.cube.converter.util.element.Direction;
import org.cube.converter.model.element.Parent;

/** Compiles static Bedrock block components in block units, without item-display fitting. */
public final class CustomBlockModel {

    public static final String EXTENDED_BOUNDS = "viabedrock_extended_bounds";
    public static final float MAX_COORDINATE = 1024F;

    private CustomBlockModel() {
    }

    public static CustomBlockVisual compile(final ResourcePackStorage storage, final String state, final int javaState, final CompoundTag components) {
        return compile(storage, new CustomBlockTextures(storage), state, javaState, components);
    }

    public static CustomBlockVisual compile(final ResourcePackStorage storage, final CustomBlockTextures textures, final String state,
                                            final int javaState, final CompoundTag components) {
        return new Compiler(storage, textures).compile(state, javaState, components);
    }

    private static CustomBlockVisual compile(final ResourcePackStorage storage, final CustomBlockTextures textures,
                                             final Map<BedrockGeometryModel, JsonObject> geometries, final String state,
                                             final int javaState, final CompoundTag components) {
        final Tag geometryTag = components.get("minecraft:geometry");
        String geometry = geometryTag instanceof StringTag name ? name.getValue()
                : geometryTag instanceof CompoundTag details && details.get("identifier") instanceof StringTag name ? name.getValue() : "";
        final Map<String, CompoundTag> materials = new LinkedHashMap<>();
        final CompoundTag instances = components.getCompoundTag("minecraft:material_instances");
        CompoundTag mappings = null;
        if (instances != null) {
            final CompoundTag defined = instances.get("materials") instanceof CompoundTag nested ? nested : instances;
            for (Map.Entry<String, Tag> entry : defined) {
                if (entry.getValue() instanceof CompoundTag material) {
                    materials.put(entry.getKey(), material);
                }
            }
            mappings = instances.getCompoundTag("mappings");
        } else {
            final String identifier = state.contains("[") ? state.substring(0, state.indexOf('[')) : state;
            final var legacy = storage.getBlocks().get(identifier);
            if (legacy != null) {
                for (Map.Entry<String, String> entry : legacy.textures().entrySet()) {
                    final CompoundTag material = new CompoundTag();
                    material.putString("texture", entry.getValue());
                    materials.put(entry.getKey(), material);
                }
                if (!materials.isEmpty() && geometry.isEmpty()) {
                    geometry = "minecraft:geometry.full_block";
                }
            }
        }
        final Map<Direction, String> textureIds = new LinkedHashMap<>();
        final Map<String, String> textureBindings = new LinkedHashMap<>();
        final Map<String, String> textureMethods = new LinkedHashMap<>();
        final Map<Direction, String> directionMethods = new LinkedHashMap<>();
        final Map<String, CustomBlockLighting> faceLighting = new LinkedHashMap<>();
        final Map<String, Boolean> visibleSprites = new LinkedHashMap<>();
        boolean opaque = true;
        boolean ao = false;
        String renderMethod = "opaque";
        for (Direction direction : Direction.values()) {
            final String face = direction.name().toLowerCase(java.util.Locale.ROOT);
            String key = materials.containsKey(face) ? face : materials.containsKey("side") && direction != Direction.UP && direction != Direction.DOWN ? "side" : "*";
            if (mappings != null && mappings.get(face) instanceof StringTag mapped) {
                key = mapped.getValue();
            }
            final CompoundTag material = materials.get(key);
            if (material == null || !(material.get("texture") instanceof StringTag texture)) {
                return null;
            }
            final String method = material.get("render_method") instanceof StringTag value ? value.getValue() : "opaque";
            final String pixels = pixelMethod(method);
            if (pixels == null) {
                return null;
            }
            final var image = textures.get(texture.getValue());
            final String vanillaTexture = image == null ? CustomBlockResourceRewriter.vanillaTexture(texture.getValue()) : null;
            if (image == null && vanillaTexture == null) {
                return null;
            }
            final String binding = key.equals("*") ? "all" : key;
            textureBindings.put(binding, texture.getValue());
            textureMethods.put(binding, pixels);
            textureIds.put(direction, image == null ? vanillaTexture : "viabedrock:block/custom/slot_" + javaState + '/' + binding);
            visibleSprites.put(textureIds.get(direction), textures.hasVisiblePixels(image, pixels));
            directionMethods.put(direction, method);
            final float exponent = material.get("ambient_occlusion") instanceof NumberTag value ? value.asFloat() : 1F;
            if (!Float.isFinite(exponent) || exponent < 0F || exponent > 10F) {
                return null;
            }
            faceLighting.put(face, new CustomBlockLighting(exponent, faceDimming(material)));
            opaque &= pixels.equals("opaque") || !pixels.equals("blend") && textures.hasOpaquePixels(image);
            ao |= exponent != 0F;
            if (pixels.equals("blend") || renderMethod.equals("opaque")) {
                renderMethod = pixels;
            }
        }
        final boolean legacyFullCube = geometry.equals("minecraft:geometry.full_block_v1") || geometry.equals("geometry.full_block_v1");
        final boolean fullCube = legacyFullCube || geometry.equals("minecraft:geometry.full_block") || geometry.equals("geometry.full_block");
        final boolean cross = geometry.equals("minecraft:geometry.cross") || geometry.equals("geometry.cross");
        final JsonObject model;
        if (fullCube) {
            model = fullCube(textureIds, legacyFullCube);
        } else if (cross) {
            model = cross(textureIds);
        } else {
            final BedrockGeometryModel bedrockModel = storage.getModels().blockModels().get(geometry);
            if (bedrockModel == null) {
                return null;
            }
            model = geometries.computeIfAbsent(bedrockModel, original -> geometry(original, textureIds)).deepCopy();
            final JsonObject bindings = model.getAsJsonObject("textures");
            for (final String key : List.copyOf(bindings.keySet())) {
                bindings.addProperty(key, textureIds.get(Direction.valueOf(key.toUpperCase(java.util.Locale.ROOT))));
            }
        }
        final JsonObject modelTextures = model.getAsJsonObject("textures");
        for (String key : List.copyOf(modelTextures.keySet())) {
            final String sprite = modelTextures.get(key).getAsString();
            final Direction direction = Direction.valueOf(key.toUpperCase(java.util.Locale.ROOT));
            if (pixelMethod(directionMethods.get(direction)).equals("blend")) {
                final JsonObject reference = new JsonObject();
                reference.addProperty("sprite", sprite);
                reference.addProperty("force_translucent", true);
                modelTextures.add(key, reference);
            }
        }
        modelTextures.addProperty("particle", textureIds.get(Direction.NORTH));
        model.addProperty("ambientocclusion", ao);
        final Transform transformation = new Transform(components.getCompoundTag("minecraft:transformation"));
        CustomBlockCullingCompiler.apply(storage, state, geometryTag, fullCube, model, transformation);
        transformModel(model, transformation);
        applyFaceMaterials(model, faceLighting, directionMethods);
        omitInvisibleFaces(model, visibleSprites);
        markExtendedBounds(model);
        final boolean occluding = fullCube && opaque && transformation.identity();
        return new CustomBlockVisual(state, javaState, textureBindings.values().iterator().next(), JsonUtil.sort(model, Comparator.naturalOrder()).toString(), renderMethod,
                boxes(components.getCompoundTag("minecraft:collision_box"), false, transformation),
                boxes(components.getCompoundTag("minecraft:selection_box"), true, transformation), occluding,
                byteLight(components, "minecraft:light_emission", "emission", 0),
                // Native 1.26.60.5 passes full sky light through a cross block that sets no dampening: a shaft
                // capped by one lights its floor like an open shaft. Dampening 15 left the planes near black.
                light(components, "minecraft:block_light_filter", "lightLevel",
                        byteLight(components, "minecraft:light_dampening", "lightLevel", cross ? 0 : 15)), textureBindings, textureMethods, CustomBlockOffset.fromComponent(components.getCompoundTag("minecraft:random_offset")));
    }

    private static void markExtendedBounds(final JsonObject model) {
        for (JsonElement value : model.getAsJsonArray("elements")) {
            final JsonObject element = value.getAsJsonObject();
            boolean extended = false;
            for (String key : List.of("from", "to")) {
                for (JsonElement coordinate : element.getAsJsonArray(key)) {
                    final double number = coordinate.getAsDouble();
                    if (!Double.isFinite(number) || Math.abs(number) > MAX_COORDINATE) {
                        throw new IllegalArgumentException("Custom block geometry exceeds supported bounds");
                    }
                    extended |= number < -16 || number > 32;
                }
            }
            if (extended) {
                element.addProperty(EXTENDED_BOUNDS, true);
            }
        }
    }

    private static void omitInvisibleFaces(final JsonObject model, final Map<String, Boolean> visibleSprites) {
        final JsonObject textures = model.getAsJsonObject("textures");
        final JsonArray elements = new JsonArray();
        for (JsonElement value : model.getAsJsonArray("elements")) {
            final JsonObject element = value.getAsJsonObject();
            final JsonObject faces = element.getAsJsonObject("faces");
            for (String direction : List.copyOf(faces.keySet())) {
                final String binding = faces.getAsJsonObject(direction).get("texture").getAsString();
                final JsonElement material = binding.startsWith("#") ? textures.get(binding.substring(1)) : new JsonPrimitive(binding);
                final String sprite = material instanceof JsonObject reference ? reference.get("sprite").getAsString() : material.getAsString();
                if (!visibleSprites.getOrDefault(sprite, true)) {
                    faces.remove(direction);
                }
            }
            if (!faces.isEmpty()) {
                elements.add(element);
            }
        }
        // Culling participation was compiled from the authored geometry before this pass.
        // Invisible materials still contribute their native voxel slices and physical boxes.
        model.add("elements", elements);
    }

    private static void addPlaneBackFaces(final JsonObject element, final Map<Direction, String> methods, final Set<String> authoredFaces) {
        final double[] from = point(element.getAsJsonArray("from"));
        final double[] to = point(element.getAsJsonArray("to"));
        final JsonObject faces = element.getAsJsonObject("faces");
        for (String name : List.copyOf(faces.keySet())) {
            final Direction direction = Direction.valueOf(name.toUpperCase(java.util.Locale.ROOT));
            final int axis = axis(direction);
            if (from[axis] != to[axis] || !doubleSided(methods.get(direction))) {
                continue;
            }
            final String opposite = opposite(direction);
            if (authoredFaces.contains(opposite)) {
                continue;
            }
            faces.add(opposite, backFace(faces.getAsJsonObject(name), direction, from, to));
        }
    }

    /**
     * Without back-face culling, each native quad of a solid cube is also visible from inside the cube, for example
     * through transparent pixels of the opposite face. Java draws one side per face, so each such face gains a flat
     * element on its own plane that faces the other way and keeps the face's lighting and culling data.
     */
    private static List<JsonObject> volumeBackFaces(final JsonObject element, final Map<Direction, String> methods) {
        final double[] from = point(element.getAsJsonArray("from"));
        final double[] to = point(element.getAsJsonArray("to"));
        final List<JsonObject> result = new ArrayList<>();
        for (Map.Entry<String, JsonElement> face : element.getAsJsonObject("faces").entrySet()) {
            final Direction direction = Direction.valueOf(face.getKey().toUpperCase(java.util.Locale.ROOT));
            final int axis = axis(direction);
            if (from[axis] == to[axis] || !doubleSided(methods.get(direction))) {
                continue;
            }
            final JsonObject back = element.deepCopy();
            final double plane = positive(direction) ? to[axis] : from[axis];
            back.getAsJsonArray("from").set(axis, new JsonPrimitive(plane));
            back.getAsJsonArray("to").set(axis, new JsonPrimitive(plane));
            final JsonObject faces = new JsonObject();
            faces.add(opposite(direction), backFace(face.getValue().getAsJsonObject(), direction, from, to));
            back.add("faces", faces);
            result.add(back);
        }
        return result;
    }

    private static JsonObject backFace(final JsonObject front, final Direction direction, final double[] from, final double[] to) {
        final JsonObject back = front.deepCopy();
        if (!back.has("uv")) {
            back.add("uv", defaultUv(direction, from, to));
        }
        final JsonArray uv = back.getAsJsonArray("uv");
        // Opposite Java faces traverse a plane in reverse. Keep the same
        // texel at each point instead of mirroring the authored image.
        final int coordinate = axis(direction) == 1 ? 1 : 0;
        final JsonElement start = uv.get(coordinate);
        uv.set(coordinate, uv.get(coordinate + 2));
        uv.set(coordinate + 2, start);
        if (back.has("rotation")) {
            back.addProperty("rotation", (360 - back.get("rotation").getAsInt()) % 360);
        }
        return back;
    }

    /** Java 26.3 derives these UVs from the element bounds when a face omits them. */
    private static JsonArray defaultUv(final Direction direction, final double[] from, final double[] to) {
        return switch (direction) {
            case DOWN -> vector(from[0], 16 - to[2], to[0], 16 - from[2]);
            case UP -> vector(from[0], from[2], to[0], to[2]);
            case NORTH -> vector(16 - to[0], 16 - to[1], 16 - from[0], 16 - from[1]);
            case SOUTH -> vector(from[0], 16 - to[1], to[0], 16 - from[1]);
            case WEST -> vector(from[2], 16 - to[1], to[2], 16 - from[1]);
            case EAST -> vector(16 - to[2], 16 - to[1], 16 - from[2], 16 - from[1]);
        };
    }

    private static int axis(final Direction direction) {
        return switch (direction) {
            case EAST, WEST -> 0;
            case UP, DOWN -> 1;
            case NORTH, SOUTH -> 2;
        };
    }

    private static boolean positive(final Direction direction) {
        return direction == Direction.EAST || direction == Direction.UP || direction == Direction.SOUTH;
    }

    private static String opposite(final Direction direction) {
        return switch (direction) {
            case EAST -> "west";
            case WEST -> "east";
            case UP -> "down";
            case DOWN -> "up";
            case NORTH -> "south";
            case SOUTH -> "north";
        };
    }

    /**
     * Protocol 2225 serializes the material's face dimming in bit 0 of packed_bools, without a face_dimming field.
     * Keep the explicit field for definitions that still carry it. Absent values default to dimming.
     */
    static boolean faceDimming(final CompoundTag material) {
        if (material.get("packed_bools") instanceof NumberTag packed) {
            return (packed.asInt() & 1) != 0;
        }
        return !(material.get("face_dimming") instanceof NumberTag value) || value.asInt() != 0;
    }

    /**
     * Returns the pixel treatment of a native render method, or null for an unknown method. The 1.26.60.5 schema
     * (0x14b28dfb0, text 0x14f800acc) registers eight methods (0x14993ab70). Double-sided draws opaque pixels without
     * back-face culling. The three "_to_opaque" methods match their base method near the camera and only turn opaque
     * in the distance, which Java block models cannot express.
     */
    static String pixelMethod(final String method) {
        return switch (method) {
            case "opaque", "double_sided" -> "opaque";
            case "blend", "blend_to_opaque" -> "blend";
            case "alpha_test", "alpha_test_to_opaque" -> "alpha_test";
            case "alpha_test_single_sided", "alpha_test_single_sided_to_opaque" -> "alpha_test_single_sided";
            default -> null;
        };
    }

    /** The native schema describes alpha_test and double_sided as disabling back-face culling; the others keep it. */
    static boolean doubleSided(final String method) {
        return method.equals("double_sided") || method.equals("alpha_test") || method.equals("alpha_test_to_opaque");
    }

    private static void applyFaceMaterials(final JsonObject model, final Map<String, CustomBlockLighting> faceLighting, final Map<Direction, String> methods) {
        final JsonArray elements = new JsonArray();
        for (JsonElement value : model.getAsJsonArray("elements")) {
            final JsonObject element = value.getAsJsonObject();
            final var authoredFaces = Set.copyOf(element.getAsJsonObject("faces").keySet());
            final JsonObject shadedFaces = new JsonObject();
            final JsonObject unshadedFaces = new JsonObject();
            for (Map.Entry<String, JsonElement> face : element.getAsJsonObject("faces").entrySet()) {
                final CustomBlockLighting lighting = faceLighting.get(face.getKey());
                face.getValue().getAsJsonObject().add(CustomBlockLighting.KEY, lighting.json());
                (lighting.faceDimming() ? shadedFaces : unshadedFaces).add(face.getKey(), face.getValue());
            }
            if (!shadedFaces.isEmpty()) {
                element.add("faces", shadedFaces);
                final List<JsonObject> volumeBackFaces = volumeBackFaces(element, methods);
                addPlaneBackFaces(element, methods, authoredFaces);
                elements.add(element);
                volumeBackFaces.forEach(elements::add);
            }
            if (!unshadedFaces.isEmpty()) {
                final JsonObject unshaded = element.deepCopy();
                unshaded.add("faces", unshadedFaces);
                // Java 26.3 replaces the old shade flag with a direction override.
                // Upward faces have no directional attenuation, without making them emissive.
                unshaded.addProperty("shade_direction_override", "up");
                final List<JsonObject> volumeBackFaces = volumeBackFaces(unshaded, methods);
                addPlaneBackFaces(unshaded, methods, authoredFaces);
                elements.add(unshaded);
                volumeBackFaces.forEach(elements::add);
            }
        }
        model.add("elements", elements);
    }

    private static int byteLight(final CompoundTag components, final String component, final String key, final int fallback) {
        if (!(components.get(component) instanceof CompoundTag value)) {
            return fallback;
        }
        // The native readers initialize recognized components to zero and accept only byte fields.
        return value.get(key) instanceof ByteTag number ? Math.clamp(number.asInt(), 0, 15) : 0;
    }

    private static int light(final CompoundTag components, final String component, final String key, final int fallback) {
        final CompoundTag value = components.getCompoundTag(component);
        return value != null && value.get(key) instanceof NumberTag number ? Math.max(0, Math.min(15, number.asInt())) : fallback;
    }

    private static JsonObject geometry(final BedrockGeometryModel original, final Map<Direction, String> textures) {
        final BedrockGeometryModel geometry = new BedrockGeometryModel(original.getIdentifier(), original.getTextureSize());
        final Map<String, Parent> bones = new LinkedHashMap<>();
        for (Parent parent : original.getParents()) {
            if (bones.putIfAbsent(parent.getName(), parent) != null) {
                throw new IllegalArgumentException("Duplicate geometry bone");
            }
            final Parent clone = parent.clone();
            // CubeConverter subtracts inflate from the origin but only adds it once to the size.
            // Bedrock inflation expands both faces; compensate on this block-only copy.
            clone.getCubes().values().forEach(cube -> cube.getSize().set(cube.getSize().add(cube.getInflate(), cube.getInflate(), cube.getInflate())));
            geometry.getParents().add(clone);
        }
        final JavaItemModel converted = geometry.toJavaItemModel(textures, RotationType.POST_1_21_11);
        final JsonObject model = converted.compile();
        final JsonArray groups = model.getAsJsonArray("groups");
        undoItemFit(model, converted.getScale());
        final JsonArray elements = model.getAsJsonArray("elements");
        int groupIndex = 0;
        for (Parent parent : converted.getParents()) {
            final JsonObject part = new JsonObject();
            final JsonArray cubes = new JsonArray();
            final JsonArray children = groups.get(groupIndex++).getAsJsonObject().getAsJsonArray("children");
            int emitted = 0;
            for (var entry : parent.getCubes().entrySet()) {
                if (entry.getValue().getUvMap().getUvMap().values().stream().noneMatch(java.util.Objects::nonNull)) {
                    continue;
                }
                final JsonObject element = elements.get(children.get(emitted++).getAsInt()).getAsJsonObject();
                element.addProperty("viabedrock_bone", parent.getName());
                element.addProperty("viabedrock_cube", entry.getKey());
                cubes.add(element);
            }
            part.add("elements", cubes);
            final var visited = new HashSet<String>();
            Parent bone = bones.get(parent.getName());
            // Child pivots are expressed in model coordinates. Apply the child first, then
            // its ancestors, to obtain the same root-to-child matrix product for each cube.
            while (bone != null) {
                if (!visited.add(bone.getName())) {
                    throw new IllegalArgumentException("Cyclic geometry bone hierarchy");
                }
                if (!bone.getRotation().isZero()) {
                    transformModel(part, new Transform(bone));
                }
                if (bone.getParent() == null || bone.getParent().isEmpty()) {
                    break;
                }
                bone = bones.get(bone.getParent());
                // Exported packs can retain a parent name after removing that bone.
                // The remaining chain still supplies its own model-space transforms.
            }
        }
        return model;
    }

    private static JsonObject fullCube(final Map<Direction, String> textureIds, final boolean legacyOrientation) {
        final JsonObject model = new JsonObject();
        final JsonObject textures = new JsonObject();
        for (Map.Entry<Direction, String> entry : textureIds.entrySet()) {
            textures.addProperty(entry.getKey().name().toLowerCase(java.util.Locale.ROOT), entry.getValue());
        }
        model.add("textures", textures);
        final JsonObject element = new JsonObject();
        element.add("from", vector(0, 0, 0));
        element.add("to", vector(16, 16, 16));
        final JsonObject faces = new JsonObject();
        for (String direction : List.of("down", "up", "north", "south", "west", "east")) {
            final JsonObject face = new JsonObject();
            face.addProperty("texture", "#" + direction);
            if (legacyOrientation && direction.equals("down")) {
                face.addProperty("rotation", 180);
            }
            faces.add(direction, face);
        }
        element.add("faces", faces);
        final JsonArray elements = new JsonArray();
        elements.add(element);
        model.add("elements", elements);
        return model;
    }

    /**
     * Bedrock's built-in plant cross: two vertical planes through the block's diagonals, ending 0.8 pixels from
     * each corner like the vanilla flower cross. Each plane is authored at its diagonal length because the later
     * rotation normalization keeps no rescale flag.
     */
    private static JsonObject cross(final Map<Direction, String> textureIds) {
        final JsonObject model = new JsonObject();
        final JsonObject textures = new JsonObject();
        textures.addProperty("north", textureIds.get(Direction.NORTH));
        model.add("textures", textures);
        final JsonArray elements = new JsonArray();
        for (int plane = 0; plane < 2; plane++) {
            final JsonObject element = new JsonObject();
            final double half = 7.2 * Math.sqrt(2);
            element.add("from", plane == 0 ? vector(8 - half, 0, 8) : vector(8, 0, 8 - half));
            element.add("to", plane == 0 ? vector(8 + half, 16, 8) : vector(8, 16, 8 + half));
            final JsonObject rotation = new JsonObject();
            rotation.add("origin", vector(8, 8, 8));
            rotation.addProperty("axis", "y");
            rotation.addProperty("angle", 45);
            element.add("rotation", rotation);
            final JsonObject faces = new JsonObject();
            for (String side : plane == 0 ? List.of("north", "south") : List.of("west", "east")) {
                final JsonObject face = new JsonObject();
                face.add("uv", plane == 0 ? vector(16, 0, 0, 16) : vector(0, 0, 16, 16));
                face.addProperty("texture", "#north");
                faces.add(side, face);
            }
            element.add("faces", faces);
            element.addProperty("viabedrock_bone", "cross");
            element.addProperty("viabedrock_cube", plane);
            elements.add(element);
        }
        model.add("elements", elements);
        return model;
    }

    private static void undoItemFit(final JsonObject model, final double scale) {
        for (JsonElement value : model.getAsJsonArray("elements")) {
            final JsonObject element = value.getAsJsonObject();
            element.remove("name");
            for (String key : List.of("from", "to")) {
                final double[] point = point(element.getAsJsonArray(key));
                element.add(key, vector((point[0] - 8) * scale + 8, point[1] * scale, (point[2] - 8) * scale + 8));
            }
            if (element.get("rotation") instanceof JsonObject rotation) {
                final double[] pivot = point(rotation.getAsJsonArray("origin"));
                rotation.add("origin", vector((pivot[0] - 8) * scale + 8, pivot[1] * scale, (pivot[2] - 8) * scale + 8));
            }
        }
        model.remove("groups");
    }

    static void transformModel(final JsonObject model, final Transform transform) {
        for (JsonElement value : model.getAsJsonArray("elements")) {
            final JsonObject element = value.getAsJsonObject();
            final double[] from = point(element.getAsJsonArray("from"));
            final double[] to = point(element.getAsJsonArray("to"));
            final double[] center = new double[]{(from[0] + to[0]) / 2, (from[1] + to[1]) / 2, (from[2] + to[2]) / 2};
            double[][] local = rotation(0, 0, 0);
            if (element.get("rotation") instanceof JsonObject rotation) {
                double x = 0;
                double y = 0;
                double z = 0;
                if (rotation.has("axis")) {
                    final double angle = rotation.get("angle").getAsDouble();
                    switch (rotation.get("axis").getAsString()) {
                        case "x" -> x = angle;
                        case "y" -> y = angle;
                        case "z" -> z = angle;
                        default -> throw new IllegalArgumentException("Unknown model rotation axis");
                    }
                } else {
                    x = number(rotation, "x", 0);
                    y = number(rotation, "y", 0);
                    z = number(rotation, "z", 0);
                }
                local = rotation(x, y, z);
                final double[] pivot = point(rotation.getAsJsonArray("origin"));
                final double[] relative = new double[]{center[0] - pivot[0], center[1] - pivot[1], center[2] - pivot[2]};
                final double[] rotated = apply(local, relative);
                for (int i = 0; i < 3; i++) {
                    center[i] = pivot[i] + rotated[i];
                }
            }
            final double[] positioned = transform.point(center);
            final double[] half = new double[]{(to[0] - from[0]) * transform.scale[0] / 2,
                (to[1] - from[1]) * transform.scale[1] / 2, (to[2] - from[2]) * transform.scale[2] / 2};
            double[][] shape = local;
            if (!transform.uniformScale() && !identity(local)) {
                // Native transforms every vertex. A box stays a box when the scaled local axes stay perpendicular,
                // for example a quarter turn or a turn about an axis whose two other scales match. Java elements
                // cannot shear, so other combinations still require mesh baking.
                shape = multiply(diagonal(transform.scale), local);
                for (int axis = 0; axis < 3; axis++) {
                    final double length = Math.sqrt(shape[0][axis] * shape[0][axis] + shape[1][axis] * shape[1][axis] + shape[2][axis] * shape[2][axis]);
                    if (!(length > 1E-12) || transform.scale[axis] <= 0) {
                        throw new IllegalArgumentException("Nonuniform scaling of a rotated cube requires mesh baking");
                    }
                    half[axis] = (to[axis] - from[axis]) * length / 2;
                    for (int row = 0; row < 3; row++) {
                        shape[row][axis] /= length;
                    }
                }
                for (int first = 0; first < 3; first++) {
                    for (int second = first + 1; second < 3; second++) {
                        final double dot = shape[0][first] * shape[0][second] + shape[1][first] * shape[1][second] + shape[2][first] * shape[2][second];
                        if (Math.abs(dot) > 1E-8) {
                            throw new IllegalArgumentException("Nonuniform scaling of a rotated cube requires mesh baking");
                        }
                    }
                }
            }
            element.add("from", vector(positioned[0] - half[0], positioned[1] - half[1], positioned[2] - half[2]));
            element.add("to", vector(positioned[0] + half[0], positioned[1] + half[1], positioned[2] + half[2]));
            final double[][] orientation = multiply(transform.rotation, shape);
            final JsonObject rotation = new JsonObject();
            rotation.add("origin", vector(positioned));
            final double y = Math.asin(Math.max(-1, Math.min(1, -orientation[2][0])));
            final double x = Math.abs(Math.cos(y)) > 1E-8 ? Math.atan2(orientation[2][1], orientation[2][2]) : 0;
            final double z = Math.abs(Math.cos(y)) > 1E-8 ? Math.atan2(orientation[1][0], orientation[0][0]) : Math.atan2(-orientation[0][1], orientation[1][1]);
            rotation.addProperty("x", Math.toDegrees(x));
            rotation.addProperty("y", Math.toDegrees(y));
            rotation.addProperty("z", Math.toDegrees(z));
            element.add("rotation", rotation);
        }
    }

    private static List<CustomBlockVisual.Box> boxes(final CompoundTag component, final boolean selection, final Transform transform) {
        if (component == null) {
            return List.of(new CustomBlockVisual.Box(0, 0, 0, 1, 1, 1));
        }
        if (selection) {
            final CustomBlockVisual.Box selected = NativeBlockSelection.decode(component);
            return selected == null ? List.of() : List.of(transform.physical.box(selected));
        }
        return NativeBlockCollision.decode(component, transform.physical);
    }

    private static double number(final CompoundTag tag, final String key, final double fallback) {
        return tag != null && tag.get(key) instanceof NumberTag number ? number.asDouble() : fallback;
    }

    private static double number(final JsonObject tag, final String key, final double fallback) {
        return tag.has(key) ? tag.get(key).getAsDouble() : fallback;
    }

    private static double[] point(final JsonArray array) {
        return new double[]{array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble()};
    }

    private static JsonArray vector(final double... values) {
        final JsonArray result = new JsonArray();
        for (double value : values) {
            result.add(Math.abs(value) < 1E-10 ? 0 : value);
        }
        return result;
    }

    private static double[][] rotation(final double xDegrees, final double yDegrees, final double zDegrees) {
        final double x = Math.toRadians(xDegrees);
        final double y = Math.toRadians(yDegrees);
        final double z = Math.toRadians(zDegrees);
        final double cx = Math.cos(x);
        final double sx = Math.sin(x);
        final double cy = Math.cos(y);
        final double sy = Math.sin(y);
        final double cz = Math.cos(z);
        final double sz = Math.sin(z);
        return new double[][]{{cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx},
            {sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx}, {-sy, cy * sx, cy * cx}};
    }

    private static boolean identity(final double[][] matrix) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                if (Math.abs(matrix[row][column] - (row == column ? 1 : 0)) > 1E-12) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double[][] diagonal(final double[] values) {
        return new double[][]{{values[0], 0, 0}, {0, values[1], 0}, {0, 0, values[2]}};
    }

    private static double[][] multiply(final double[][] a, final double[][] b) {
        final double[][] result = new double[3][3];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                for (int i = 0; i < 3; i++) {
                    result[row][column] += a[row][i] * b[i][column];
                }
            }
        }
        return result;
    }

    private static double[] apply(final double[][] matrix, final double[] point) {
        final double[] result = new double[3];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                result[row] += matrix[row][column] * point[column];
            }
        }
        return result;
    }

    /** Reuses unbound geometry only within one compilation pass. State-specific edits apply to copies. */
    public static final class Compiler {
        private final ResourcePackStorage storage;
        private final CustomBlockTextures textures;
        private final Map<BedrockGeometryModel, JsonObject> geometries = new IdentityHashMap<>();

        public Compiler(final ResourcePackStorage storage, final CustomBlockTextures textures) {
            this.storage = storage;
            this.textures = textures;
        }

        public CustomBlockVisual compile(final String state, final int javaState, final CompoundTag components) {
            return CustomBlockModel.compile(this.storage, this.textures, this.geometries, state, javaState, components);
        }
    }

    static final class Transform {
        private final NativeBlockTransform physical;
        private final double[] scale;
        private final double[] translation;
        private final double[] rotationPivot;
        private final double[] scalePivot;
        private final double[][] rotation;

        Transform(final CompoundTag tag) {
            this.physical = new NativeBlockTransform(tag);
            this.scale = new double[]{number(tag, "SX", 1), number(tag, "SY", 1), number(tag, "SZ", 1)};
            this.translation = new double[]{number(tag, "TX", 0) * 16, number(tag, "TY", 0) * 16, number(tag, "TZ", 0) * 16};
            this.rotationPivot = new double[]{8 + number(tag, "RXP", 0) * 16, 8 + number(tag, "RYP", 0) * 16, 8 + number(tag, "RZP", 0) * 16};
            this.scalePivot = new double[]{8 + number(tag, "SXP", 0) * 16, 8 + number(tag, "SYP", 0) * 16, 8 + number(tag, "SZP", 0) * 16};
            this.rotation = rotation(-number(tag, "RX", 0) * 90, -number(tag, "RY", 0) * 90, number(tag, "RZ", 0) * 90);
        }

        Transform(final Parent bone) {
            this.physical = new NativeBlockTransform(null);
            this.scale = new double[]{1, 1, 1};
            this.translation = new double[]{0, 0, 0};
            this.rotationPivot = new double[]{8 - bone.getPivot().getX(), bone.getPivot().getY(), 8 + bone.getPivot().getZ()};
            this.scalePivot = new double[]{0, 0, 0};
            this.rotation = rotation(-bone.getRotation().getX(), -bone.getRotation().getY(), bone.getRotation().getZ());
        }

        double[] point(final double[] point) {
            final double[] scaled = new double[3];
            for (int i = 0; i < 3; i++) {
                scaled[i] = (point[i] - this.scalePivot[i]) * this.scale[i] + this.scalePivot[i] - this.rotationPivot[i];
            }
            final double[] rotated = apply(this.rotation, scaled);
            for (int i = 0; i < 3; i++) {
                rotated[i] += this.rotationPivot[i] + this.translation[i];
            }
            return rotated;
        }

        CustomBlockCulling.Direction direction(final CustomBlockCulling.Direction direction) {
            final double[] normal = new double[3];
            normal[direction.axis()] = direction.positive() ? 1 : -1;
            final double[] transformed = apply(this.rotation, normal);
            for (var candidate : CustomBlockCulling.Direction.values()) {
                if (Math.abs(transformed[candidate.axis()] - (candidate.positive() ? 1 : -1)) < 1E-8) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Culling direction does not remain axis aligned");
        }

        boolean uniformScale() {
            return this.scale[0] == this.scale[1] && this.scale[1] == this.scale[2];
        }

        boolean identity() {
            return this.scale[0] == 1 && this.scale[1] == 1 && this.scale[2] == 1
                    && this.translation[0] == 0 && this.translation[1] == 0 && this.translation[2] == 0
                    && Math.abs(this.rotation[0][0] - 1) < 1E-8 && Math.abs(this.rotation[1][1] - 1) < 1E-8 && Math.abs(this.rotation[2][2] - 1) < 1E-8;
        }
    }

}
