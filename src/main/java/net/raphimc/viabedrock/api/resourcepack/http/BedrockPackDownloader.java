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
package net.raphimc.viabedrock.api.resourcepack.http;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

public class BedrockPackDownloader {

    private static final int TIMEOUT = 6000;

    private final URL url;

    public BedrockPackDownloader(final URL url) {
        this.url = url;
    }

    public int getContentLength() throws IOException {
        final HttpURLConnection connection = this.createConnection();
        connection.setRequestMethod("HEAD");
        connection.connect();
        this.checkResponseCode(connection);
        if (connection.getContentLength() < 0) {
            throw new IOException("Content-Length is not set");
        }
        return connection.getContentLength();
    }

    /** Reads at most the expected length, so a response cannot grow past the size checked before the download. */
    public byte[] download(final int maxBytes) throws IOException {
        final HttpURLConnection connection = this.createConnection();
        connection.setRequestMethod("GET");
        connection.connect();
        this.checkResponseCode(connection);
        try (var input = connection.getInputStream()) {
            final byte[] data = input.readNBytes(maxBytes + 1);
            if (data.length > maxBytes) {
                throw new IOException("Resource pack response exceeds " + maxBytes + " bytes");
            }
            return data;
        }
    }

    private HttpURLConnection createConnection() throws IOException {
        final HttpURLConnection connection = (HttpURLConnection) this.url.openConnection();
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT * 2);
        connection.setDoInput(true);
        connection.setDoOutput(false);
        connection.setInstanceFollowRedirects(true);
        // HttpURLConnection does not decode gzip, and a ZIP archive gains little from it.
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("Accept", "*/*");
        connection.setRequestProperty("User-Agent", "libhttpclient/1.0.0.0");
        connection.setRequestProperty("Cache-Control", "no-cache");
        return connection;
    }

    private void checkResponseCode(final HttpURLConnection connection) throws IOException {
        if (connection.getResponseCode() / 100 != 2) {
            throw new IOException("HTTP response code: " + connection.getResponseCode());
        }
    }

}
