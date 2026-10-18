package net.raphimc.viabedrock.netty;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class DisconnectHandlerTest {

    @Test
    void localCloseStillSendsOneDisconnectAndPropagatesItsCompletion() {
        final var transport = new Transport();
        final var channel = new EmbeddedChannel(true, true, transport, new DisconnectHandler());
        try {
            channel.pipeline().fireUserEventTriggered(new Object());
            final var close = channel.close();
            channel.runPendingTasks();
            assertTrue(close.isSuccess());
            assertFalse(channel.isActive());
            assertEquals(1, transport.disconnects);
            assertEquals(1, transport.closes);
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void packetsKeepFlowUntilTheApplicationClosesTheSession() {
        final var application = new Application();
        final var channel = new EmbeddedChannel(true, true, new PendingDisconnectTransport(), new DisconnectHandler(), application);
        final ByteBuf queued = Unpooled.wrappedBuffer(new byte[]{63, 0, 0});
        try {
            channel.pipeline().fireChannelRead(Unpooled.wrappedBuffer(new byte[]{5}));
            assertEquals(1, application.received.size());

            channel.close();
            assertTrue(channel.isOpen(), "The transport is still completing the disconnect");
            channel.pipeline().fireChannelRead(queued);

            assertEquals(1, application.received.size());
            assertEquals(0, queued.refCnt());
        } finally {
            application.received.forEach(ByteBuf::release);
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void packetsAfterDisconnectInTheSameBatchAreDiscarded() {
        final Application application = new Application() {
            @Override
            public void channelRead(final ChannelHandlerContext ctx, final Object msg) {
                super.channelRead(ctx, msg);
                if (((ByteBuf) msg).getByte(0) == 5) {
                    ctx.channel().close(); // The Java client leaves the session when it handles Disconnect.
                }
            }
        };
        final var channel = new EmbeddedChannel(true, true, new PendingDisconnectTransport(), new DisconnectHandler(),
                new BatchLengthCodec(), application);
        final ByteBuf batch = Unpooled.wrappedBuffer(new byte[]{1, 9, 1, 5, 3, 63, 0, 0, 1, 14});
        try {
            channel.pipeline().fireChannelRead(batch);
            assertEquals(List.of(9, 5), application.received.stream().map(packet -> (int) packet.getByte(0)).toList());
            application.received.forEach(ByteBuf::release);
            assertEquals(0, batch.refCnt(), "The discarded remainder is released");
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    private static class Application extends ChannelInboundHandlerAdapter {

        private final List<ByteBuf> received = new ArrayList<>();

        @Override
        public void channelRead(final ChannelHandlerContext ctx, final Object msg) {
            this.received.add((ByteBuf) msg);
        }

    }

    private static final class PendingDisconnectTransport extends ChannelOutboundHandlerAdapter {

        @Override
        public void disconnect(final ChannelHandlerContext ctx, final ChannelPromise promise) {
            // Simulate a transport that completes its disconnect asynchronously.
        }

    }

    private static final class Transport extends ChannelOutboundHandlerAdapter {

        private int disconnects;
        private int closes;

        @Override
        public void disconnect(final ChannelHandlerContext ctx, final ChannelPromise promise) {
            this.disconnects++;
            ctx.pipeline().close().addListener(future -> {
                if (future.isSuccess()) {
                    promise.trySuccess();
                } else {
                    promise.tryFailure(future.cause());
                }
            });
        }

        @Override
        public void close(final ChannelHandlerContext ctx, final ChannelPromise promise) {
            this.closes++;
            ctx.close(promise);
        }

    }

}
