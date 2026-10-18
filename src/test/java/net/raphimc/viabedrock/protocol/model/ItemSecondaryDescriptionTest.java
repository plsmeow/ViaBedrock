/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.resourcepack.definition.LanguageIntegerFormat;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemSecondaryDescriptionTest {

    @Test
    void retainedDescriptionsAndRawGameTypeUseTheirOwnOwners() throws Exception {
        final var registry = registry("minecraft:suspicious_stew");
        final var retained = new BedrockItem(registry.definition(30001), (short) 0, (byte) 1);
        retained.setAmount(0);
        final var context = ItemPrimaryNameTest.context(registry("minecraft:diamond_sword"), Map.of());
        final var user = context.user();
        final var entities = mock(EntityTracker.class);
        final var player = mock(ClientPlayerEntity.class);
        when(user.get(EntityTracker.class)).thenReturn(entities);
        when(entities.getClientPlayer()).thenReturn(player);
        final var session = user.get(GameSessionStorage.class);
        for (final GameType raw : GameType.values()) {
            when(player.gameType()).thenReturn(raw);
            for (final GameType fallback : GameType.values()) {
                when(session.getLevelGameType()).thenReturn(fallback);
                clearInvocations(session);
                final String text = context.items().itemSecondaryDescription(retained);
                final boolean effects = raw == GameType.Creative || raw == GameType.Default && fallback == GameType.Creative;
                assertEquals(context.items().itemSecondaryDescription(retained, effects), text);
                verify(session, times(raw == GameType.Undefined ? 0 : 1)).getLevelGameType();
            }
        }
        assertFalse(context.items().itemSecondaryDescription(retained, true).isEmpty());
        assertTrue(context.items().itemSecondaryDescription(new BedrockItem(30001), true).isEmpty());
        final var invalid = new CompoundTag();
        final var invalidEntries = new ListTag<>(ByteTag.class);
        invalidEntries.add(new ByteTag((byte) 1));
        invalid.put("ench", invalidEntries);
        retained.setTag(invalid);
        assertThrows(IllegalArgumentException.class, () -> context.items().itemSecondaryDescription(retained, false));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_SECONDARY_TEXT", matches = ".+")
    void matchesOriginalDefinitionOwnedSecondaryBytes() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_SECONDARY_TEXT")))), StandardCharsets.UTF_8)) {
            verifyDescriptions(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verifyDescriptions(final JsonObject fixture) throws Exception {
        final var auxiliary = BedrockItem.class.getDeclaredField("data");
        auxiliary.setAccessible(true);
        int count = 0;
        for (final var element : fixture.getAsJsonArray("groups")) {
            final var group = element.getAsJsonObject();
            final Map<String, String> translations = new HashMap<>();
            group.getAsJsonObject("translations").entrySet().forEach(entry -> translations.put(decode(entry.getKey()), decode(entry.getValue().getAsString())));
            final var context = ItemPrimaryNameTest.context(registry(group.get("identifier").getAsString()), translations);
            when(context.user().get(GameSessionStorage.class).getBedrockBaseGameVersion()).thenReturn(BaseGameVersion.parse(group.get("version").getAsString()));
            final var blocks = context.user().get(BlockStateRewriter.class);
            when(blocks.blockItemRecipeDescriptor(anyInt())).thenAnswer(call -> new BlockItemDescriptor(0, (short) (int) call.getArgument(0)));
            final var airData = new CompoundTag();
            airData.putString("name", "minecraft:air");
            final var air = BedrockBlockState.fromNbt(airData);
            when(blocks.blockItemState(eq("minecraft:air"), anyShort())).thenReturn(air);
            when(blocks.registeredRuntimeId(air)).thenReturn(70000);
            when(blocks.blockState(70000)).thenReturn(air);
            when(blocks.blockItemRecipeDescriptor(70000)).thenReturn(new BlockItemDescriptor(0, (short) 0));
            for (final var value : group.getAsJsonArray("rows")) {
                final var row = value.getAsJsonObject();
                final var item = new BedrockItem(30001);
                auxiliary.setShort(item, (short) row.get("rawAux").getAsInt());
                if (!row.get("blockAux").isJsonNull()) {
                    item.setBlockRuntimeId(row.get("blockAux").getAsInt() & 0xFFFF);
                }
                item.setTag(row.get("root").isJsonNull() ? null : (CompoundTag) tag(row.getAsJsonArray("root")));
                assertArrayEquals(HexFormat.of().parseHex(row.get("result").getAsString()),
                        NbtUtf8.encode(context.items().itemSecondaryDescription(item, row.get("creative").getAsBoolean())), row::toString);
                clearInvocations(context.items(), context.user(), blocks);
                count++;
            }
        }
        assertTrue(count > 0);
        return count;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_INTEGER_LABEL_FORMAT", matches = ".+")
    void matchesOriginalIntegerLabelFormatter() throws Exception {
        for (final var element : JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_INTEGER_LABEL_FORMAT")))).getAsJsonArray()) {
            final var row = element.getAsJsonObject();
            assertArrayEquals(HexFormat.of().parseHex(row.get("result").getAsString()), NbtUtf8.encode(LanguageIntegerFormat.format(
                    decode(row.get("format").getAsString()), row.get("value").getAsInt())), row::toString);
        }
    }

    private static ItemRegistry registry(final String identifier) {
        final var entries = new ArrayList<ItemEntry>();
        entries.add(new ItemEntry(identifier, 30001, false, ItemVersion.None, null));

        if (!identifier.equals("minecraft:arrow")) {
            entries.add(new ItemEntry("minecraft:arrow", 30002, false, ItemVersion.None, null));
        }
        entries.add(new ItemEntry("minecraft:snowball", 30003, false, ItemVersion.None, null));
        return new ItemRegistry(entries.toArray(ItemEntry[]::new));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Tag tag(final JsonArray field) {
        final var raw = field.get(1);
        return switch (field.get(0).getAsInt()) {
            case 1 -> new ByteTag((byte) raw.getAsInt());
            case 2 -> new ShortTag((short) raw.getAsInt());
            case 3 -> new IntTag(raw.getAsInt());
            case 8 -> new StringTag(decode(raw.getAsString()));
            case 9 -> {
                final var list = raw.getAsJsonArray();
                final Class type = switch (list.get(0).getAsInt()) {
                    case 1 -> ByteTag.class;
                    case 2 -> ShortTag.class;
                    case 3 -> IntTag.class;
                    case 8 -> StringTag.class;
                    case 9 -> ListTag.class;
                    case 10 -> CompoundTag.class;
                    default -> throw new IllegalArgumentException("Unsupported fixture list type");
                };
                final ListTag result = new ListTag(type);
                // Native negative controls can contain mixed children outside the wire-NBT domain.
                for (final var entry : list.get(1).getAsJsonArray()) {
                    result.getValue().add(tag(entry.getAsJsonArray()));
                }
                yield result;
            }
            case 10 -> {
                final var result = new CompoundTag();
                raw.getAsJsonObject().entrySet().forEach(entry -> result.put(entry.getKey(), tag(entry.getValue().getAsJsonArray())));
                yield result;
            }
            default -> throw new IllegalArgumentException("Unsupported description fixture tag");
        };
    }

    private static String decode(final String hex) {
        return NbtUtf8.decode(HexFormat.of().parseHex(hex));
    }

}
