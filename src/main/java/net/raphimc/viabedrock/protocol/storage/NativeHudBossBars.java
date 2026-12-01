/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Bedrock boss bars in native collection order and the Java bar presentation chosen for each one. */
public final class NativeHudBossBars implements StorableObject {

    private final Map<Long, Bar> bars = new LinkedHashMap<>();
    private String sentRoot;

    public boolean add(final long uniqueId, final String name, final float progress, final int color, final int overlay) {
        return this.bars.putIfAbsent(uniqueId, new Bar(uniqueId, name, progress, color, overlay)) == null;
    }

    public Bar get(final long uniqueId) {
        return this.bars.get(uniqueId);
    }

    public Bar remove(final long uniqueId) {
        return this.bars.remove(uniqueId);
    }

    public List<Bar> bars() {
        return List.copyOf(this.bars.values());
    }

    public List<String> names() {
        return this.bars.values().stream().map(bar -> bar.name).toList();
    }

    /**
     * Applies the accepted HUD's per-bar visibility only when the client supports native HUD roots.
     * Returns the bars whose Java presentation must change, in
     * native order, with the Java name each visible bar showed before this update.
     */
    public List<Change> present(final boolean nativeHudAvailable, final Function<List<String>, List<Boolean>> visibility) {
        final List<Bar> current = this.bars();
        final List<Boolean> visible = nativeHudAvailable ? visibility.apply(this.names()) : List.of();
        final List<Change> changes = new ArrayList<>();
        for (int i = 0; i < current.size(); i++) {
            final Bar bar = current.get(i);
            final boolean show = i >= visible.size() || visible.get(i);
            final String previousName = bar.javaName;
            if (show != (previousName != null) || show && !bar.name.equals(previousName)) {
                changes.add(new Change(bar, show, previousName));
            }
            bar.javaName = show ? bar.name : null;
        }
        return changes;
    }

    /** Returns false when the HUD root matches the one the client already displays. */
    public boolean retainRoot(final String root) {
        if (root.equals(this.sentRoot)) {
            return false;
        }
        this.sentRoot = root;
        return true;
    }

    public static final class Bar {

        private final long uniqueId;
        private String name;
        private float progress;
        private int color;
        private int overlay;
        private String javaName;

        private Bar(final long uniqueId, final String name, final float progress, final int color, final int overlay) {
            this.uniqueId = uniqueId;
            this.name = name;
            this.progress = progress;
            this.color = color;
            this.overlay = overlay;
        }

        public long uniqueId() {
            return this.uniqueId;
        }

        public String name() {
            return this.name;
        }

        public float progress() {
            return this.progress;
        }

        /** The Bedrock color index, which Java boss events map with {@code HudPackets.javaBossBarColor}. */
        public int color() {
            return this.color;
        }

        public int overlay() {
            return this.overlay;
        }

        public boolean javaVisible() {
            return this.javaName != null;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public void setProgress(final float progress) {
            this.progress = progress;
        }

        public void setStyle(final int color, final int overlay) {
            this.color = color;
            this.overlay = overlay;
        }

    }

    public record Change(Bar bar, boolean show, String previousName) {

        public boolean added() {
            return this.show && this.previousName == null;
        }

        public boolean removed() {
            return !this.show && this.previousName != null;
        }

    }

}
