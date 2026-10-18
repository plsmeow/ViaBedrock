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
package net.raphimc.viabedrock.api.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class FileSystemUtil {

    public static void writeAtomically(final Path path, final byte[] bytes) throws IOException {
        final Path temporary = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try {
            Files.write(temporary, bytes);
            moveAtomically(temporary, path);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static void moveAtomically(final Path source, final Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (final AtomicMoveNotSupportedException ignored) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Marks a cache file as used now. A read-only cache keeps serving the file with its previous time. */
    public static void touch(final Path path) {
        try {
            Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (final IOException readOnly) {
            // The file stays usable, only its eviction order is older.
        }
    }

    /**
     * Deletes the least recently modified files until the given files fit in the byte budget. Retained files and files
     * modified at or after {@code keepModifiedSince} stay even above the budget. Eviction errors never fail the caller.
     */
    public static void evictLeastRecentlyUsed(final Collection<Path> files, final long maxBytes, final Set<Path> retained, final long keepModifiedSince) {
        final List<CacheFile> entries = files.stream().map(CacheFile::of).sorted(Comparator.comparingLong(CacheFile::modified)).toList();
        long bytes = entries.stream().mapToLong(CacheFile::bytes).sum();
        for (final CacheFile entry : entries) {
            if (bytes <= maxBytes) {
                break;
            }
            if (entry.modified() < keepModifiedSince && !retained.contains(entry.path())) {
                try {
                    Files.deleteIfExists(entry.path());
                    bytes -= entry.bytes();
                } catch (final IOException | RuntimeException unavailable) {
                    // Another process may hold or have removed the file.
                }
            }
        }
    }

    public static Map<Path, byte[]> getFilesInDirectory(final String assetPath) throws IOException, URISyntaxException {
        final Path path = getPath(FileSystemUtil.class.getClassLoader().getResource(assetPath).toURI());
        return getFilesInPath(path);
    }

    @SuppressWarnings({"DuplicateExpressions", "resource"})
    private static Path getPath(final URI uri) throws IOException {
        try {
            return Paths.get(uri);
        } catch (final FileSystemNotFoundException e) {
            FileSystems.newFileSystem(uri, Collections.emptyMap());
            return Paths.get(uri);
        }
    }

    private static Map<Path, byte[]> getFilesInPath(final Path path) throws IOException {
        try (Stream<Path> stream = Files.list(path)) {
            return stream
                .filter(Files::isRegularFile)
                .sorted(Comparator.comparing(Path::toString))
                .collect(Collectors.toMap(f -> f, f -> {
                    try {
                        return Files.readAllBytes(f);
                    } catch (final IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }, (u, v) -> {
                    throw new IllegalStateException("Duplicate key");
                }, LinkedHashMap::new));
        }
    }

    private FileSystemUtil() {
    }

    private record CacheFile(Path path, long bytes, long modified) {

        private static CacheFile of(final Path path) {
            try {
                return new CacheFile(path, Files.size(path), Files.getLastModifiedTime(path).toMillis());
            } catch (final IOException missing) {
                return new CacheFile(path, 0, Long.MAX_VALUE);
            }
        }
    }

}
