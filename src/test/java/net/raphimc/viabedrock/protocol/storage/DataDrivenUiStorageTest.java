/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.protocol.model.DataStoreAction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DataDrivenUiStorageTest {

    @Test
    void clientEditsContinueTheServerPathCountAndEchoThePropertyCount() {
        final DataDrivenUiStorage storage = new DataDrivenUiStorage();
        storage.apply(new DataStoreAction.Change("minecraft", "form", 4, form()));
        storage.apply(new DataStoreAction.Update("minecraft", "form", "layout[1].value", 2D, 4, 6));
        assertEquals(2D, storage.get("minecraft", "form", "layout[1].value"));

        assertEquals(new DataStoreAction.Update("minecraft", "form", "layout[1].value", 9D, 4, 7),
                storage.set("minecraft", "form", "layout[1].value", 9D));
        assertEquals(new DataStoreAction.Update("minecraft", "form", "layout[0].text", "a", 4, 1),
                storage.set("minecraft", "form", "layout[0].text", "a"));
        assertEquals(9D, storage.get("minecraft", "form", "layout[1].value"));
    }

    @Test
    void aWholePropertyChangeResetsPathCounts() {
        final DataDrivenUiStorage storage = new DataDrivenUiStorage();
        storage.apply(new DataStoreAction.Change("minecraft", "form", 1, form()));
        storage.set("minecraft", "form", "title", "x");
        storage.apply(new DataStoreAction.Change("minecraft", "form", 2, form()));
        assertEquals(new DataStoreAction.Update("minecraft", "form", "title", "y", 2, 1),
                storage.set("minecraft", "form", "title", "y"));
    }

    @Test
    void ignoresUpdatesForUnknownPropertiesAndRemovedStores() {
        final DataDrivenUiStorage storage = new DataDrivenUiStorage();
        storage.apply(new DataStoreAction.Update("minecraft", "form", "title", "x", 1, 1));
        assertNull(storage.get("minecraft", "form", "title"));
        storage.apply(new DataStoreAction.Change("minecraft", "form", 1, form()));
        storage.apply(new DataStoreAction.Removal("minecraft"));
        assertNull(storage.set("minecraft", "form", "title", "x"));
    }

    private static Map<String, Object> form() {
        final Map<String, Object> form = new LinkedHashMap<>();
        form.put("title", "Settings");
        final List<Object> layout = new ArrayList<>();
        layout.add(new LinkedHashMap<>(Map.of("text", "")));
        layout.add(new LinkedHashMap<>(Map.of("value", 1D)));
        form.put("layout", layout);
        return form;
    }

}
