/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.chunk.blockstate;

import com.viaversion.nbt.io.NBTIO;
import com.viaversion.nbt.limiter.TagLimiter;
import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class VanillaBlockStatesTest {

    @Test
    void omittedNetworkDefinitionsKeepLifeboatAirAndTerrainIdsAlignedWithNative() throws Exception {
        final var canonical = canonical();
        final var selected = VanillaBlockStates.forServer(canonical, new BlockProperties[0], conditionalRegistrations());
        final var runtime = new RuntimeBlockPalette(selected, false);
        assertEquals(22543, selected.size());
        assertEquals("minecraft:air", runtime.state(17713).namespacedIdentifier());
        assertEquals("minecraft:stone", runtime.state(3219).namespacedIdentifier());
        assertEquals(-1, runtime.identifier(BlockState.fromString("minecraft:red_shrub")));
        assertEquals(23960, canonical.size());
    }

    @Test
    void advertisedVanillaDefinitionsRetainTheBdsPaletteAndHashedIdentity() throws Exception {
        final var canonical = canonical();
        final List<BlockProperties> registrations = new ArrayList<>();
        try (var input = VanillaBlockStatesTest.class.getResourceAsStream("/assets/viabedrock/data/bedrock/data_driven_blocks.nbt");
             var data = new DataInputStream(new GZIPInputStream(input))) {
            final CompoundTag definitions = NBTIO.readTag(data, TagLimiter.create(8 << 20, 64), true, CompoundTag.class);
            for (final var entry : definitions) {
                registrations.add(new BlockProperties(entry.getKey(), (CompoundTag) entry.getValue()));
            }
        }
        final BlockProperties[] definitions = registrations.toArray(BlockProperties[]::new);
        final var selected = VanillaBlockStates.forServer(canonical, definitions, conditionalRegistrations());
        final var sequential = new RuntimeBlockPalette(selected, false);
        assertEquals(canonical, selected);
        assertEquals("minecraft:air", sequential.state(18894).namespacedIdentifier());
        assertEquals("minecraft:stone", sequential.state(3317).namespacedIdentifier());
        final var hashed = new RuntimeBlockPalette(selected, true);
        final var filteredHashed = new RuntimeBlockPalette(VanillaBlockStates.forServer(canonical, new BlockProperties[0], conditionalRegistrations()), true);
        final var air = sequential.state(18894);
        assertEquals(hashed.registeredIdentifier(air), filteredHashed.registeredIdentifier(air));
        assertSame(air, filteredHashed.state(filteredHashed.registeredIdentifier(air)));
    }

    @Test
    void ignoredNetworkDefinitionsDoNotRegisterVanillaStates() throws Exception {
        final var selected = VanillaBlockStates.forServer(canonical(), new BlockProperties[]{
            new BlockProperties("minecraft:red_shrub", new CompoundTag())
        }, conditionalRegistrations());
        assertEquals("minecraft:air", new RuntimeBlockPalette(selected, false).state(17713).namespacedIdentifier());
    }

    private static Set<String> conditionalRegistrations() throws Exception {
        try (var input = VanillaBlockStatesTest.class.getResourceAsStream("/assets/viabedrock/data/bedrock/data_driven_blocks.nbt");
             var data = new DataInputStream(new GZIPInputStream(input))) {
            return NBTIO.readTag(data, TagLimiter.create(8 << 20, 64), true, CompoundTag.class).keySet();
        }
    }

    private static List<BedrockBlockState> canonical() throws Exception {
        try (var input = VanillaBlockStatesTest.class.getResourceAsStream("/assets/viabedrock/data/bedrock/block_palette.nbt");
             var data = new DataInputStream(new GZIPInputStream(input))) {
            final var blocks = NBTIO.readTag(data, TagLimiter.noop(), true, CompoundTag.class).getListTag("blocks", CompoundTag.class);
            final List<BedrockBlockState> states = new ArrayList<>();
            blocks.forEach(block -> states.add(BedrockBlockState.fromNbt(block)));
            return states;
        }
    }

}
