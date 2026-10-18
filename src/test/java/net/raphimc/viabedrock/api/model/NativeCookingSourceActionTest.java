/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class NativeCookingSourceActionTest {

    private static final NativeCookingControl SOURCE = new NativeCookingControl(7, 11, 12, 13, 14, 15,
            NativeCookingControl.Mode.ACTIVATE);

    @ParameterizedTest
    @EnumSource(NativeCookingSourceAction.Kind.class)
    void sourceActionAndAdmissionRetainEverySnapshotFieldAndTransferBudget(final NativeCookingSourceAction.Kind kind) {
        final var action = new NativeCookingSourceAction(SOURCE, 0, 38, 4, kind, 16);
        final var bytes = Unpooled.buffer();
        try {
            NativeCookingSourceAction.TYPE.write(bytes, action);
            assertEquals(action, NativeCookingSourceAction.TYPE.read(bytes));
            assertFalse(bytes.isReadable());
            bytes.clear();
            final var result = new NativeCookingSourceResult(action, true, false);
            NativeCookingSourceResult.TYPE.write(bytes, result);
            assertEquals(result, NativeCookingSourceResult.TYPE.read(bytes));
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
    }

    @Test
    void rejectsTrailingCommandsAndNonBooleanAdmissionFlags() {
        final var action = new NativeCookingSourceAction(SOURCE, 0, 3, 9, NativeCookingSourceAction.Kind.DRAW, 1);
        final var bytes = Unpooled.buffer();
        try {
            NativeCookingSourceAction.TYPE.write(bytes, action);
            bytes.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingSourceAction.TYPE.read(bytes));
            bytes.clear();
            NativeCookingSourceResult.TYPE.write(bytes, new NativeCookingSourceResult(action, true, true));
            bytes.setByte(bytes.writerIndex() - 1, 2);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingSourceResult.TYPE.read(bytes));
        } finally {
            bytes.release();
        }
    }

    @Test
    void rejectsMissingBudgetAndSlotsOutsideThePublishedMenu() {
        assertThrows(IllegalArgumentException.class, () -> new NativeCookingSourceAction(SOURCE, 0, 3, 0, NativeCookingSourceAction.Kind.DRAW, 1));
        assertThrows(IllegalArgumentException.class, () -> new NativeCookingSourceAction(SOURCE, 0, 39, 9, NativeCookingSourceAction.Kind.DRAW, 1));
        assertThrows(IllegalArgumentException.class, () -> new NativeCookingSourceAction(SOURCE, 0, 0, 9, NativeCookingSourceAction.Kind.TAP, 1));
    }

    @Test
    void retirementCannotChooseAnotherSourceFrameOrBudget() {
        final var start = new NativeCookingSourceAction(SOURCE, 0, 4, 9, NativeCookingSourceAction.Kind.DRAW, 1);
        assertTrue(new NativeCookingSourceAction(SOURCE, 0, 4, 9, NativeCookingSourceAction.Kind.RETIRE, 2).continues(start));
        final var newer = new NativeCookingControl(7, 11, 13, 13, 14, 15, NativeCookingControl.Mode.ACTIVATE);
        assertFalse(new NativeCookingSourceAction(newer, 0, 4, 9, NativeCookingSourceAction.Kind.RETIRE, 2).continues(start));
        assertFalse(new NativeCookingSourceAction(SOURCE, 0, 4, 4, NativeCookingSourceAction.Kind.RETIRE, 2).continues(start));
    }

}
