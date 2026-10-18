/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.resourcepack.ui.HudTitleUi;
import net.raphimc.viabedrock.api.resourcepack.ui.UiRetainedBindings;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.SetTitlePacket_TitleType;

import java.util.function.LongSupplier;

/**
 * Native title data: text published to persistent HUD controls, a subtitle staged for the next title, and the
 * visible title factory. Bedrock 1.26.60.5 installed-client fixtures distinguish these lifetimes. A title creates
 * a factory from the staged subtitle and starts a title period. During that period a subtitle publishes at once,
 * also after Clear or Reset. After natural expiry it is only staged for the next title. Clear hides the factory
 * and keeps the published text. Reset keeps both and restores the default timing for later titles.
 */
public final class NativeHudTitleState implements StorableObject {

    private static final long NANOS_PER_TICK = 50_000_000L;

    private final LongSupplier clock;
    private String title = "";
    private String subtitle = "";
    private String staged = "";
    private Timing configuredTiming = Timing.DEFAULT;
    private Timing activeTiming = Timing.DEFAULT;
    private long periodEnd;
    private boolean period;
    private boolean factory;
    private boolean nativeTitle;
    private UiRetainedBindings factoryBindings = new UiRetainedBindings();
    private final UiRetainedBindings rootBindings = new UiRetainedBindings();

    public NativeHudTitleState() {
        this(System::nanoTime);
    }

    /** The clock supplies monotonic nanoseconds for the title period. */
    public NativeHudTitleState(final LongSupplier clock) {
        this.clock = clock;
    }

    /** The title text published to persistent controls. It outlives the factory on Clear, Reset and expiry. */
    public String title() {
        return this.title;
    }

    public String subtitle() {
        return this.subtitle;
    }

    /** Persistent HUD controls keep visibility_changed and once binding values across the connection's title updates. */
    public UiRetainedBindings rootBindings() {
        return this.rootBindings;
    }

    /** Returns the inputs a frontend resolves, or null when the native title does not change. */
    public NativeHudInputs update(final SetTitlePacket_TitleType type, final String text,
                                  final int in, final int hold, final int out, final ResourcePackStorage resources, final int context) {
        final boolean restart;
        switch (type) {
            case Title, TitleTextObject -> {
                // Native factory creation (event 13, 0x144b6ea70) clears the staged strings it consumes.
                this.title = text;
                this.subtitle = this.staged;
                this.staged = "";
                this.activeTiming = this.configuredTiming;
                this.periodEnd = this.clock.getAsLong() + this.activeTiming.ticks() * NANOS_PER_TICK;
                this.period = true;
                this.factory = true;
                this.factoryBindings = new UiRetainedBindings();
                restart = true;
            }
            case Subtitle, SubtitleTextObject -> {
                if (!this.inPeriod()) {
                    this.staged = text;
                    return null;
                }
                this.subtitle = text;
                if (!this.factory) {
                    return null;
                }
                restart = false;
            }
            case Times -> {
                // Native title instances retain the timing captured when their factory was created.
                this.configuredTiming = this.configuredTiming.update(in, hold, out);
                return null;
            }
            case Clear -> {
                this.factory = false;
                restart = false;
            }
            case Reset -> {
                // Reset leaves the visible factory and published text; it changes the timing of later titles.
                this.configuredTiming = Timing.DEFAULT;
                return null;
            }
            default -> {
                return null;
            }
        }
        final var inputs = NativeHudInputs.title(this.title, this.subtitle, this.activeTiming.fadeIn, this.activeTiming.stay,
                this.activeTiming.fadeOut, this.factoryBindings);
        final var scene = !this.factory || this.title.isEmpty() ? null
                : new HudTitleUi(this.title, this.subtitle, this.activeTiming.fadeIn, this.activeTiming.stay, this.activeTiming.fadeOut,
                this.factoryBindings).resolve(resources.getJsonUiProgram());
        if (scene == null) {
            if (!this.nativeTitle) {
                return null;
            }
            this.nativeTitle = false;
            return NativeHudInputs.clear(context, NativeHudInputs.Kind.TITLE);
        }
        this.nativeTitle = true;
        return new NativeHudInputs(context, NativeHudInputs.Kind.TITLE, inputs.toString(), restart, this.activeTiming.ticks());
    }

    private boolean inPeriod() {
        if (this.period && this.clock.getAsLong() - this.periodEnd >= 0) {
            this.period = false;
            this.factory = false;
            this.nativeTitle = false;
        }
        return this.period;
    }

    private record Timing(int fadeIn, int stay, int fadeOut) {

        private static final Timing DEFAULT = new Timing(10, 70, 20);

        private Timing update(final int in, final int hold, final int out) {
            return new Timing(in < 0 ? this.fadeIn : Math.min(in, 72000),
                    hold < 0 ? this.stay : Math.min(hold, 72000),
                    out < 0 ? this.fadeOut : Math.min(out, 72000));
        }

        private int ticks() {
            return this.fadeIn + this.stay + this.fadeOut;
        }

    }

}
