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
package net.raphimc.viabedrock.protocol.data;

import java.util.Map;
import net.raphimc.viabedrock.api.resourcepack.definition.FogDefinitions.FogDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JavaRegistriesFogTest {

    @Test
    void explicitBiomeAirOverridesPackDefaultIncludingBlack() {
        final var packDefault = new FogDefinition("minecraft:fog_default", Map.of("air", 0x112233), Map.of());
        assertEquals(0, JavaRegistries.getAirFogColor(new FogDefinition("biome", Map.of("air", 0), Map.of()), packDefault));
        assertEquals(0x987654, JavaRegistries.getAirFogColor(new FogDefinition("biome", Map.of("air", 0x987654), Map.of()), packDefault));
    }

    @Test
    void missingBiomeAirInheritsEffectivePackDefaultBeforeNativeFallback() {
        final var waterOnly = new FogDefinition("biome", Map.of("water", 0x556677), Map.of());
        final var packDefault = new FogDefinition("minecraft:fog_default", Map.of("air", 0x123456), Map.of());
        assertEquals(0x123456, JavaRegistries.getAirFogColor(waterOnly, packDefault));
        assertEquals(0x123456, JavaRegistries.getAirFogColor(null, packDefault));
        assertEquals(0xABD2FF, JavaRegistries.getAirFogColor(waterOnly, null));
        assertEquals(0xABD2FF, JavaRegistries.getAirFogColor(waterOnly, new FogDefinition("minecraft:fog_default", Map.of("water", 0x778899), Map.of())));
        assertEquals(0xABD2FF, JavaRegistries.getAirFogColor(null, null));
    }

}
