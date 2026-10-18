/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.content;

import org.junit.jupiter.api.Test;

import java.util.zip.ZipException;

import static org.junit.jupiter.api.Assertions.*;

class ZipContentTest {

    @Test
    void rejectsArchivesWhoseHonestEntriesTogetherExceedTheExpandedLimit() throws Exception {
        final InMemoryContent content = new InMemoryContent();
        content.put("first", new byte[600]);
        content.put("second", new byte[600]);
        final byte[] archive = content.toZip();

        assertThrows(ZipException.class, () -> new ZipContent(archive, 1199));
        assertEquals(600, new ZipContent(archive, 1200).get("second").length);
    }

}
