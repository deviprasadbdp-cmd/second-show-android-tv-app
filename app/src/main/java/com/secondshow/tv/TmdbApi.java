package com.secondshow.tv;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Small dependency-free TMDB API client. All calls are made off the UI thread. */
public final class TmdbApi {
    private static final String BASE = "https://api.themoviedb.org/3";

    private TmdbApi() { }

    public static JSONObject get(String path, String token) throws Exception {
        return request("GET", path, token, null);
    }

    public static JSONObject post(String path, String token, JSONObject body) throws Exception {
        return request("POST", path, token, body);
    }

    private static JSONObject request(String method, String path, String token,
                                       JSONObject body) throws Exception {
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException("Add your TMDB API Read Access Token in Settings first.");
        }
        URL url = new URL(BASE + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setRequestProperty("Authorization", "Bearer " + token.trim());
        connection.setRequestProperty("accept", "application/json");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("User-Agent", "SecondShow/2.0 AndroidTV");
        try {
            if (body != null) {
                connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder response = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) response.append(line);
                }
            }
            if (status < 200 || status >= 300) {
                String message = response.length() == 0
                        ? "TMDB returned HTTP " + status
                        : response.toString();
                throw new IllegalStateException(message);
            }
            return new JSONObject(response.toString());
        } finally {
            connection.disconnect();
        }
    }

    public static byte[] download(String imageUrl) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(imageUrl).openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("User-Agent", "SecondShow/2.0 AndroidTV");
        try (InputStream input = connection.getInputStream();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toByteArray();
        } finally {
            connection.disconnect();
        }
    }
}
