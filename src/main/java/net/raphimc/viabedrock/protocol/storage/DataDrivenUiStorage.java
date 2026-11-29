/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.api.resourcepack.ui.DataDrivenScreenUi;
import net.raphimc.viabedrock.protocol.model.DataStoreAction;

/**
 * The client's copy of the server data stores and the open data-driven screen. Native 1.26.60 clients keep one
 * update count per property and one per changed path. A client edit increments its path count and reports both counts.
 */
public final class DataDrivenUiStorage implements StorableObject {

    private final Map<String, Map<String, Property>> stores = new HashMap<>();
    private Screen screen;
    private long sequence;

    public void apply(final DataStoreAction action) {
        switch (action) {
            case DataStoreAction.Removal removal -> this.stores.remove(removal.dataStore());
            case DataStoreAction.Change change -> {
                final Property property = new Property();
                property.value = change.value();
                property.updateCount = change.updateCount();
                this.stores.computeIfAbsent(change.dataStore(), name -> new HashMap<>()).put(change.property(), property);
            }
            case DataStoreAction.Update update -> {
                final Property property = this.property(update.dataStore(), update.property());
                // Native clients log and ignore an update for a property they never received.
                if (property != null && this.write(property, update.path(), update.value())) {
                    property.pathCounts.put(update.path(), update.pathUpdateCount());
                }
            }
        }
    }

    /** Returns the value at a dotted path such as {@code layout[3].value}, or null when it does not exist. */
    public Object get(final String dataStore, final String property, final String path) {
        final Property entry = this.property(dataStore, property);
        if (entry == null) {
            return null;
        }
        Object value = entry.value;
        for (final Object segment : parsePath(path)) {
            value = child(value, segment);
            if (value == null) {
                return null;
            }
        }
        return value;
    }

    /** Applies a client edit and returns the update to send, or null when the property is unknown. */
    public DataStoreAction.Update set(final String dataStore, final String property, final String path, final Object value) {
        final Property entry = this.property(dataStore, property);
        if (entry == null || !this.write(entry, path, value)) {
            return null;
        }
        final long count = (entry.pathCounts.getOrDefault(path, 0L) + 1) & 0xFFFFFFFFL;
        entry.pathCounts.put(path, count);
        return new DataStoreAction.Update(dataStore, property, path, value, entry.updateCount, count);
    }

    public Screen open(final String screenId, final long formId, final Long dataInstanceId) {
        final int sequence = (int) (++this.sequence & Integer.MAX_VALUE);
        return this.screen = new Screen(screenId, formId, dataInstanceId, sequence, "viabedrock:ddui/" + sequence);
    }

    public Screen screen() {
        return this.screen;
    }

    public Screen close() {
        final Screen closed = this.screen;
        this.screen = null;
        return closed;
    }

    private Property property(final String dataStore, final String property) {
        final Map<String, Property> store = this.stores.get(dataStore);
        return store == null ? null : store.get(property);
    }

    @SuppressWarnings("unchecked")
    private boolean write(final Property property, final String path, final Object value) {
        final List<Object> segments = parsePath(path);
        if (segments.isEmpty()) {
            property.value = value;
            return true;
        }
        Object parent = property.value;
        for (int index = 0; index < segments.size() - 1 && parent != null; index++) {
            parent = child(parent, segments.get(index));
        }
        final Object leaf = segments.getLast();
        if (parent instanceof Map<?, ?> map) {
            ((Map<String, Object>) map).put(leaf.toString(), value);
            return true;
        }
        if (parent instanceof List<?> list && leaf instanceof Integer position && position >= 0 && position < list.size()) {
            ((List<Object>) list).set(position, value);
            return true;
        }
        return false;
    }

    private static Object child(final Object value, final Object segment) {
        if (value instanceof Map<?, ?> map) {
            return map.get(segment.toString());
        }
        if (value instanceof List<?> list && segment instanceof Integer position && position >= 0 && position < list.size()) {
            return list.get(position);
        }
        return null;
    }

    /** OreUI joins object keys with dots and appends list positions in brackets. */
    static List<Object> parsePath(final String path) {
        final List<Object> segments = new ArrayList<>();
        if (path == null || path.isEmpty()) {
            return segments;
        }
        for (final String part : path.split("\\.", -1)) {
            int bracket = part.indexOf('[');
            final String key = bracket < 0 ? part : part.substring(0, bracket);
            if (!key.isEmpty()) {
                segments.add(key.chars().allMatch(Character::isDigit) && key.length() < 10 ? (Object) Integer.parseInt(key) : key);
            }
            while (bracket >= 0) {
                final int end = part.indexOf(']', bracket);
                if (end < 0) {
                    break;
                }
                try {
                    segments.add(Integer.parseInt(part.substring(bracket + 1, end)));
                } catch (final NumberFormatException invalid) {
                    segments.add(part.substring(bracket + 1, end));
                }
                bracket = part.indexOf('[', end);
            }
        }
        return segments;
    }

    /** The open screen and the presentation last shown for it. */
    public static final class Screen {

        private final String screenId;
        private final long formId;
        private final Long dataInstanceId;
        private final int sequence;
        private final String responseIdentifier;
        private DataDrivenScreenUi.Form presented;
        private boolean nativeFrontend;
        private long acknowledged;

        private Screen(final String screenId, final long formId, final Long dataInstanceId, final int sequence,
                       final String responseIdentifier) {
            this.screenId = screenId;
            this.formId = formId;
            this.dataInstanceId = dataInstanceId;
            this.sequence = sequence;
            this.responseIdentifier = responseIdentifier;
        }

        public int sequence() {
            return this.sequence;
        }

        /** True when a frontend draws this screen itself instead of a Java dialog. */
        public boolean nativeFrontend() {
            return this.nativeFrontend;
        }

        public void nativeFrontend(final boolean nativeFrontend) {
            this.nativeFrontend = nativeFrontend;
        }

        /** The last frontend edit applied to the data stores. */
        public long acknowledged() {
            return this.acknowledged;
        }

        /** Returns false for an edit that is not newer than the last one. */
        public boolean acknowledge(final long edit) {
            if (edit <= this.acknowledged) {
                return false;
            }
            this.acknowledged = edit;
            return true;
        }

        public String screenId() {
            return this.screenId;
        }

        public long formId() {
            return this.formId;
        }

        public Long dataInstanceId() {
            return this.dataInstanceId;
        }

        public String responseIdentifier() {
            return this.responseIdentifier;
        }

        public DataDrivenScreenUi.Form presented() {
            return this.presented;
        }

        public void present(final DataDrivenScreenUi.Form form) {
            this.presented = form;
        }

    }

    private static final class Property {
        private Object value;
        private long updateCount;
        private final Map<String, Long> pathCounts = new HashMap<>();
    }

}
