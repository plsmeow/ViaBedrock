/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.task;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.packet.HudPackets;
import net.raphimc.viabedrock.protocol.storage.NativeToastQueue;

/** Advances queued ToastRequest toasts once per tick on each connection's event loop. */
public class NativeToastTickTask implements Runnable {

    @Override
    public void run() {
        for (UserConnection info : Via.getManager().getConnectionManager().getConnections()) {
            final NativeToastQueue toasts = info.get(NativeToastQueue.class);
            if (toasts != null) {
                info.getChannel().eventLoop().submit(() -> {
                    if (!info.getChannel().isActive()) {
                        return;
                    }

                    try {
                        HudPackets.presentToast(info, toasts.tick());
                    } catch (final Throwable e) {
                        BedrockProtocol.kickForIllegalState(info, "Error ticking toasts. See console for details.", e);
                    }
                });
            }
        }
    }

}
