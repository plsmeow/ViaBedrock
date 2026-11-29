/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.NumberTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.GlobalBlockPosition;
import com.viaversion.viaversion.api.minecraft.item.data.LodestoneTracker;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.Dimension;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PositionTrackingDBClientRequestPacketPayload_Action;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PositionTrackingDBServerBroadcastPacketPayload_Action;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * The client copy of the server's PositionTrackingDB. Lodestone compasses name a record by the
 * {@code trackingHandle} item tag, and the client resolves each unknown handle with one query.
 */
public final class PositionTrackingStorage extends StoredObject {

    public static final String TRACKING_HANDLE_TAG = "trackingHandle";
    private static final int RECORD_VERSION = 1;
    private static final int STATUS_VALID = 0;

    private final Map<Integer, Record> records = new HashMap<>();
    private final IntConsumer requests;

    public PositionTrackingStorage(final UserConnection user) {
        this(user, id -> sendQuery(user, id));
    }

    PositionTrackingStorage(final UserConnection user, final IntConsumer requests) {
        super(user);
        this.requests = requests;
    }

    public static Integer trackingHandle(final CompoundTag itemTag) {
        return itemTag != null && itemTag.get(TRACKING_HANDLE_TAG) instanceof IntTag handle ? handle.asInt() : null;
    }

    /**
     * Returns the Java tracker for a handle. An unresolved, destroyed or unknown record has no
     * target, so the Java needle spins like the native one without a valid record.
     */
    public LodestoneTracker tracker(final int handle) {
        Record record = this.records.get(handle);
        if (record == null) {
            record = Record.PENDING;
            this.records.put(handle, record);
            this.requests.accept(handle);
        }
        return new LodestoneTracker(record.target(), true);
    }

    /**
     * Applies a broadcast to a record this client requested. Returns whether a requested record
     * changed, so the caller can refresh compasses that already show its handle.
     */
    public boolean handleBroadcast(final int action, final int handle, final CompoundTag data) {
        final Record previous = this.records.get(handle);
        if (previous == null) {
            return false;
        }
        final PositionTrackingDBServerBroadcastPacketPayload_Action type = PositionTrackingDBServerBroadcastPacketPayload_Action.getByValue(action);
        final Record next;
        if (type == PositionTrackingDBServerBroadcastPacketPayload_Action.Update) {
            next = Record.fromTag(data, previous);
        } else if (type == PositionTrackingDBServerBroadcastPacketPayload_Action.Destroy
                || type == PositionTrackingDBServerBroadcastPacketPayload_Action.NotFound) {
            next = Record.INVALID;
        } else {
            return false;
        }
        this.records.put(handle, next);
        return !next.equals(previous);
    }

    private static void sendQuery(final UserConnection user, final int handle) {
        final PacketWrapper request = PacketWrapper.create(ServerboundBedrockPackets.POSITION_TRACKING_DB_CLIENT_REQUEST, user);
        request.write(Types.BYTE, (byte) PositionTrackingDBClientRequestPacketPayload_Action.Query.getValue()); // action
        request.write(BedrockTypes.VAR_INT, handle); // tracking id
        request.scheduleSendToServer(BedrockProtocol.class);
    }

    private record Record(boolean valid, GlobalBlockPosition position) {

        private static final Record PENDING = new Record(false, null);
        private static final Record INVALID = new Record(false, null);

        GlobalBlockPosition target() {
            return this.valid ? this.position : null;
        }

        /** Native records ignore an update whose version is not 1. */
        static Record fromTag(final CompoundTag data, final Record previous) {
            if (data == null || !(data.get("version") instanceof NumberTag version) || version.asByte() != RECORD_VERSION) {
                return previous;
            }
            final int[] position = new int[3];
            if (data.get("pos") instanceof ListTag<?> list) {
                for (int i = 0; i < Math.min(3, list.size()); i++) {
                    final Tag entry = list.get(i);
                    if (entry instanceof IntTag value) {
                        position[i] = value.asInt();
                    }
                }
            }
            final int dimensionId = data.get("dim") instanceof NumberTag dim ? dim.asInt() : 0;
            final int status = data.get("status") instanceof NumberTag value ? value.asByte() : 0;
            final Dimension dimension = Dimension.getByValue(dimensionId);
            if (status != STATUS_VALID || dimension == null) {
                return INVALID;
            }
            return new Record(true, new GlobalBlockPosition(dimension.getKey(), position[0], position[1], position[2]));
        }
    }

}
