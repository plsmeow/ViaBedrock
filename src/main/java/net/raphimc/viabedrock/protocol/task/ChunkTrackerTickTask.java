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
package net.raphimc.viabedrock.protocol.task;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.RejectedExecutionException;

public class ChunkTrackerTickTask implements Runnable {

    private final Set<ChunkTracker> scheduled = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<>()));

    @Override
    public void run() {
        for (UserConnection info : Via.getManager().getConnectionManager().getConnections()) {
            final ChunkTracker chunkTracker = info.get(ChunkTracker.class);
            if (chunkTracker != null && this.scheduled.add(chunkTracker)) {
                try {
                    info.getChannel().eventLoop().execute(() -> {
                        try {
                            // A dimension change can replace this tracker while its tick is queued.
                            if (!info.getChannel().isActive() || info.get(ChunkTracker.class) != chunkTracker) {
                                return;
                            }
                            chunkTracker.tick();
                        } catch (final Throwable e) {
                            BedrockProtocol.kickForIllegalState(info, "Error ticking chunk tracker. See console for details.", e);
                        } finally {
                            this.scheduled.remove(chunkTracker);
                        }
                    });
                } catch (final RejectedExecutionException stopped) {
                    this.scheduled.remove(chunkTracker);
                }
            }
        }
    }

}
