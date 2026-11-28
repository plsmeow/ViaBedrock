/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class BlobDbTest {

    @Test
    void saveWritesQueuedBlobsWithoutWaitingForTheBackgroundWriter(@TempDir final File directory) throws Exception {
        final BlobDb db = new BlobDb(directory);
        try {
            db.putNow(1L, new byte[]{1, 2, 3});
            db.queuePut(2L, new byte[]{4, 5, 6});
            // The shutdown hook saves while blobs are still queued. Saving used to wait for the writer thread,
            // which was blocked on the lock that save held.
            assertTimeoutPreemptively(Duration.ofSeconds(5), db::save);
        } finally {
            db.close();
        }

        final BlobDb reopened = new BlobDb(directory);
        try {
            assertArrayEquals(new byte[]{1, 2, 3}, reopened.get(1L));
            assertArrayEquals(new byte[]{4, 5, 6}, reopened.get(2L));
        } finally {
            reopened.close();
        }
    }

    @Test
    void saveKeepsBlobsThatWereOnlyQueued(@TempDir final File directory) throws Exception {
        final BlobDb db = new BlobDb(directory);
        try {
            db.queuePut(7L, new byte[]{7});
            db.save();
        } finally {
            db.close();
        }

        final BlobDb reopened = new BlobDb(directory);
        try {
            assertArrayEquals(new byte[]{7}, reopened.get(7L));
        } finally {
            reopened.close();
        }
    }

}
