/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import io.netty.channel.DefaultEventLoop;
import net.raphimc.viabedrock.api.resourcepack.ResourcePackExecutor;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class BlockStatePreparationTest {

    @Test
    void saturatedWorkersFailTheJoinWithoutBuildingBlockStatesOnTheEventLoop() throws Exception {
        final ResourcePackExecutor workers = new ResourcePackExecutor(1, 1, "block-state-test");
        final DefaultEventLoop loop = new DefaultEventLoop();
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch running = new CountDownLatch(1);
        final AtomicBoolean built = new AtomicBoolean();
        final AtomicBoolean published = new AtomicBoolean();
        final CompletableFuture<Throwable> failed = new CompletableFuture<>();
        try {
            // One running and one queued preparation fill the bounded pool.
            workers.submit(() -> {
                running.countDown();
                try {
                    return release.await(5, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    throw new IllegalStateException(interrupted);
                }
            });
            assertTrue(running.await(5, TimeUnit.SECONDS));
            workers.submit(() -> true);

            loop.submit(() -> JoinPackets.prepareBlockStates(workers::submit, loop, () -> true, () -> {
                built.set(true);
                return "block states";
            }, value -> published.set(true), error -> {
                assertTrue(loop.inEventLoop());
                failed.complete(error);
            })).get(5, TimeUnit.SECONDS);

            assertInstanceOf(RejectedExecutionException.class, failed.get(5, TimeUnit.SECONDS));
            assertFalse(built.get());
            assertFalse(published.get());
        } finally {
            release.countDown();
            workers.stop();
            loop.shutdownGracefully(0, 5, TimeUnit.SECONDS).sync();
        }
    }

    @Test
    void preparedBlockStatesPublishOnlyForTheCurrentJoin() throws Exception {
        final ResourcePackExecutor workers = new ResourcePackExecutor(1, 1, "block-state-test");
        final DefaultEventLoop loop = new DefaultEventLoop();
        final AtomicBoolean current = new AtomicBoolean(true);
        final CountDownLatch release = new CountDownLatch(1);
        final CompletableFuture<String> published = new CompletableFuture<>();
        try {
            loop.submit(() -> JoinPackets.prepareBlockStates(workers::submit, loop, current::get, () -> {
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (final InterruptedException interrupted) {
                    throw new IllegalStateException(interrupted);
                }
                return "stale";
            }, published::complete, published::completeExceptionally)).get(5, TimeUnit.SECONDS);
            // A transfer or disconnect replaces the join before the worker finishes.
            loop.submit(() -> current.set(false)).get(5, TimeUnit.SECONDS);
            release.countDown();
            workers.submit(() -> true).get(5, TimeUnit.SECONDS);
            loop.submit(() -> { }).get(5, TimeUnit.SECONDS);
            assertFalse(published.isDone());
        } finally {
            release.countDown();
            workers.stop();
            loop.shutdownGracefully(0, 5, TimeUnit.SECONDS).sync();
        }
    }

}
