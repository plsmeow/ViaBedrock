/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.api.resourcepack.ui.RecipeCollection;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.CreativeItemCategory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.ToIntBiFunction;

/** One player model's progressive creative collections and retained active-tab refresh state. */
public final class CreativeInventoryModel {

    private static final List<View> POPULATION_ORDER = List.of(View.SEARCH, View.CONSTRUCTION, View.NATURE, View.EQUIPMENT, View.ITEMS);

    private final Map<View, Collection> collections = new EnumMap<>(View.class);
    private final long totalEntries;
    private int phase;
    private int groupIndex;
    private int memberIndex;
    private int rowIndex;
    private int dirty = 0x3F;

    public CreativeInventoryModel(final CreativeCatalog catalog, final ToIntBiFunction<View, BedrockItem> evaluation,
                                  final BiPredicate<BedrockItem, BedrockItem> identity) {
        Objects.requireNonNull(catalog);
        Objects.requireNonNull(evaluation);
        Objects.requireNonNull(identity);
        long total = 0;
        for (final View view : POPULATION_ORDER) {
            final List<List<CreativeCatalog.Entry>> groups = new ArrayList<>();
            if (view == View.SEARCH) {
                groups.add(catalog.searchEntries());
            } else {
                for (int index = 0; index < catalog.groups().size(); index++) {
                    if (catalog.groups().get(index).category() == view.category.getValue()) {
                        groups.add(catalog.groupEntries(index));
                    }
                }
            }
            final var source = catalog.collectionSource(item -> evaluation.applyAsInt(view, item), identity);
            final var collection = new Collection(groups, source);
            this.collections.put(view, collection);
            total += collection.entries.size();
        }
        this.totalEntries = total;
    }

    /** Population completion dirties the active tab once, on the call after the final write phase. */
    public boolean tick(final int leftTab, final boolean grouping, final boolean filtering) {
        final int bit = 1 << (leftTab - 1 & 31);
        if (this.populate()) {
            this.dirty |= bit;
        }
        if ((this.dirty & bit) <= 0) {
            return false;
        }
        final View selected = View.fromLeftTab(leftTab);
        if (selected != null) {
            this.refresh(selected, grouping, filtering, false);
            this.dirty &= ~bit;
        } else if (leftTab == 6) {
            this.dirty &= ~bit;
        }
        return true;
    }

    private boolean populate() {
        if (this.phase == POPULATION_ORDER.size()) {
            this.phase++;
            return true;
        }
        // The original provider leaves totals below eight pending, rather than forcing a minimum budget.
        if (this.ready() || this.totalEntries < 8) {
            return false;
        }
        int remaining = (int) (this.totalEntries >>> 3);
        while (this.phase < POPULATION_ORDER.size() && remaining > 0) {
            final Collection collection = this.collections.get(POPULATION_ORDER.get(this.phase));
            if (this.phase == 0) {
                final List<CreativeCatalog.Entry> search = collection.groups.getFirst();
                final int count = Math.min(remaining, search.size() - this.rowIndex);
                for (int index = 0; index < count; index++) {
                    collection.entries.set(this.rowIndex, collection.source.populate(search.get(this.rowIndex).bedrockItem()));
                    this.rowIndex++;
                }
                remaining -= count;
            } else {
                while (remaining > 0 && this.groupIndex < collection.groups.size()) {
                    final List<CreativeCatalog.Entry> group = collection.groups.get(this.groupIndex);
                    while (remaining > 0 && this.memberIndex < group.size()) {
                        collection.entries.set(this.rowIndex, collection.source.populate(group.get(this.memberIndex).bedrockItem()));
                        this.memberIndex++;
                        this.rowIndex++;
                        remaining--;
                    }
                    if (this.memberIndex < group.size()) {
                        break;
                    }
                    this.memberIndex = 0;
                    this.groupIndex++;
                    if (this.rowIndex == collection.entries.size()) {
                        break;
                    }
                }
            }
            if (this.rowIndex == collection.entries.size()) {
                this.rowIndex = 0;
                this.groupIndex = 0;
                this.phase++;
            }
        }
        return false;
    }

    public boolean ready() {
        return this.phase > POPULATION_ORDER.size();
    }

    /**
     * Native never populates combined totals below eight, and the player screen still opens over those placeholder
     * rows. Population otherwise completes before the screen presents the collections.
     */
    public boolean settled() {
        return this.ready() || this.totalEntries < 8;
    }

    /** A direct model notification refreshes a collection without advancing population or consuming dirty tabs. */
    public void refresh(final View view, final boolean grouping, final boolean filtering, final boolean resetExpansion) {
        final Collection collection = this.collections.get(view);
        collection.view.refresh(collection.entries, grouping, filtering, resetExpansion);
    }

    public void invalidate(final View view) {
        this.dirty |= 1 << (view.leftTab - 1);
    }

    public void invalidateAll() {
        this.dirty |= 0x3F;
    }

    public List<CreativeCatalog.CollectionEntry> entries(final View view) {
        return List.copyOf(this.collections.get(view).entries);
    }

    public RecipeCollection<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> collection(final View view) {
        return this.collections.get(view).view;
    }

    public enum View {
        CONSTRUCTION(1, CreativeItemCategory.Construction),
        EQUIPMENT(2, CreativeItemCategory.Equipment),
        ITEMS(3, CreativeItemCategory.Items),
        NATURE(4, CreativeItemCategory.Nature),
        SEARCH(5, null);

        private final int leftTab;
        private final CreativeItemCategory category;

        View(final int leftTab, final CreativeItemCategory category) {
            this.leftTab = leftTab;
            this.category = category;
        }

        public int leftTab() {
            return this.leftTab;
        }

        private static View fromLeftTab(final int tab) {
            for (final View view : values()) {
                if (view.leftTab == tab) {
                    return view;
                }
            }
            return null;
        }
    }

    private static final class Collection {
        private final List<List<CreativeCatalog.Entry>> groups;
        private final CreativeCatalog.CollectionSource source;
        private final List<CreativeCatalog.CollectionEntry> entries;
        private final RecipeCollection<CreativeCatalog.CollectionEntry, CreativeCatalog.Group> view;

        private Collection(final List<List<CreativeCatalog.Entry>> groups, final CreativeCatalog.CollectionSource source) {
            this.groups = List.copyOf(groups);
            this.source = source;
            this.entries = new ArrayList<>();
            for (final List<CreativeCatalog.Entry> group : groups) {
                for (int index = 0; index < group.size(); index++) {
                    this.entries.add(new CreativeCatalog.CollectionEntry(BedrockItem.empty(), null));
                }
            }
            this.view = new RecipeCollection<>(source);
        }
    }

}
