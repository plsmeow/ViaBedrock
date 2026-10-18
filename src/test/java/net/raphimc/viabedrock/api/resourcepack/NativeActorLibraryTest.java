/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack;

import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NativeActorLibraryTest {

    @Test
    void preservesResolvedOrderProvenanceTexturesAndCompleteActorDependencies() throws Exception {
        final InMemoryContent builtin = content(1);
        final InMemoryContent definition = content(2);
        final InMemoryContent overlay = content(3);
        for (final String directory : List.of("entity", "attachables", "models/entity", "animations", "animation_controllers", "render_controllers", "particles", "sounds", "items")) {
            definition.put(directory + "/actor.json", new byte[]{1, 2, 3});
        }
        definition.put("materials/actor.material", new byte[]{4});
        definition.put("sounds/actor.fsb", new byte[]{5});
        definition.put("texts/en_US.lang", new byte[]{6});
        definition.put("textures/actor.png", new byte[]{7});
        overlay.put("textures/actor.png", new byte[]{8});
        overlay.put("textures/builtin.jpg", new byte[]{9});
        definition.put("scripts/private.js", new byte[]{10});
        final ResourcePack lower = new ResourcePack(builtin);
        final ResourcePack actor = new ResourcePack(definition);
        final ResourcePack upper = new ResourcePack(overlay);
        final var layers = NativeActorLibrary.resources(List.of(lower, actor, upper), pack -> pack != lower);
        assertEquals(List.of(false, true, true), layers.stream().map(NativeActorLibrary.Layer::server).toList());
        assertEquals(1, layers.get(0).resources().size());
        assertEquals(14, layers.get(1).resources().size());
        assertArrayEquals(new byte[]{7}, layers.get(1).resources().get("textures/actor.png"));
        assertArrayEquals(new byte[]{8}, layers.get(2).resources().get("textures/actor.png"));
        assertArrayEquals(new byte[]{9}, layers.get(2).resources().get("textures/builtin.jpg"));
        assertFalse(layers.get(1).resources().containsKey("scripts/private.js"));
        assertThrows(UnsupportedOperationException.class, () -> layers.get(1).resources().clear());
    }

    @Test
    void sharesEveryEffectKindWithoutShiftingEmptyAndTextureOnlyLayers() throws Exception {
        final InMemoryContent empty = content(1);
        final InMemoryContent definitions = content(2);
        final InMemoryContent textures = content(3);
        final List<String> paths = List.of("sounds.json", "sounds/sound_definitions.json", "sounds/a.ogg", "sounds/b.fsb", "sounds/c.wav",
                "texts/en_US.lang", "particles/a.json", "render_controllers/a.json", "textures/a.png", "textures/b.tga", "other/c.png");
        for (int index = 0; index < paths.size(); index++) {
            definitions.put(paths.get(index), new byte[]{(byte) index, (byte) (index + 1)});
        }
        definitions.put("models/entity/a.json", new byte[]{42});
        definitions.put("textures/actor.jpg", new byte[]{43});
        definitions.put("animations/a.json", new byte[]{44});
        textures.put("textures/a.png", new byte[]{45});
        final List<ResourcePack> packs = List.of(new ResourcePack(empty), new ResourcePack(definitions), new ResourcePack(textures));
        final var decoded = NativeActorLibrary.effects(NativeActorLibrary.resources(packs, pack -> pack != packs.get(0)));
        assertEquals(3, decoded.size());
        assertTrue(decoded.get(0).isEmpty());
        assertEquals(paths.size(), decoded.get(1).size());
        for (final String path : paths) {
            assertArrayEquals(definitions.get(path), decoded.get(1).get(path));
        }
        assertEquals(1, decoded.get(2).size());
        assertArrayEquals(new byte[]{45}, decoded.get(2).get("textures/a.png"));
        assertThrows(UnsupportedOperationException.class, () -> decoded.get(1).clear());
    }

    @Test
    void reconstructsIndependentPackStateWithoutReorderingOrLosingServerOwnership() throws Exception {
        final InMemoryContent builtin = content(1);
        final InMemoryContent overlay = content(2);
        builtin.putString("entity/player.json", "{\"format_version\":\"1.10.0\",\"minecraft:client_entity\":{\"description\":{\"identifier\":\"minecraft:player\",\"textures\":{\"default\":\"textures/base\"}}}}");
        overlay.putString("entity/player.json", "{\"format_version\":\"1.10.0\",\"minecraft:client_entity\":{\"description\":{\"identifier\":\"minecraft:player\",\"textures\":{\"default\":\"textures/upper\"}}}}");
        final ResourcePack lower = new ResourcePack(builtin);
        final ResourcePack upper = new ResourcePack(overlay);
        final var layers = NativeActorLibrary.resources(List.of(lower, upper), pack -> pack == upper);
        final var storage = ResourcePackStorage.nativeActors(layers, BaseGameVersion.CURRENT);
        final var packs = List.copyOf(storage.getPackStackTopToBottom());
        assertEquals(List.of(upper.key(), lower.key()), packs.stream().map(ResourcePack::key).toList());
        assertTrue(storage.isServerPack(packs.get(0)));
        assertFalse(storage.isServerPack(packs.get(packs.size() - 1)));
        assertTrue(storage.isLoadedOnJavaClient());
        assertEquals(2, storage.getPackStackBottomToTop().size());
        assertEquals(upper.content().getString("entity/player.json"), packs.get(0).content().getString("entity/player.json"));
        assertEquals("textures/upper", storage.getEntities().get("minecraft:player").entityData().getTextures().get("default"));
        final byte first = packs.get(0).content().get("entity/player.json")[0];
        layers.get(layers.size() - 1).resources().get("entity/player.json")[0] = 0;
        assertEquals(first, packs.get(0).content().get("entity/player.json")[0]);
        assertThrows(IOException.class, () -> ResourcePackStorage.nativeActors(List.of(new NativeActorLibrary.Layer(true, Map.of())), BaseGameVersion.CURRENT));
    }

    private static InMemoryContent content(final long id) {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"name\":\"Actor test\",\"uuid\":\"" + new UUID(0, id) + "\",\"version\":[1,0,0]}}");
        return content;
    }

}
