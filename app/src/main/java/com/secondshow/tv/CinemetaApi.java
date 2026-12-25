package com.secondshow.tv;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** No-key Cinemeta metadata client using Stremio's direct v3 endpoint. */
public final class CinemetaApi {
    private static final String BASE = "https://v3-cinemeta.strem.io";

    private CinemetaApi() { }

    public static JSONObject catalog(String type, String catalogId,
                                     String extraName, String extraValue) throws Exception {
        String safeType = "series".equals(type) ? "series" : "movie";
        String safeCatalog = "imdbRating".equals(catalogId) || "year".equals(catalogId)
                ? catalogId : "top";
        StringBuilder url = new StringBuilder(BASE).append("/catalog/")
                .append(safeType).append("/").append(safeCatalog);
        if (extraName != null && !extraName.trim().isEmpty()
                && extraValue != null && !extraValue.trim().isEmpty()) {
            url.append("/").append(extraName).append("=").append(pathEncode(extraValue.trim()));
        }
        url.append(".json");
        return getJson(url.toString());
    }

    public static JSONObject metadata(String type, String imdbId) throws Exception {
        String safeType = "series".equals(type) ? "series" : "movie";
        if (imdbId == null || !imdbId.matches("tt[0-9]+")) {
            throw new IllegalArgumentException("This title has no valid IMDb ID.");
        }
        return getJson(BASE + "/meta/" + safeType + "/" + imdbId + ".json");
    }

    public static byte[] downloadImage(String address) throws Exception {
        if (address == null || !address.startsWith("https://")) {
            throw new IllegalArgumentException("Poster URL must use HTTPS.");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "SecondShow/3.0 AndroidTV");
        try {
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IllegalStateException("Image server returned HTTP " + status);
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                return output.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject getJson(String address) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(15000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "SecondShow/3.0 AndroidTV");
                int status = connection.getResponseCode();
                InputStream stream = status >= 200 && status < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                StringBuilder body = new StringBuilder();
                if (stream != null) {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) body.append(line);
                    }
                }
                if (status < 200 || status >= 300) {
                    throw new IllegalStateException("Cinemeta returned HTTP " + status);
                }
                return new JSONObject(body.toString());
            } catch (Exception error) {
                last = error;
                if (attempt == 0) {
                    try { Thread.sleep(500); } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw error;
                    }
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw last == null ? new IllegalStateException("Cinemeta is unavailable.") : last;
    }

    private static String pathEncode(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
    }
}
