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
package net.raphimc.viabedrock.netty;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;

public class DisconnectHandler extends ChannelDuplexHandler {

    public static final String NAME = "viabedrock-disconnect-handler";

    private boolean calledDisconnect = false;
    private boolean closed = false;

    /** Whether the session behind this pipeline was closed locally or by its transport. */
    public static boolean isClosed(final ChannelHandlerContext ctx) {
        final DisconnectHandler handler = ctx.pipeline().get(DisconnectHandler.class);
        return !ctx.channel().isOpen() || handler != null && handler.closed;
    }

    @Override
    public void channelRead(final ChannelHandlerContext ctx, final Object msg) throws Exception {
        // Queued packets must not reach the application after it leaves the Bedrock session.
        if (this.closed || !ctx.channel().isOpen()) {
            ReferenceCountUtil.release(msg);
            return;
        }
        super.channelRead(ctx, msg);
    }

    @Override
    public void close(final ChannelHandlerContext ctx, final ChannelPromise promise) throws Exception {
        this.closed = true;
        if (ctx.channel().isActive() && !this.calledDisconnect) {
            this.calledDisconnect = true;
            ctx.disconnect(promise); // Send disconnect notification to the server and close the channel
        } else {
            super.close(ctx, promise);
        }
    }

}
