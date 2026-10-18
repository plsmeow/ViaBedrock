/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Constructor-owned native factories, independent of advertised runtime-ID assignments. */
final class BuiltinItemFactories {

    private static final Map<String, Definition> FACTORIES = load();

    static Definition get(final String identifier) {
        return FACTORIES.get(identifier);
    }

    private static Map<String, Definition> load() {
        final String path = "/assets/viabedrock/data/bedrock/item_factories.json";
        try (var stream = BuiltinItemFactories.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing native item factories");
            }
            final var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (data.get("format").getAsInt() != 1 || data.get("protocol").getAsInt() != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalStateException("Native item factories do not match the target protocol");
            }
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
                    if (factories.putIfAbsent(identifier, new Definition(version, stacking, description, names.get(identifier), secondaryDescriptions.has(identifier)
                            ? SecondaryDescription.valueOf(secondaryDescriptions.get(identifier).getAsString()) : SecondaryDescription.COMMON, factory.get("creativeCategory").getAsInt())) != null) {
                        throw new IllegalStateException("Duplicate native item factory: " + identifier);
                    }
                }
            }
            return Map.copyOf(factories);
        } catch (final IOException error) {
            throw new IllegalStateException("Failed to load native item factories", error);
        }
    }

    enum SecondaryDescription {
        COMMON, POTION, ARROW, SHULKER, STEW, OMINOUS
    }

    private BuiltinItemFactories() { }

    record Definition(ItemVersion version, ItemStackingProperties stacking, String componentDescription, BuiltinItemName ordinaryName, SecondaryDescription secondaryDescription, int creativeCategory) { }

}
