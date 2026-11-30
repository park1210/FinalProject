package com.example.photoviewer;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Must be invoked from a background thread, not the Android UI thread. */
public final class GameApiClient {
    private final Context context;
    private final String baseUrl;
    private final String token;

    public GameApiClient(Context context, String baseUrl, String token) {
        this.context = context.getApplicationContext();
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
        this.token = token.trim();
        if (!this.baseUrl.startsWith("http://") && !this.baseUrl.startsWith("https://")) {
            throw new IllegalArgumentException("Server URL must start with http:// or https://");
        }
        if (this.token.isEmpty()) throw new IllegalArgumentException("Player token is required");
    }

    private HttpURLConnection connection(String path, String method) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(60000);
        connection.setRequestMethod(method);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "Token " + token);
        connection.setRequestProperty("Accept", "application/json");
        return connection;
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream stream = in; ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[8192];
            int n;
            while ((n = stream.read(bytes)) != -1) result.write(bytes, 0, n);
            return new String(result.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String responseBody(HttpURLConnection conn) throws Exception {
        int status = conn.getResponseCode();
        String body = readAll(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
        if (status < 200 || status >= 300) {
            throw new IOException("HTTP " + status + " " + body);
        }
        return body;
    }

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private void filePart(OutputStream out, String boundary, String name, Uri uri) throws Exception {
        String mime = context.getContentResolver().getType(uri);
        if (mime == null || !mime.startsWith("image/")) {
            throw new IllegalArgumentException("Choose a valid image for " + name);
        }
        String suffix = "image/png".equals(mime) ? ".png" : ".jpg";
        write(out, "--" + boundary + "\r\n");
        write(out, "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + name + suffix + "\"\r\n");
        write(out, "Content-Type: " + mime + "\r\n\r\n");
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Cannot open image " + uri);
            byte[] bytes = new byte[8192];
            int n;
            while ((n = input.read(bytes)) != -1) out.write(bytes, 0, n);
        }
        write(out, "\r\n");
    }

    public JSONObject createGame(
            Uri before,
            Uri after
    ) throws Exception {

        String boundary = "Boundary" +
                UUID.randomUUID().toString().replace("-", "");

        // 요청 전체를 먼저 구성하여 정확한 Content-Length를 계산
        ByteArrayOutputStream body = new ByteArrayOutputStream();

        filePart(body, boundary, "before_image", before);
        filePart(body, boundary, "after_image", after);
        write(body, "--" + boundary + "--\r\n");

        byte[] payload = body.toByteArray();

        // Django 서버의 이미지당 10MB 제한을 고려한 요청 크기 검사
        if (payload.length > 21 * 1024 * 1024) {
            throw new IOException("업로드 데이터가 너무 큽니다.");
        }

        HttpURLConnection conn = connection(
                "/api/game/",
                "POST"
        );

        try {
            conn.setDoOutput(true);

            // Chunked 대신 Content-Length가 있는 요청
            conn.setFixedLengthStreamingMode(payload.length);

            conn.setRequestProperty(
                    "Content-Type",
                    "multipart/form-data; boundary=" + boundary
            );

            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }

            return new JSONObject(responseBody(conn));

        } finally {
            conn.disconnect();
        }
    }

    public JSONObject submitGroundTruth(String id, JSONArray items, boolean publish) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("items", items);
        payload.put("publish_to_blog", publish);
        HttpURLConnection conn = connection("/api/game/" + id + "/ground-truth/", "POST");
        try {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] data = payload.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = conn.getOutputStream()) { out.write(data); }
            return new JSONObject(responseBody(conn));
        } finally { conn.disconnect(); }
    }

    public JSONObject getGame(String id) throws Exception {
        HttpURLConnection conn = connection("/api/game/" + id + "/", "GET");
        try { return new JSONObject(responseBody(conn)); }
        finally { conn.disconnect(); }
    }

    public JSONArray getGames() throws Exception {
        HttpURLConnection conn = connection("/api/game/", "GET");
        try { return new JSONArray(responseBody(conn)); }
        finally { conn.disconnect(); }
    }
}
