/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;

/** Node-local values sharing immutable parent scopes and view-binding snapshots. */
final class UiBindingValues extends AbstractMap<String, JsonElement> {

    private static final int MAX_PARENT_DEPTH = 16;

    private final Map<String, JsonElement> parent;
    private Map<String, JsonElement> local = new HashMap<>();
    private Set<String> removed = new HashSet<>();
    private Layer snapshot;

    UiBindingValues(final Map<String, JsonElement> inherited) {
        final Map<String, JsonElement> frozen = inherited instanceof UiBindingValues scope
                ? scope.snapshot() : Collections.unmodifiableMap(new HashMap<>(inherited));
        this.parent = frozen instanceof Layer layer && layer.depth >= MAX_PARENT_DEPTH ? layer.flattened() : frozen;
    }

    Map<String, JsonElement> snapshot() {
        if (this.snapshot == null) {
            this.snapshot = new Layer(this.parent, this.local, this.removed);
        }
        return this.snapshot;
    }

    private void writable() {
        if (this.snapshot != null) {
            this.local = new HashMap<>(this.local);
            this.removed = new HashSet<>(this.removed);
            this.snapshot = null;
        }
    }

    @Override
    public JsonElement get(final Object key) {
        return this.removed.contains(key) ? null : this.local.containsKey(key) ? this.local.get(key) : this.parent.get(key);
    }

    @Override
    public boolean containsKey(final Object key) {
        return !this.removed.contains(key) && (this.local.containsKey(key) || this.parent.containsKey(key));
    }

    @Override
    public int size() {
        return this.snapshot().size();
    }

    @Override
    public JsonElement put(final String key, final JsonElement value) {
        final JsonElement previous = this.get(key);
        this.writable();
        this.removed.remove(key);
        this.local.put(key, value);
        return previous;
    }

    @Override
    public JsonElement remove(final Object key) {
        if (!this.containsKey(key)) {
            return null;
        }
        final JsonElement previous = this.get(key);
        this.writable();
        this.local.remove(key);
        if (key == null || key instanceof String) {
            this.removed.add((String) key);
        }
        return previous;
    }

    @Override
    public void putAll(final Map<? extends String, ? extends JsonElement> source) {
        source.forEach(this::put);
    }

    @Override
    public void clear() {
        this.writable();
        this.local.clear();
        this.removed.addAll(this.parent.keySet());
    }

    @Override
    public void replaceAll(final BiFunction<? super String, ? super JsonElement, ? extends JsonElement> function) {
        Objects.requireNonNull(function);
        for (final String key : new ArrayList<>(this.snapshot().keySet())) {
            this.put(key, function.apply(key, this.get(key)));
        }
    }

    @Override
    public Set<Entry<String, JsonElement>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public int size() {
                return UiBindingValues.this.size();
            }

            @Override
            public Iterator<Entry<String, JsonElement>> iterator() {
                final Iterator<String> keys = new ArrayList<>(UiBindingValues.this.snapshot().keySet()).iterator();
                return new Iterator<>() {
                    private String current;
                    private boolean canRemove;

                    @Override
                    public boolean hasNext() {
                        return keys.hasNext();
                    }

                    @Override
                    public Entry<String, JsonElement> next() {
                        final String key = keys.next();
                        this.current = key;
                        this.canRemove = true;
                        return new SimpleEntry<>(key, UiBindingValues.this.get(key)) {
                            @Override
                            public JsonElement setValue(final JsonElement value) {
                                final JsonElement previous = UiBindingValues.this.put(key, value);
                                super.setValue(value);
                                return previous;
                            }
                        };
                    }

                    @Override
                    public void remove() {
                        if (!this.canRemove) {
                            throw new IllegalStateException();
                        }
                        UiBindingValues.this.remove(this.current);
                        this.canRemove = false;
                    }
                };
            }
        };
    }

    private static final class Layer extends AbstractMap<String, JsonElement> {
        private final Map<String, JsonElement> parent;
        private final Map<String, JsonElement> local;
        private final Set<String> removed;
        private final int depth;
        private Map<String, JsonElement> materialized;

        private Layer(final Map<String, JsonElement> parent, final Map<String, JsonElement> local, final Set<String> removed) {
            this.parent = parent;
            this.local = local;
            this.removed = removed;
            this.depth = parent instanceof Layer layer ? layer.depth + 1 : 1;
        }

        /**
         * Collapses the overrides of every layer above the shared base map into one layer. Deep controls such as
         * recipe cells reach this bound on their own branches, so copying the base map's globals there was the
         * dominant cost of resolving a native inventory.
         */
        private Layer flattened() {
            final Deque<Layer> chain = new ArrayDeque<>();
            Map<String, JsonElement> base = this;
            while (base instanceof Layer layer) {
                chain.push(layer);
                base = layer.parent;
            }
            final Map<String, JsonElement> local = new HashMap<>();
            final Set<String> removed = new HashSet<>();
            for (final Layer layer : chain) {
                for (final String key : layer.removed) {
                    local.remove(key);
                    removed.add(key);
                }
                for (final Map.Entry<String, JsonElement> entry : layer.local.entrySet()) {
                    removed.remove(entry.getKey());
                    local.put(entry.getKey(), entry.getValue());
                }
            }
            return new Layer(base, local, removed);
        }

        private Map<String, JsonElement> materialized() {
            if (this.materialized == null) {
                final Map<String, JsonElement> values = new HashMap<>(this.parent);
                this.removed.forEach(values::remove);
                values.putAll(this.local);
                this.materialized = Collections.unmodifiableMap(values);
            }
            return this.materialized;
        }

        @Override
        public JsonElement get(final Object key) {
            return this.materialized != null ? this.materialized.get(key)
                    : this.removed.contains(key) ? null : this.local.containsKey(key) ? this.local.get(key) : this.parent.get(key);
        }

        @Override
        public boolean containsKey(final Object key) {
            return this.materialized != null ? this.materialized.containsKey(key)
                    : !this.removed.contains(key) && (this.local.containsKey(key) || this.parent.containsKey(key));
        }

        @Override
        public int size() {
            return this.materialized().size();
        }

        @Override
        public Set<Entry<String, JsonElement>> entrySet() {
            return this.materialized().entrySet();
        }
    }

}
