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
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;

import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;

import java.util.Set;

public class ChestContainer extends Container {

    /** The largest Java chest menu. A larger logical container shows its first slots there. */
    public static final int JAVA_WINDOW_SLOTS = 54;

    /** Blocks whose native block actor is Chest, EnderChest, ShulkerBox or Barrel. */
    private static final Set<String> BLOCK_TAGS = Set.of(CustomBlockTags.CHEST, CustomBlockTags.TRAPPED_CHEST,
            CustomBlockTags.BARREL, CustomBlockTags.SHULKER_BOX, CustomBlockTags.ENDER_CHEST);

    private final ContainerEnumName requestName;
    private final int javaSlots;
    private final boolean logical;

    public ChestContainer(
            final UserConnection user,
            final byte containerId,
            final TextComponent title,
            final BlockPosition position,
            final int size) {
        this(user, containerId, ContainerType.CONTAINER, title, position, size);
    }

    public ChestContainer(
            final UserConnection user,
            final byte containerId,
            final ContainerType type,
            final TextComponent title,
            final BlockPosition position,
            final int size) {
        this(user, containerId, type, title, position, size, size, false);
    }

    private ChestContainer(
            final UserConnection user,
            final byte containerId,
            final ContainerType type,
            final TextComponent title,
            final BlockPosition position,
            final int size,
            final int javaSlots,
            final boolean logical) {
        super(
                user,
                containerId,
                type,
                title,
                position,
                size,
                BLOCK_TAGS.toArray(String[]::new));
        this.javaSlots = javaSlots;
        this.logical = logical;
        final String tag = position == null
                ? null
                : user.get(BlockStateRewriter.class)
                        .tag(user.get(ChunkTracker.class).getBlockState(position));
        this.requestName = requestName(tag);
    }

    /**
     * Whether a block-position container open can show a menu at this position.
     * Bedrock 1.26.60.5 ignores the open when the chunk is missing or has no Chest, EnderChest, ShulkerBox or
     * Barrel block actor there. The packet handler already waited for a pending subchunk.
     */
    public static boolean opensAt(final UserConnection user, final BlockPosition position) {
        final ChunkTracker chunks = user.get(ChunkTracker.class);
        if (chunks.getChunkSection(position) == null) {
            return false;
        }
        final String tag = user.get(BlockStateRewriter.class).tag(chunks.getBlockState(position));
        return tag != null && BLOCK_TAGS.contains(tag);
    }

    /**
     * Creates a variable-size actor container. Java receives enough chest rows for its visible prefix, up to
     * {@value #JAVA_WINDOW_SLOTS} slots. The model and native presentation retain the complete metadata size.
     */
    public static ChestContainer logical(
            final UserConnection user,
            final byte containerId,
            final TextComponent title,
            final int size) {
        ContainerUi.Kind.LOGICAL_CHEST.validateContainerSlots(size);
        return new ChestContainer(user, containerId, ContainerType.CONTAINER, title, null, size,
                ContainerUi.Kind.LOGICAL_CHEST.javaContainerSlots(size), true);
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return new FullContainerName(this.requestName, null);
    }

    /** Whether actor metadata supplies this variable-size native container. */
    public boolean logical() {
        return this.logical;
    }

    @Override
    public int javaSize() {
        return this.javaSlots;
    }

    @Override
    public int javaSlot(final int slot) {
        return slot >= 0 && slot < this.size() && slot < this.javaSlots ? slot : -1;
    }

    @Override
    protected BedrockItem[] itemsInJavaOrder(final BedrockItem[] items) {
        if (!this.logical()) {
            return items;
        }
        final BedrockItem[] visible = BedrockItem.emptyArray(this.javaSlots);
        System.arraycopy(items, 0, visible, 0, Math.min(items.length, visible.length));
        return visible;
    }

    /**
     * Item stack requests and responses carry a container slot as one byte, as the native client sends it: logical
     * slot 487 becomes 231. A byte that names one logical slot resolves here. A byte shared by several slots returns
     * -1; only the request that used it can say which slot it meant.
     */
    @Override
    public int slotFromRequest(final int slot) {
        if (!this.logical()) {
            return super.slotFromRequest(slot);
        }
        final int[] aliases = this.requestSlotAliases(slot);
        return aliases.length == 1 ? aliases[0] : -1;
    }

    @Override
    public boolean ownsBedrockSlot(final FullContainerName name, final int slot) {
        if (!this.logical()) {
            return super.ownsBedrockSlot(name, slot);
        }
        // An ambiguous byte still names this container; InventoryRequestStorage selects its slot.
        return name.equals(this.getFullContainerName(0)) && this.requestSlotAliases(slot).length > 0;
    }

    /** Every logical slot whose request byte equals {@code requestSlot}. */
    public int[] requestSlotAliases(final int requestSlot) {
        if (requestSlot < 0 || requestSlot > 255) {
            return new int[0];
        }
        final int count = requestSlot < this.size() ? (this.size() - 1 - requestSlot) / 256 + 1 : 0;
        final int[] aliases = new int[count];
        for (int index = 0; index < count; index++) {
            aliases[index] = requestSlot + index * 256;
        }
        return aliases;
    }

    private static ContainerEnumName requestName(final String tag) {
        return CustomBlockTags.BARREL.equals(tag)
                ? ContainerEnumName.BarrelContainer
                : CustomBlockTags.SHULKER_BOX.equals(tag)
                        ? ContainerEnumName.ShulkerBoxContainer
                        : ContainerEnumName.LevelEntityContainer;
    }

}
