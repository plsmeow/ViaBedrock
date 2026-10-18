/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import java.util.ArrayList;
import java.util.List;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.model.NativeHudMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.HudChatUi;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.api.resourcepack.ui.UiFactoryInstances;

/** Bounded notification history; stable creation IDs let the client retain each authored animation clock. */
public final class NativeHudChatState implements StorableObject {

    private static final int MAX_NOTIFICATIONS = 15;
    private final List<UiFactoryInstances.Instance> instances = new ArrayList<>();
    private long nextId;

    public Presentation update(final String text, final JsonUiProgram program, final int context) {
        final var instance = HudChatUi.instance(this.nextId + 1, text);
        final var candidate = new HudChatUi(text, List.of(instance));
        final boolean javaVisible = candidate.javaVisible(program);
        final var preview = candidate.resolve(program);
        if (preview == null) {
            return new Presentation(true, null);
        }
        if (!HudChatUi.hasContent(preview)) {
            return new Presentation(javaVisible, null);
        }
        final var next = new ArrayList<>(this.instances);
        next.add(instance);
        if (next.size() > MAX_NOTIFICATIONS) {
            next.removeFirst();
        }
        final var scene = new HudChatUi(text, next).resolve(program);
        if (scene == null) {
            return new Presentation(true, null);
        }
        this.instances.clear();
        this.instances.addAll(next);
        this.nextId++;
        return new Presentation(javaVisible, new NativeHudInputs(context, NativeHudInputs.Kind.CHAT,
                NativeHudInputs.chat(text, next).toString(), false, NativeHudMessage.ANIMATION_LIFETIME));
    }

    public record Presentation(boolean javaVisible, NativeHudInputs notification) { }

}
