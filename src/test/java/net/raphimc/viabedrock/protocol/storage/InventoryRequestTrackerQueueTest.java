/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryRequestTrackerQueueTest {

    @Test
    void queuedClicksUseStateUpdatedByThePreviousResponse() {
        final Fixture fixture = new Fixture();
        fixture.container.netId = 11;
        assertTrue(fixture.requests.queueClick(fixture.container, 0, (short) 0, (byte) 0, ContainerInput.PICKUP));
        assertTrue(fixture.requests.queueClick(fixture.container, 1, (short) 1, (byte) 0, ContainerInput.PICKUP));

        fixture.requests.drainQueuedInteractions();
        assertEquals(List.of(11), fixture.container.netIdsAtClick);
        assertTrue(fixture.requests.hasPending());

        fixture.container.netId = 37;
        fixture.requests.removeRequest(fixture.container.requestIds.get(0));
        fixture.requests.drainQueuedInteractions();
        assertEquals(List.of(11, 37), fixture.container.netIdsAtClick);
        assertTrue(fixture.requests.hasPending());
    }

    @Test
    void closingTheOriginalScreenDiscardsQueuedClicks() {
        final Fixture fixture = new Fixture();
        assertTrue(fixture.requests.queueClick(fixture.container, 0, (short) 0, (byte) 0, ContainerInput.PICKUP));

        fixture.inventory.markPendingClose(fixture.container);
        fixture.requests.drainQueuedInteractions();

        assertTrue(fixture.container.netIdsAtClick.isEmpty());
        assertFalse(fixture.requests.hasPending());
    }

    @Test
    void globalInventoryInteractionsWaitForOpenAcknowledgementAfterLocalScreenClose() {
        final Fixture fixture = new Fixture();
        final List<Integer> applied = new ArrayList<>();
        assertTrue(fixture.requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {
            @Override
            public Container container() {
                return fixture.container;
            }

            @Override
            public boolean isScreenInteraction() {
                return false;
            }

            @Override
            public boolean apply() {
                applied.add(1);
                return true;
            }
        }));
        assertTrue(fixture.requests.beginInventoryOpen());
        fixture.requests.clearQueuedScreenInteractions();
        fixture.requests.drainQueuedInteractions();
        assertTrue(applied.isEmpty());
        assertTrue(fixture.requests.isWaitingForInventoryOpen());

        fixture.requests.handleInventoryOpen(fixture.container);
        assertEquals(List.of(1), applied);
        assertFalse(fixture.requests.isWaitingForInventoryOpen());
    }

    private static final class Fixture {

        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final TestContainer container = new TestContainer(this.user, this.requests);

        private Fixture() {
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.inventory.setCurrentContainer(this.container);
        }
    }

    private static final class TestContainer extends Container {

        private final InventoryRequestTracker requests;
        private final List<Integer> netIdsAtClick = new ArrayList<>();
        private final List<Integer> requestIds = new ArrayList<>();
        private int netId;

        private TestContainer(final UserConnection user, final InventoryRequestTracker requests) {
            super(user, (byte) 5, ContainerType.CONTAINER, null, null, 9);
            this.requests = requests;
        }

        @Override
        public boolean handleClick(final int revision, final short javaSlot, final byte button,
                                   final ContainerInput action) {
            this.netIdsAtClick.add(this.netId);
            final int requestId = this.requests.nextRequestId();
            this.requestIds.add(requestId);
            this.requests.addRequest(new InventoryRequestStorage(
                    new ItemStackRequestInfo(requestId, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                    revision, null, List.of()));
            return true;
        }
    }

}
