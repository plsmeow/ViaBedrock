/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.model.NativeHudMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.HudActionbarUi;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.SetTitlePacket_TitleType;

/** Action-bar instances expire independently; title clear, reset and timing packets do not affect them. */
public final class NativeHudActionbarState implements StorableObject {

    private boolean nativeActionbar;

    public NativeHudInputs update(final SetTitlePacket_TitleType type, final String text, final ResourcePackStorage resources, final int context) {
        if (type != SetTitlePacket_TitleType.Actionbar && type != SetTitlePacket_TitleType.ActionbarTextObject) {
            return null;
        }
        if (text.isEmpty()) {
            return null;
        }
        final var scene = new HudActionbarUi(text).resolve(resources.getJsonUiProgram());
        if (scene == null) {
            if (!this.nativeActionbar) {
                return null;
            }
            this.nativeActionbar = false;
            return NativeHudInputs.clear(context, NativeHudInputs.Kind.ACTIONBAR);
        }
        this.nativeActionbar = true;
        return new NativeHudInputs(context, NativeHudInputs.Kind.ACTIONBAR, NativeHudInputs.actionbar(text).toString(), true,
                NativeHudMessage.ANIMATION_LIFETIME);
    }

}
