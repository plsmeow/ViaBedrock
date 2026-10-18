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
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.ShortTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.item.Item;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.Enchant_Type;

import java.util.Arrays;
import java.util.Objects;

public class BedrockItem implements Item {

    private int id;
    private NativeItemDefinitions.Definition<?> definition;
    private short data;
    private byte amount;
    private CompoundTag tag;
    private String[] canPlace;
    private String[] canBreak;
    private long blockingTicks;
    private Integer blockRuntimeId;
    private Integer netId;
    private boolean wasPickedUp;

    public BedrockItem(final int id) {
        this(id, (short) 0, (byte) 1);
    }

    public BedrockItem(final int id, final short data, final byte amount) {
        this(id, data, amount, null);
    }

    public BedrockItem(final int id, final short data, final byte amount, final CompoundTag tag) {
        this(id, data, amount, tag, new String[0], new String[0], 0, null, null);
    }

    public BedrockItem(final int id, final short data, final byte amount, final CompoundTag tag, final String[] canPlace, final String[] canBreak, final long blockingTicks, final Integer blockRuntimeId, final Integer netId) {
        this.setIdentifier(id);
        this.setData(data);
        this.amount = amount;
        this.tag = tag;
        this.canPlace = canPlace;
        this.canBreak = canBreak;
        this.blockingTicks = blockingTicks;
        this.blockRuntimeId = blockRuntimeId;
        this.netId = netId;
    }

    BedrockItem(final NativeItemDefinitions.Definition<?> definition, final short data, final byte amount) {
        this(Objects.requireNonNull(definition).id(), data, amount);
        this.definition = definition;
    }

    /** Constructed ownership is independent of the numeric ID carried by the wire representation. */
    public NativeItemDefinitions.Definition<?> definition() {
        return this.definition;
    }

    public static BedrockItem empty() {
        return new BedrockItem(0, (short) 0, (byte) 0);
    }

    public static BedrockItem[] emptyArray(final int size) {
        final BedrockItem[] items = new BedrockItem[size];
        for (int i = 0; i < items.length; i++) {
            items[i] = empty();
        }
        return items;
    }

    @Override
    public int identifier() {
        return this.id;
    }

    @Override
    public void setIdentifier(final int identifier) {
        this.id = identifier % 65536;
        this.definition = null;
    }

    @Override
    public short data() {
        return this.data;
    }

    @Override
    public void setData(final short data) {
        if (data < 0) {
            this.data = 0;
        } else {
            this.data = data;
        }
    }

    public void setData(final int data) {
        this.setData((short) data);
    }

    @Override
    public int amount() {
        return this.amount & 0xFF;
    }

    @Override
    public void setAmount(final int amount) {
        this.amount = (byte) amount;
    }

    @Override
    public CompoundTag tag() {
        return this.tag;
    }

    @Override
    public void setTag(final CompoundTag tag) {
        this.tag = tag;
    }

    /** The native lock getter preserves every unsigned byte value and ignores other tag types. */
    public int itemLockMode() {
        return this.tag != null && this.tag.get("minecraft:item_lock") instanceof ByteTag mode
                ? Byte.toUnsignedInt(mode.asByte()) : 0;
    }

    public int enchantmentLevel(final Enchant_Type enchantment) {
        if (this.isEmpty() || this.tag == null || !(this.tag.get("ench") instanceof ListTag<?> enchantments)) {
            return 0;
        }
        for (Tag entry : enchantments) {
            if (entry instanceof CompoundTag compound) {
                final int enchantmentId = compound.get("id") instanceof ShortTag value ? value.asInt() & 0xFF : 0;
                if (enchantmentId == enchantment.getValue()) {
                    return compound.get("lvl") instanceof ShortTag level ? level.asInt() : 0;
                }
            }
        }
        return 0;
    }

    @Override
    public StructuredDataContainer dataContainer() {
        throw new UnsupportedOperationException();
    }

    public String[] canPlace() {
        return this.canPlace;
    }

    public void setCanPlace(final String[] canPlace) {
        this.canPlace = canPlace;
    }

    public String[] canBreak() {
        return this.canBreak;
    }

    public void setCanBreak(final String[] canBreak) {
        this.canBreak = canBreak;
    }

    public long blockingTicks() {
        return this.blockingTicks;
    }

    public void setBlockingTicks(final long blockingTicks) {
        this.blockingTicks = blockingTicks;
    }

    /** The network representation uses zero for an absent Block. */
    public int blockRuntimeId() {
        return this.blockRuntimeId != null ? this.blockRuntimeId : 0;
    }

    public boolean hasBlockState() {
        return this.blockRuntimeId != null;
    }

    public void setBlockRuntimeId(final Integer blockRuntimeId) {
        this.blockRuntimeId = blockRuntimeId;
    }

    public boolean wasPickedUp() {
        return this.wasPickedUp;
    }

    public void setWasPickedUp(final boolean wasPickedUp) {
        this.wasPickedUp = wasPickedUp;
    }

    public Integer netId() {
        return this.netId;
    }

    public void setNetId(final Integer netId) {
        this.netId = netId;
    }

    @Override
    public boolean isEmpty() {
        return this.id == 0 || this.id == -1 || this.amount == 0;
    }

    public boolean isDifferent(final BedrockItem o) {
        if (o == null) {
            return true;
        }
        return this.id != o.id || this.data != o.data || !Objects.equals(this.blockRuntimeId, o.blockRuntimeId) || !Objects.equals(this.tag, o.tag);
    }

    @Override
    public BedrockItem copy() {
        final BedrockItem copy = new BedrockItem(this.id, this.data, this.amount, this.tag != null ? this.tag.copy() : null, this.canPlace.clone(), this.canBreak.clone(), this.blockingTicks, this.blockRuntimeId, this.netId);
        copy.definition = this.definition;
        copy.wasPickedUp = this.wasPickedUp;
        return copy;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final BedrockItem that = (BedrockItem) o;
        return this.id == that.id && this.definition == that.definition && this.data == that.data && this.amount == that.amount && this.blockingTicks == that.blockingTicks && this.wasPickedUp == that.wasPickedUp && Objects.equals(this.blockRuntimeId, that.blockRuntimeId) && Objects.equals(this.tag, that.tag) && Objects.deepEquals(this.canPlace, that.canPlace) && Objects.deepEquals(this.canBreak, that.canBreak) && Objects.equals(this.netId, that.netId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.definition, this.data, this.amount, this.tag, Arrays.hashCode(this.canPlace), Arrays.hashCode(this.canBreak), this.blockingTicks, this.blockRuntimeId, this.netId, this.wasPickedUp);
    }

    @Override
    public String toString() {
        return "BedrockItem{"
            + "id=" + this.id
            + ", data=" + this.data
            + ", amount=" + this.amount()
            + ", tag=" + this.tag
            + ", canPlace=" + Arrays.toString(this.canPlace)
            + ", canBreak=" + Arrays.toString(this.canBreak)
            + ", blockingTicks=" + this.blockingTicks
            + ", blockRuntimeId=" + this.blockRuntimeId
            + ", netId=" + this.netId
            + '}';
    }

}
