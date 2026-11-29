/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import net.lenni0451.mcstructs_bedrock.forms.types.CustomForm;

/**
 * The server settings form of the settings screen that the frontend has open. Like the native settings screen, one
 * request yields at most one form, and that form gets exactly one ModalFormResponse.
 */
public final class ServerSettingsFormStorage implements StorableObject {

    private boolean requested;
    private int formId;
    private CustomForm form;

    /** Starts a settings screen and returns the unanswered form of the previous one, if any. */
    public Pending open() {
        final Pending previous = this.form == null ? null : new Pending(this.formId, this.form);
        this.requested = true;
        this.form = null;
        return previous;
    }

    /** Accepts the first form for the open settings screen. */
    public boolean receive(final int formId, final CustomForm form) {
        if (!this.requested || this.form != null) {
            return false;
        }
        this.formId = formId;
        this.form = form;
        return true;
    }

    public CustomForm form(final int formId) {
        return this.form != null && this.formId == formId ? this.form : null;
    }

    /** Ends the settings screen after its form was answered. */
    public void close() {
        this.requested = false;
        this.form = null;
    }

    public record Pending(int formId, CustomForm form) { }

}
