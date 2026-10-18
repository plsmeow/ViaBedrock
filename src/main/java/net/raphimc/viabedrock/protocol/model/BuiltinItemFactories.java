/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Constructor-owned native factories, independent of advertised runtime-ID assignments. */
final class BuiltinItemFactories {

    private static final Data DATA = load();

    static boolean headBlock(final String identifier) {
        return identifier != null && DATA.headBlocks().contains(identifier);
    }

    static Definition get(final String identifier) {
        return DATA.factories().get(identifier);
    }

    static List<String> tags(final String identifier) {
        return DATA.tags().getOrDefault(identifier, List.of());
    }

    static Map<String, List<String>> registeredTags() {
        return DATA.registeredTags();
    }

    private static Data load() {
        final String path = "/assets/viabedrock/data/bedrock/item_factories.json";
        try (var stream = BuiltinItemFactories.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing native item factories");
            }
            final var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (data.get("format").getAsInt() != 1 || data.get("protocol").getAsInt() != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalStateException("Native item factories do not match the target protocol");
            }
            final var minimumVersions = data.getAsJsonObject("minimumBaseGameVersions");
            final var componentDescriptions = data.getAsJsonObject("componentDescriptions");
            final var ordinaryNames = data.getAsJsonObject("ordinaryNames");
            final var secondaryDescriptions = data.getAsJsonObject("secondaryDescriptions");
            final Map<String, BuiltinItemName> names = new HashMap<>();
            ordinaryNames.entrySet().forEach(entry -> names.put(entry.getKey(), new BuiltinItemName.Fixed(entry.getValue().getAsString())));
            data.getAsJsonObject("descriptorNames").entrySet().forEach(entry -> {
                final var definition = entry.getValue().getAsJsonObject();
                names.put(entry.getKey(), new BuiltinItemName.Descriptor(BuiltinItemName.Kind.valueOf(definition.get("kind").getAsString()),
                        definition.get("description").getAsString(), definition.get("variant").getAsInt()));
            });
            data.getAsJsonObject("blockNames").entrySet().forEach(entry -> {
                final var definition = entry.getValue().getAsJsonObject();
                names.put(entry.getKey(), new BuiltinItemName.Block(BuiltinItemName.BlockKind.valueOf(definition.get("kind").getAsString()),
                        definition.get("block").getAsString(), definition.has("description") ? definition.get("description").getAsString() : null,
                        definition.has("fallback") ? definition.get("fallback").getAsString() : null));
            });
            data.getAsJsonObject("potionNames").entrySet().forEach(entry ->
                    names.put(entry.getKey(), new BuiltinItemName.Potion(entry.getValue().getAsInt())));
            data.getAsJsonObject("arrowNames").entrySet().forEach(entry ->
                    names.put(entry.getKey(), new BuiltinItemName.Arrow(entry.getValue().getAsString())));
            data.getAsJsonArray("compoundNames").forEach(entry ->
                    names.put(entry.getAsString(), new BuiltinItemName.Compound()));
            final var equipment = data.getAsJsonObject("equipment");
            final var armorSlots = equipment.getAsJsonObject("armorSlots");
            final Set<String> offhand = identifiers(equipment.getAsJsonArray("offhand"));
            final Set<String> slotFour = identifiers(equipment.getAsJsonArray("slotFour"));
            final Set<String> headBlocks = identifiers(equipment.getAsJsonArray("headBlocks"));
            final var cooking = data.getAsJsonObject("cooking");
            final Set<String> food = identifiers(cooking.getAsJsonArray("food"));
            final Set<String> blocks = identifiers(cooking.getAsJsonArray("blocks"));
            final Set<String> replacements = identifiers(cooking.getAsJsonArray("replacementBlockItems"));
            final var blockAliases = cooking.getAsJsonObject("blockAliases");
            final Map<String, Definition> factories = new HashMap<>();
            for (final var element : data.getAsJsonArray("factories")) {
                final var factory = element.getAsJsonObject();
                final ItemVersion version = ItemVersion.getByValue(factory.get("version").getAsInt());
                final int maximum = factory.get("maximum").getAsInt();
                final boolean stackedByData = factory.get("stackedByData").getAsBoolean();
                final ItemStackingProperties stacking = switch (version) {
                    case DataDriven -> new ComponentItemStackingProperties(maximum, null, stackedByData, factory.get("damageable").getAsBoolean());
                    case Legacy -> new LegacyItemStackingProperties(maximum, stackedByData, factory.get("maximumDamage").getAsShort(),
                            factory.has("fixedMaximum") ? factory.get("fixedMaximum").getAsInt() : null,
                            factory.has("forcedSubtype") && factory.get("forcedSubtype").getAsBoolean());
                    default -> throw new IllegalStateException("Invalid native item factory version");
                };
                for (final var name : factory.getAsJsonArray("identifiers")) {
                    final String identifier = name.getAsString();
                    final String description = componentDescriptions.has(identifier) ? componentDescriptions.get(identifier).getAsString() : null;
                    final String block = blocks.contains(identifier) ? identifier
                            : blockAliases.has(identifier) ? blockAliases.get(identifier).getAsString() : null;
                    final var traits = new ItemCookingProperties(food.contains(identifier), block, replacements.contains(identifier));
                    if (factories.putIfAbsent(identifier, new Definition(version, minimumVersions.has(identifier)
                            ? BaseGameVersion.parse(minimumVersions.get(identifier).getAsString()) : BaseGameVersion.INVALID, stacking, description, names.get(identifier), secondaryDescriptions.has(identifier)
                            ? SecondaryDescription.valueOf(secondaryDescriptions.get(identifier).getAsString()) : SecondaryDescription.COMMON, factory.get("creativeCategory").getAsInt(), traits,
                            armorSlots.has(identifier) ? armorSlots.get(identifier).getAsInt() : null, slotFour.contains(identifier), offhand.contains(identifier))) != null) {
                        throw new IllegalStateException("Duplicate native item factory: " + identifier);
                    }
                }
            }
            return new Data(Map.copyOf(factories), headBlocks, tags(data.getAsJsonObject("constructorTags")),
                    tags(data.getAsJsonObject("registeredTags")));
        } catch (final IOException error) {
            throw new IllegalStateException("Failed to load native item factories", error);
        }
    }

    private static Set<String> identifiers(final JsonArray values) {
        final Set<String> identifiers = new HashSet<>();
        for (final var value : values) {
            if (!identifiers.add(value.getAsString())) {
                throw new IllegalStateException("Duplicate native item trait: " + value.getAsString());
            }
        }
        return Set.copyOf(identifiers);
    }

    private static Map<String, List<String>> tags(final JsonObject values) {
        final Map<String, List<String>> result = new HashMap<>();
        values.entrySet().forEach(entry -> result.put(entry.getKey(),
                entry.getValue().getAsJsonArray().asList().stream().map(value -> value.getAsString()).toList()));
        return Map.copyOf(result);
    }

    enum SecondaryDescription {
        COMMON, POTION, ARROW, SHULKER, STEW, OMINOUS
    }

    private BuiltinItemFactories() { }

    private record Data(Map<String, Definition> factories, Set<String> headBlocks, Map<String, List<String>> tags,
                        Map<String, List<String>> registeredTags) { }

    record Definition(ItemVersion version, BaseGameVersion minimumBaseGameVersion, ItemStackingProperties stacking, String componentDescription, BuiltinItemName ordinaryName, SecondaryDescription secondaryDescription, int creativeCategory, ItemCookingProperties cooking, Integer armorSlot, boolean slotFour, boolean offhand) { }

}
