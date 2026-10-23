/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.definition;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageIntegerFormatTest {

    @Test
    void preservesNativePrecisionAndUnsignedSignFlags() {
        assertEquals("+0", LanguageIntegerFormat.format("%+.0d", 0));
        assertEquals("  +001", LanguageIntegerFormat.format("%+06.3u", 1));
    }

}
