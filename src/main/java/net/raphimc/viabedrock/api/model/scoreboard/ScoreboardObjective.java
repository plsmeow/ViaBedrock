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
package net.raphimc.viabedrock.api.model.scoreboard;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectMap;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectOpenHashMap;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.IdentityDefinition_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ObjectiveSortOrder;

import java.util.Map;
import java.util.List;
import java.util.Comparator;
import net.raphimc.viabedrock.api.resourcepack.ui.ScoreboardUi;

public class ScoreboardObjective {

    private final String name;
    private final ObjectiveSortOrder sortOrder;
    private Map<Character, Integer> formattingColors = Map.of();
    private boolean numbersShown;
    private final Long2ObjectMap<ScoreboardEntry> entries = new Long2ObjectOpenHashMap<>();

    public ScoreboardObjective(final String name, final ObjectiveSortOrder sortOrder) {
        this.name = name;
        this.sortOrder = sortOrder;
    }

    /** Shown ascending scores need their real value, because Java sorts by the negated score this objective sends. */
    public void setNumbersShown(final UserConnection user, final boolean shown) {
        if (this.numbersShown == shown) {
            return;
        }
        this.numbersShown = shown;
        if (this.sortOrder == ObjectiveSortOrder.Ascending) {
            for (final ScoreboardEntry entry : this.entries.values()) {
                this.updateEntry0(user, entry);
            }
        }
    }

    public List<ScoreboardUi.Row> sidebarRows() {
        Comparator<ScoreboardEntry> order = Comparator.comparingInt(ScoreboardEntry::score);
        if (this.sortOrder != ObjectiveSortOrder.Ascending) {
            order = order.reversed();
        }
        return this.entries.values().stream().sorted(order.thenComparing(ScoreboardEntry::javaName))
                .map(entry -> new ScoreboardUi.Row(entry.displayName(), entry.score())).toList();
    }

    public void setFormattingColors(final UserConnection user, final Map<Character, Integer> colors) {
        if (this.formattingColors.equals(colors)) {
            return;
        }
        this.formattingColors = Map.copyOf(colors);
        for (final ScoreboardEntry entry : this.entries.values()) {
            this.updateEntry0(user, entry);
        }
    }

    public ScoreboardEntry getEntry(final long scoreboardId) {
        return this.entries.get(scoreboardId);
    }

    public ScoreboardEntry getEntryWithSameTarget(final ScoreboardEntry entry) {
        for (ScoreboardEntry value : this.entries.values()) {
            if (value.isSameTarget(entry)) {
                return value;
            }
        }

        return null;
    }

    public ScoreboardEntry getEntryForPlayer(final long entityUniqueId) {
        for (ScoreboardEntry value : this.entries.values()) {
            if (value.entityUniqueId() != null && value.type() == IdentityDefinition_Type.Player && entityUniqueId == value.entityUniqueId()) {
                return value;
            }
        }

        return null;
    }

    public void addEntry(final UserConnection user, final long scoreboardId, final ScoreboardEntry entry) {
        this.entries.put(scoreboardId, entry);
        entry.updateJavaName(user);
        this.updateEntry0(user, entry);
    }

    public void updateEntry(final UserConnection user, final ScoreboardEntry entry) {
        this.removeEntry0(user, entry);
        entry.updateJavaName(user);
        this.updateEntry0(user, entry);
    }

    public void updateEntryInPlace(final UserConnection user, final ScoreboardEntry entry) {
        this.updateEntry0(user, entry);
    }

    public void removeEntry(final UserConnection user, final long scoreboardId) {
        this.removeEntry0(user, this.entries.remove(scoreboardId));
    }

    private void updateEntry0(final UserConnection user, final ScoreboardEntry entry) {
        final PacketWrapper setScore = PacketWrapper.create(ClientboundPackets26_3.SET_SCORE, user);
        this.writeJavaScore(setScore, entry);
        setScore.send(BedrockProtocol.class);
    }

    void writeJavaScore(final PacketWrapper setScore, final ScoreboardEntry entry) {
        setScore.write(Types.STRING, entry.javaName()); // player name
        setScore.write(Types.STRING, this.name); // objective name
        setScore.write(Types.VAR_INT, this.sortOrder == ObjectiveSortOrder.Ascending ? -entry.score() : entry.score()); // score
        setScore.write(Types.OPTIONAL_TAG, TextUtil.stringToNbt(entry.displayName(), this.formattingColors)); // display name
        final boolean fixed = this.numbersShown && this.sortOrder == ObjectiveSortOrder.Ascending;
        setScore.write(Types.BOOLEAN, fixed); // has number format
        if (fixed) {
            setScore.write(Types.VAR_INT, 2); // fixed number format
            setScore.write(Types.TAG, TextUtil.stringToNbt("§c" + entry.score())); // the native sidebar's red score
        }
    }

    private void removeEntry0(final UserConnection user, final ScoreboardEntry entry) {
        final PacketWrapper resetScore = PacketWrapper.create(ClientboundPackets26_3.RESET_SCORE, user);
        resetScore.write(Types.STRING, entry.javaName()); // player name
        resetScore.write(Types.OPTIONAL_STRING, this.name); // objective name
        resetScore.send(BedrockProtocol.class);
    }

}
