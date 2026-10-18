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
package net.raphimc.viabedrock.api.resourcepack;

import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.content.SubpackContent;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourcePackStackTest {

    @Test
    void dependenciesLoadBelowDependentsWithoutReorderingIndependentPacks() {
        final ResourcePack base = pack(UUID.randomUUID(), null);
        final ResourcePack dependent = pack(UUID.randomUUID(), base.key());
        final ResourcePack independent = pack(UUID.randomUUID(), null);

        assertEquals(List.of(dependent, base, independent), ResourcePackStack.orderTopToBottom(List.of(base, dependent, independent)));
        assertEquals(List.of(independent, dependent, base), ResourcePackStack.orderTopToBottom(List.of(independent, dependent, base)));
    }

    @Test
    void dependenciesOutsideTheResourceStackDoNotChangeItsOrder() {
        final ResourcePack dependent = pack(UUID.randomUUID(), new ResourcePack.Key(UUID.randomUUID(), "1.0.0"));
        final ResourcePack independent = pack(UUID.randomUUID(), null);

        assertEquals(List.of(dependent, independent), ResourcePackStack.orderTopToBottom(List.of(dependent, independent)));
    }

    @Test
    void formatThreeDependencyVersionObjectMatchesPackVersion() {
        final ResourcePack base = pack(UUID.randomUUID(), null);
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"test\"},\"dependencies\":[{\"module_name\":\"@minecraft/server\",\"version\":\"1.0.0\"},{\"uuid\":\"" + base.id() + "\",\"version\":{\"major\":1,\"minor\":0,\"patch\":0}}]}");
        final ResourcePack dependent = new ResourcePack(content);

        assertEquals(List.of(dependent, base), ResourcePackStack.orderTopToBottom(List.of(base, dependent)));
    }

    @Test
    void cyclicResourcePackDependenciesAreRejected() {
        final UUID firstId = UUID.randomUUID();
        final UUID secondId = UUID.randomUUID();
        final ResourcePack first = pack(firstId, new ResourcePack.Key(secondId, "1.0.0"));
        final ResourcePack second = pack(secondId, new ResourcePack.Key(firstId, "1.0.0"));

        assertThrows(IllegalStateException.class, () -> ResourcePackStack.orderTopToBottom(List.of(first, second)));
    }

    @Test
    void selectedSubpackOverridesRootWithoutChangingSourcePack() {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":3,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":\"1.0.0\",\"name\":\"test\"},\"subpacks\":[{\"folder_name\":\"small\",\"name\":\"Small\"},{\"folder_name\":\"large\",\"name\":\"Large\"}]}");
        content.putString("textures/root.png", "root");
        content.putString("textures/unchanged.png", "unchanged");
        content.putString("subpacks/small/textures/root.png", "small");
        content.putString("subpacks/large/textures/root.png", "large");
        content.putString("subpacks/large/textures/extra.png", "extra");
        final ResourcePack source = new ResourcePack(content);

        final ResourcePack selected = source.selectSubpack("large");
        assertArrayEquals("large".getBytes(StandardCharsets.UTF_8), selected.content().get("textures/root.png"));
        assertArrayEquals("unchanged".getBytes(StandardCharsets.UTF_8), selected.content().get("textures/unchanged.png"));
        assertTrue(selected.content().getFilesDeep("textures/", ".png").contains("textures/extra.png"));
        assertFalse(selected.content().getFilesDeep("", "").stream().anyMatch(path -> path.startsWith("subpacks/")));
        assertArrayEquals("root".getBytes(StandardCharsets.UTF_8), source.content().get("textures/root.png"));
        final ResourcePack noSubpack = source.selectSubpack("");
        assertArrayEquals("root".getBytes(StandardCharsets.UTF_8), noSubpack.content().get("textures/root.png"));
        assertFalse(noSubpack.content().getFilesDeep("", "").stream().anyMatch(path -> path.startsWith("subpacks/")));
    }

    @Test
    void unknownServerSubpackSelectsRootPackInsteadOfFailing() {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":[0,0,1],\"name\":\"test\"},\"subpacks\":[{\"folder_name\":\"low\",\"name\":\"Low\"}]}");
        content.putString("textures/root.png", "root");
        content.putString("subpacks/low/textures/root.png", "low");
        final ResourcePack source = new ResourcePack(content);

        assertFalse(source.hasSubpack("HiveDR"));
        final ResourcePack selected = source.selectSubpack("HiveDR");
        assertArrayEquals("root".getBytes(StandardCharsets.UTF_8), selected.content().get("textures/root.png"));
        assertFalse(selected.content().getFilesDeep("", "").stream().anyMatch(path -> path.startsWith("subpacks/")));
    }

    @Test
    void missingTextureInSubpackFallsThroughToLowerPack() {
        final SubpackContent upper = new SubpackContent(new InMemoryContent(), "selected");
        final InMemoryContent lower = new InMemoryContent();
        lower.putPngImage("textures/shared.png", new BufferedImage(2, 3, BufferedImage.TYPE_INT_ARGB));

        assertNull(upper.getShortnameImage("textures/shared"));
        assertNull(upper.getShortnameImage("textures/missing.png"));
        assertEquals(2, lower.getShortnameImage("textures/shared").getImage().getWidth());
        assertEquals(3, lower.getShortnameImage("textures/shared").getImage().getHeight());
    }

    private static ResourcePack pack(final UUID id, final ResourcePack.Key dependency) {
        final InMemoryContent content = new InMemoryContent();
        final String dependencyJson = dependency == null ? "" : ",\"dependencies\":[{\"uuid\":\"" + dependency.id() + "\",\"version\":[1,0,0]}]";
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + id + "\",\"version\":[1,0,0],\"name\":\"test\"}" + dependencyJson + "}");
        return new ResourcePack(content);
    }

}
