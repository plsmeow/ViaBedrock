/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Client-thread state with atomic view replacement and ordered, lifetime-scoped actor bindings. */
public final class CameraAimAssistClientState {

    private volatile long generation;
    private long sequence = -1;
    private long viewSequence = -1;
    private CameraAimAssistView view;
    private CameraAimAssistPolicies policies = CameraAimAssistPolicies.EMPTY;
    private CameraAimAssistFrame frame;
    private CameraAimAssistHeldItem heldItem;
    private CameraAimAssistMessage.Binding local;
    private final Map<UUID, CameraAimAssistMessage.Binding> bindings = new HashMap<>();
    private CameraAimAssistMessage.Fragment pending;
    private ByteArrayOutputStream bytes;

    public long generation() {
        return this.generation;
    }

    public long viewSequence() {
        return this.viewSequence;
    }

    public CameraAimAssistView view() {
        return this.view;
    }

    public CameraAimAssistPolicies policies() {
        return this.policies;
    }

    public CameraAimAssistFrame frame() {
        return this.frame;
    }

    public CameraAimAssistHeldItem heldItem() {
        return this.heldItem;
    }

    public CameraAimAssistMessage.Binding binding(final UUID actor, final Function<UUID, UUID> lifetime) {
        final var binding = this.bindings.get(actor);
        return binding != null && binding.lifetime().equals(lifetime.apply(actor)) ? binding : null;
    }

    public boolean accept(final long generation, final CameraAimAssistMessage message) {
        if (this.generation != generation || message.sequence() < this.sequence) {
            return false;
        }
        if (message instanceof CameraAimAssistMessage.Fragment fragment) {
            return this.fragment(fragment);
        }
        if (message.sequence() == this.sequence) {
            return false;
        }
        this.sequence = message.sequence();
        this.pending = null;
        this.bytes = null;
        switch (message) {
            case CameraAimAssistMessage.Binding binding -> {
                this.bindings.put(binding.actor(), binding);
                if (binding.localPlayer()) {
                    if (this.local == null || !this.local.actor().equals(binding.actor()) || !this.local.lifetime().equals(binding.lifetime())) {
                        this.resetInputs();
                    }
                    this.local = binding;
                } else if (this.local != null && this.local.actor().equals(binding.actor())) {
                    this.local = null;
                    this.resetInputs();
                }
            }
            case CameraAimAssistMessage.Remove remove -> {
                this.bindings.computeIfPresent(remove.actor(), (actor, binding) -> binding.lifetime().equals(remove.lifetime()) ? null : binding);
                if (this.local != null && this.local.actor().equals(remove.actor()) && this.local.lifetime().equals(remove.lifetime())) {
                    this.local = null;
                    this.resetInputs();
                }
            }
            case CameraAimAssistMessage.Withdraw _ -> {
                this.view = null;
                this.policies = CameraAimAssistPolicies.EMPTY;
                this.frame = null;
                this.heldItem = null;
                this.local = null;
                this.viewSequence = -1;
                this.bindings.clear();
            }
            default -> throw new IllegalArgumentException("Unexpected aim-assist message");
        }
        return true;
    }

    private void resetInputs() {
        final boolean active = this.view != null && this.view.active() != null;
        this.frame = active ? new CameraAimAssistFrame() : null;
        this.heldItem = active ? new CameraAimAssistHeldItem() : null;
    }

    private boolean fragment(final CameraAimAssistMessage.Fragment f) {
        if (f.sequence() == this.sequence && this.pending == null) {
            return false;
        }
        if (f.sequence() > this.sequence) {
            this.sequence = f.sequence();
            this.pending = f;
            this.bytes = new ByteArrayOutputStream(Math.min(f.totalLength(), CameraAimAssistMessage.FRAGMENT_BYTES));
        }
        if (this.pending == null || f.totalLength() != this.pending.totalLength() || f.resetBindings() != this.pending.resetBindings() || f.offset() != this.bytes.size()) {
            this.pending = null;
            this.bytes = null;
            throw new IllegalArgumentException("Out-of-order aim-assist fragment");
        }
        this.bytes.writeBytes(f.data());
        if (this.bytes.size() != f.totalLength()) {
            return false;
        }
        final var buffer = Unpooled.wrappedBuffer(this.bytes.toByteArray());
        this.pending = null;
        this.bytes = null;
        try {
            final var view = CameraAimAssistView.TYPE.read(buffer);
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Unexpected aim-assist view fields");
            }
            final var policies = this.view != null && this.view.definitions().equals(view.definitions())
                    ? this.policies : new CameraAimAssistPolicies(view.definitions());
            if (view.active() == null) {
                this.frame = null;
                this.heldItem = null;
            } else if (this.frame == null) {
                this.frame = new CameraAimAssistFrame();
                this.heldItem = new CameraAimAssistHeldItem();
            }
            this.view = view;
            this.policies = policies;
            this.viewSequence = f.sequence();
            if (f.resetBindings()) {
                this.bindings.clear();
            }
            return true;
        } finally {
            buffer.release();
        }
    }

    public void clear() {
        this.generation++;
        this.sequence = -1;
        this.viewSequence = -1;
        this.view = null;
        this.policies = CameraAimAssistPolicies.EMPTY;
        this.frame = null;
        this.heldItem = null;
        this.local = null;
        this.bindings.clear();
        this.pending = null;
        this.bytes = null;
    }

}
