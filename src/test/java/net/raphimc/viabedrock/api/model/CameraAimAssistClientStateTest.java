/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistRegistry.ActorKey;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistRegistry.Settings;
import net.raphimc.viabedrock.protocol.model.CameraPreset;
import net.raphimc.viabedrock.protocol.model.CameraPresetRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class CameraAimAssistClientStateTest {

    @Test
    void fragmentedCatalogAndMoreThanOnePacketOfPrioritiesReplaceStateAtomically() {
        final var state = new CameraAimAssistClientState();
        final var actor = UUID.randomUUID();
        final var lifetime = UUID.randomUUID();
        state.accept(0, new CameraAimAssistMessage.Binding(1, actor, lifetime, -3, 7, -11, 23, true));
        final var previous = view(false);
        deliver(state, 2, false, previous);
        final var previousPolicies = state.policies();
        final var target = view(true);
        final var messages = fragments(3, true, target);
        assertTrue(messages.size() > 1);
        for (int i = 0; i < messages.size() - 1; i++) {
            assertFalse(state.accept(0, wire(messages.get(i))));
            assertEquals(previous, state.view());
            assertSame(previousPolicies, state.policies());
            assertEquals(2, state.viewSequence());
            assertNotNull(state.binding(actor, _ -> lifetime));
        }
        assertTrue(state.accept(0, wire(messages.getLast())));
        assertEquals(target, state.view());
        assertNotSame(previousPolicies, state.policies());
        final var excludedName = target.definitions().presets().getFirst().blocks().getFirst();
        final var excluded = state.policies().select("probe:assist", "").block(excludedName, List.of(), new CameraRaycast.Box(0, 0, 0, 1, 1, 1), false, 0);
        assertTrue(excluded.excluded());
        assertEquals(3, state.viewSequence());
        assertEquals(6000, state.view().actorPriorities().size());
        assertNull(state.binding(actor, _ -> lifetime));
        assertFalse(state.accept(0, messages.getLast()));
    }

    @Test
    void reusedActorIdsAndLateRemovalsCannotCrossLifetimeOrConnectionBoundaries() {
        final var state = new CameraAimAssistClientState();
        final var actor = UUID.randomUUID();
        final var first = UUID.randomUUID();
        final var second = UUID.randomUUID();
        state.accept(0, wire(new CameraAimAssistMessage.Binding(1, actor, first, 10, 1, 2, 3, false)));
        assertNull(state.binding(actor, _ -> null));
        assertNotNull(state.binding(actor, _ -> first));
        state.accept(0, wire(new CameraAimAssistMessage.Binding(2, actor, second, 10, 4, 5, 6, false)));
        assertNull(state.binding(actor, _ -> first));
        state.accept(0, wire(new CameraAimAssistMessage.Remove(3, actor, first)));
        assertEquals(6, state.binding(actor, _ -> second).actorId());
        assertFalse(state.accept(0, new CameraAimAssistMessage.Remove(2, actor, second)));
        state.clear();
        assertSame(CameraAimAssistPolicies.EMPTY, state.policies());
        assertEquals(1, state.generation());
        assertEquals(-1, state.viewSequence());
        assertFalse(state.accept(0, new CameraAimAssistMessage.Binding(4, actor, first, 10, 1, 2, 3, false)));
        assertTrue(state.accept(1, new CameraAimAssistMessage.Binding(0, actor, second, 10, 4, 5, 6, false)));
        state.accept(1, wire(new CameraAimAssistMessage.Withdraw(1)));
        assertNull(state.view());
        assertSame(CameraAimAssistPolicies.EMPTY, state.policies());
        assertNull(state.binding(actor, _ -> second));
    }

    @Test
    void interruptedAndMalformedTransfersRetainAcceptedViewAndRejectOldFragments() {
        final var state = new CameraAimAssistClientState();
        final var old = view(false);
        deliver(state, 1, false, old);
        final var policies = state.policies();
        final var messages = fragments(2, false, view(true));
        state.accept(0, messages.getFirst());
        final var actor = UUID.randomUUID();
        final var lifetime = UUID.randomUUID();
        state.accept(0, new CameraAimAssistMessage.Binding(3, actor, lifetime, 1, 0, 0, 0, false));
        assertFalse(state.accept(0, messages.getLast()));
        assertEquals(old, state.view());
        assertSame(policies, state.policies());
        final byte[] valid = CameraAimAssistMessage.encode(view(false));
        final byte[] malformed = Arrays.copyOf(valid, valid.length + 1);
        final var bad = new CameraAimAssistMessage.Fragment(4, true, malformed.length, 0, malformed);
        assertThrows(IllegalArgumentException.class, () -> state.accept(0, bad));
        assertEquals(old, state.view());
        assertSame(policies, state.policies());
        assertNotNull(state.binding(actor, _ -> lifetime));
        final var skipped = new CameraAimAssistMessage.Fragment(5, true, valid.length, 1, Arrays.copyOfRange(valid, 1, valid.length));
        assertThrows(IllegalArgumentException.class, () -> state.accept(0, skipped));
        deliver(state, 6, false, view(false));
        assertEquals(old, state.view());
        assertSame(policies, state.policies());
        assertNotNull(state.binding(actor, _ -> lifetime));
    }

    @Test
    void nativeInputCachesLiveUntilDeactivationAndSurviveDefinitionOrSettingChanges() {
        final var state = new CameraAimAssistClientState();
        final var first = view(false);
        deliver(state, 1, false, first);
        final var frame = state.frame();
        final var held = state.heldItem();
        assertNotNull(frame);
        assertNotNull(held);
        held.capture(1, false, "minecraft:stick", first.active().preset(), state.policies(), false);
        final var category = held.category();
        final var changed = new CameraAimAssistView(view(true).definitions(), new Settings("", 40, 30, 8, false, false), null, Map.of(), null);
        deliver(state, 2, false, changed);
        assertSame(frame, state.frame());
        assertSame(held, state.heldItem());
        assertEquals(category, held.category());
        deliver(state, 3, false, new CameraAimAssistView(changed.definitions(), null, null, Map.of(), null));
        assertNull(state.frame());
        assertNull(state.heldItem());
        deliver(state, 4, false, first);
        assertNotSame(frame, state.frame());
        assertNotSame(held, state.heldItem());
        assertEquals("", state.heldItem().item());
        assertEquals("", state.heldItem().category());
        state.clear();
        assertNull(state.frame());
        assertNull(state.heldItem());
    }

    @Test
    void localActorReplacementResetsInputsWhileMetadataUpdatesAndStaleRemovalsRetainThem() {
        final var state = new CameraAimAssistClientState();
        final var actor = UUID.randomUUID();
        final var first = UUID.randomUUID();
        final var second = UUID.randomUUID();
        deliver(state, 1, false, view(false));
        state.accept(0, new CameraAimAssistMessage.Binding(2, actor, first, 10, 1, 2, 3, true));
        final var frame = state.frame();
        final var held = state.heldItem();
        state.accept(0, new CameraAimAssistMessage.Binding(3, actor, first, 10, 4, 5, 6, true));
        assertSame(frame, state.frame());
        assertSame(held, state.heldItem());
        deliver(state, 4, true, view(false));
        state.accept(0, new CameraAimAssistMessage.Binding(5, actor, first, 10, 4, 5, 6, true));
        assertSame(frame, state.frame());
        state.accept(0, new CameraAimAssistMessage.Binding(6, actor, second, 10, 4, 5, 6, true));
        assertNotSame(frame, state.frame());
        assertNotSame(held, state.heldItem());
        final var replacement = state.frame();
        state.accept(0, new CameraAimAssistMessage.Remove(7, actor, first));
        assertSame(replacement, state.frame());
        state.accept(0, new CameraAimAssistMessage.Remove(8, actor, second));
        assertNotSame(replacement, state.frame());
    }

    @Test
    void wireBoundsRejectInvalidFragmentsAndUnconsumedBindingFields() {
        assertThrows(IllegalArgumentException.class, () -> new CameraAimAssistMessage.Fragment(0, false, CameraAimAssistMessage.MAX_VIEW_BYTES + 1, 0, new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> new CameraAimAssistMessage.Fragment(0, false, 1, 1, new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> new CameraAimAssistMessage.Withdraw(-1));
        final var b = Unpooled.buffer();
        try {
            CameraAimAssistMessage.TYPE.write(b, new CameraAimAssistMessage.Binding(1, UUID.randomUUID(), UUID.randomUUID(), 1, 2, 3, 4, false));
            b.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> CameraAimAssistMessage.TYPE.read(b));
            b.clear().writeByte(3).writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> CameraAimAssistMessage.TYPE.read(b));
        } finally {
            b.release();
        }
    }

    private static CameraAimAssistView view(final boolean large) {
        final var names = large ? IntStream.range(0, 512).mapToObj(i -> i + ":" + "a".repeat(1000)).toList() : List.<String>of();
        final var preset = new CameraAimAssistData.Preset("probe:assist", names, List.of(), List.of(), List.of(), List.of(), List.of(), null, null);
        final var definitions = new CameraAimAssistData.Definitions(List.of(), List.of(preset), 0);
        final Map<ActorKey, Integer> priorities = new HashMap<>();
        for (int i = 0; i < (large ? 6000 : 1); i++) {
            priorities.put(new ActorKey(-3, 2, i), -i);
        }
        final var camera = new CameraPreset("probe:camera", "minecraft:free", null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null,
                new CameraPreset.AimAssist(null, 0, new net.raphimc.viabedrock.protocol.model.CameraInstruction.Vec2(30, 40), 8.5F), 255, false, null);
        return new CameraAimAssistView(definitions, new Settings("probe:assist", 30, 50, 12, true, true), 255, priorities,
                new CameraAimAssistView.Context(2, 7, 9, CameraPresetRegistry.Base.FREE, camera));
    }

    private static List<CameraAimAssistMessage> fragments(final long sequence, final boolean reset, final CameraAimAssistView view) {
        final var messages = new ArrayList<CameraAimAssistMessage>();
        CameraAimAssistMessage.split(sequence, reset, CameraAimAssistMessage.encode(view), messages::add);
        return messages;
    }

    private static void deliver(final CameraAimAssistClientState state, final long sequence, final boolean reset, final CameraAimAssistView view) {
        fragments(sequence, reset, view).forEach(message -> state.accept(state.generation(), wire(message)));
    }

    private static CameraAimAssistMessage wire(final CameraAimAssistMessage message) {
        final var b = Unpooled.buffer();
        try {
            CameraAimAssistMessage.TYPE.write(b, message);
            return CameraAimAssistMessage.TYPE.read(b);
        } finally {
            b.release();
        }
    }

}
