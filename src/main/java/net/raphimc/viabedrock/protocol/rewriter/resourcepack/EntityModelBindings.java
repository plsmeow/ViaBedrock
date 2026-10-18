/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import org.cube.converter.data.bedrock.BedrockEntityData;
import org.cube.converter.data.bedrock.controller.BedrockRenderController;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Conservative model and texture pairs reachable through an actor's render controllers. */
final class EntityModelBindings {

    private static final Pattern ARRAY = Pattern.compile("(?i)(array\\.[a-z0-9_.]+)\\[(.+)]");
    private static final Pattern QUERY = Pattern.compile("(?i)(?:query|q)\\.(variant|skin_id|mark_variant)");
    private static final Pattern PROPERTY = Pattern.compile("(?i)(?:query|q)\\.property\\((['\"])([a-z0-9_:.-]+)\\1\\)");

    static Set<Binding> collect(final BedrockEntityData entity, final Function<String, BedrockRenderController> controllers) {
        final Set<Binding> result = new LinkedHashSet<>();
        if (entity.getControllers().isEmpty()) {
            return all(entity);
        }
        for (final var reference : entity.getControllers()) {
            final BedrockRenderController controller = controllers.apply(reference.identifier());
            if (controller == null || controller.textureExpressions().isEmpty()) {
                return all(entity);
            }
            final Selection geometry = select(controller.geometryExpression(), "geometry.", controller.geometries(), entity.getGeometries());
            if (geometry == null) {
                return all(entity);
            }
            for (final String expression : controller.textureExpressions()) {
                final Selection texture = select(expression, "texture.", controller.textures(), entity.getTextures());
                if (texture == null) {
                    return all(entity);
                }
                if (geometry.query != null && geometry.query.equals(texture.query) && geometry.aliases.size() == texture.aliases.size()) {
                    // Only stable query reads correlate. Equal random or stateful expressions need independent combinations.
                    for (int index = 0; index < geometry.aliases.size(); index++) {
                        result.add(new Binding(geometry.aliases.get(index), texture.aliases.get(index)));
                    }
                } else {
                    addAll(result, geometry.aliases, texture.aliases);
                }
            }
        }
        return result;
    }

    private static Selection select(final String expression, final String prefix, final List<BedrockRenderController.Array> arrays,
                                    final Map<String, String> aliases) {
        final String value = expression.trim();
        final String direct = alias(value, prefix, aliases);
        if (direct != null) {
            return new Selection(List.of(direct), null);
        }
        final var match = ARRAY.matcher(value);
        if (!match.matches()) {
            return null;
        }
        for (final var array : arrays) {
            if (!array.name().equalsIgnoreCase(match.group(1)) || array.values().isEmpty()) {
                continue;
            }
            final List<String> selected = new ArrayList<>();
            for (final String element : array.values()) {
                final String name = alias(element.trim(), prefix, aliases);
                if (name == null) {
                    return null;
                }
                selected.add(name);
            }
            return new Selection(selected, stableQuery(match.group(2)));
        }
        return null;
    }

    private static String alias(final String value, final String prefix, final Map<String, String> aliases) {
        if (!value.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return null;
        }
        final String name = value.substring(prefix.length());
        String selected = null;
        for (final String key : aliases.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                if (selected != null) {
                    return null;
                }
                selected = key;
            }
        }
        return selected;
    }

    private static String stableQuery(final String expression) {
        final String value = expression.replaceAll("\\s+", "");
        final var query = QUERY.matcher(value);
        if (query.matches()) {
            return query.group(1).toLowerCase(Locale.ROOT);
        }
        final var property = PROPERTY.matcher(value);
        // Preserve the property name's case, even though Molang identifiers are case-insensitive.
        return property.matches() ? "property:" + property.group(2) : null;
    }

    private static Set<Binding> all(final BedrockEntityData entity) {
        final Set<Binding> result = new LinkedHashSet<>();
        addAll(result, entity.getGeometries().keySet(), entity.getTextures().keySet());
        return result;
    }

    private static void addAll(final Set<Binding> result, final Iterable<String> geometries, final Iterable<String> textures) {
        for (final String geometry : geometries) {
            for (final String texture : textures) {
                result.add(new Binding(geometry, texture));
            }
        }
    }

    private EntityModelBindings() {
    }

    record Binding(String geometry, String texture) {
    }

    private record Selection(List<String> aliases, String query) {
    }

}
