package com.example.photoviewer;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reads the actual Django GameSession; does not calculate or invent the score locally. */
public class GameResultActivity extends AppCompatActivity {
    private static final long POLL_MS = 3000L;
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView title, state, score, winner, counts, details, spatial, message;
    private ImageView beforeImage, afterImage;
    private Button refreshButton;
    private String server, gameId;
    private boolean active = false, requestInFlight = false, imagesRequested = false;
    private final Runnable poll = this::refresh;

    @Override protected void onCreate(Bundle stateBundle) {
        super.onCreate(stateBundle);
        setContentView(R.layout.activity_game_result);
        server = getIntent().getStringExtra("server");
        gameId = getIntent().getStringExtra("game_id");
        title = findViewById(R.id.result_title);
        state = findViewById(R.id.result_state);
        score = findViewById(R.id.result_score);
        winner = findViewById(R.id.result_winner);
        counts = findViewById(R.id.result_counts);
        details = findViewById(R.id.result_details);
        spatial = findViewById(R.id.result_spatial);
        message = findViewById(R.id.result_message);
        beforeImage = findViewById(R.id.result_before_image);
        afterImage = findViewById(R.id.result_after_image);
        refreshButton = findViewById(R.id.result_refresh);
        refreshButton.setOnClickListener(v -> refresh());
        findViewById(R.id.result_back).setOnClickListener(v -> finish());
        if (server == null || gameId == null || GameAuthStore.tokenFor(this, server) == null) {
            message.setText("인증 정보가 없습니다. 다시 로그인해 주세요.");
            refreshButton.setEnabled(false);
            return;
        }
        title.setText("Beat the YOLO · 결과");
        message.setText("서버의 게임 결과를 조회합니다.");
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        if (server != null && gameId != null) refresh();
    }

    @Override protected void onStop() {
        active = false;
        handler.removeCallbacks(poll);
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(poll);
        executor.shutdownNow();
        super.onDestroy();
    }

    private void refresh() {
        handler.removeCallbacks(poll);
        if (!active || requestInFlight || server == null || gameId == null) return;
        String token = GameAuthStore.tokenFor(this, server);
        if (token == null) {
            message.setText("로그인이 만료되었거나 서버 주소가 바뀌었습니다. 다시 로그인해 주세요.");
            return;
        }
        requestInFlight = true;
        refreshButton.setEnabled(false);
        executor.execute(() -> {
            try {
                JSONObject game = new GameApiClient(this, server, token).getGame(gameId);
                runOnUiThread(() -> {
                    requestInFlight = false;
                    if (!active) return;
                    refreshButton.setEnabled(true);
                    render(game);
                    String status = game.optString("status", "");
                    if ("READY".equals(status) || "PROCESSING".equals(status) || "DRAFT".equals(status)) {
                        handler.postDelayed(poll, POLL_MS);
                    }
                    if (!imagesRequested) {
                        imagesRequested = true;
                        loadImages(token);
                    }
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    requestInFlight = false;
                    if (!active) return;
                    refreshButton.setEnabled(true);
                    message.setText("조회 실패: " + ex.getMessage() + "\n서버와 인증을 확인한 뒤 새로고침하세요.");
                });
            }
        });
    }

    private void render(JSONObject game) {
        int n = game.optInt("play_number", 0);
        String demoId = game.optString("demo_id", "");
        title.setText(demoId.isEmpty()
                ? String.format(Locale.US, "Play #%03d · Beat the YOLO", n)
                : demoId + " · Beat the YOLO");
        String status = game.optString("status", "UNKNOWN");
        state.setText("상태: " + status);
        if ("COMPLETED".equals(status)) {
            score.setText(game.isNull("score") ? "점수 없음" : game.optInt("score") + " / 100점");
            JSONObject info = game.optJSONObject("score_details");
            String win = info == null ? "" : info.optString("winner", "");
            winner.setText("USER".equals(win) ? "USER 승리" : "AI".equals(win) ? "AI 승리" : "판정 정보 없음");
            counts.setText("YOLO가 예측한 변화\n" + formatDifference(game.optJSONObject("difference")));
            details.setText(formatScore(info) + "\n\n실제 변경 사항 (GroundTruth)\n" + formatTruth(game.optJSONArray("ground_truths")));
            spatial.setText(formatSpatial(info == null ? null : info.optJSONObject("spatial_candidates"), info != null && "SPATIAL_BBOX_V1".equals(info.optString("grading_mode")))
                    + "\n\nBefore 검출\n" + formatDetections(game.optJSONArray("before_detections"))
                    + "\n\nAfter 검출\n" + formatDetections(game.optJSONArray("after_detections")));
            int blogId = game.isNull("blog_post_id") ? 0 : game.optInt("blog_post_id", 0);
            message.setText(blogId > 0 ? "분석 완료 · Blog 게시물 ID: " + blogId : "분석 완료 · Blog 게시물이 없거나 비공개 설정입니다.");
        } else if ("FAILED".equals(status)) {
            score.setText("분석 실패");
            winner.setText("");
            counts.setText("");
            details.setText("");
            spatial.setText("");
            message.setText("Edge 분석 오류: " + game.optString("error_message", "원인 미상"));
        } else {
            score.setText("분석 대기 중");
            winner.setText("");
            counts.setText("");
            details.setText("");
            spatial.setText("");
            if ("DRAFT".equals(status)) message.setText("GroundTruth를 먼저 등록해야 합니다.");
            else if ("READY".equals(status)) message.setText("READY · Edge 워커가 작업을 가져가기를 기다립니다. 3초마다 자동 확인합니다.");
            else message.setText("PROCESSING · YOLO가 이미지를 분석 중입니다. 3초마다 자동 확인합니다.");
        }
    }

    private static String formatDifference(JSONObject obj) {
        if (obj == null) return "결과 없음";
        return "추가: " + obj.optJSONObject("added") + "\n제거: " + obj.optJSONObject("removed");
    }

    private static String formatScore(JSONObject info) {
        if (info == null) return "점수 정보 없음";
        return "점수 기준: " + info.optString("grading_mode", "-")
                + "\n실제 변화: " + info.optInt("truth_units", 0)
                + "\nAI 발견: " + info.optInt("matched_units", 0)
                + "\nAI 미검출: " + info.optInt("missed_units", 0)
                + "\nAI 오탐: " + info.optInt("false_positive_units", 0);
    }

    private static String formatTruth(JSONArray items) {
        if (items == null || items.length() == 0) return "입력 없음";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null) sb.append("• ").append(item.optString("class_name"))
                    .append(" ").append(item.optString("change_type"))
                    .append(" ×").append(item.optInt("count", 1)).append("\n");
        }
        return sb.toString().trim();
    }

    private static String formatDetections(JSONArray items) {
        if (items == null || items.length() == 0) return "검출 없음";
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(items.length(), 50);
        for (int i = 0; i < limit; i++) {
            JSONObject d = items.optJSONObject(i);
            if (d != null) sb.append("• ").append(d.optString("class_name"))
                    .append(" (confidence ").append(String.format(Locale.US, "%.2f", d.optDouble("confidence", 0)))
                    .append(") bbox ").append(d.optJSONArray("bbox")).append("\n");
        }
        if (items.length() > limit) sb.append("… 추가 ").append(items.length() - limit).append("개");
        return sb.toString().trim();
    }

    private static String formatSpatial(JSONObject obj, boolean scored) {
        if (obj == null) return "위치 분석 후보 없음 (구버전 워커 또는 미제공)";
        JSONArray add = obj.optJSONArray("added"), remove = obj.optJSONArray("removed"), matched = obj.optJSONArray("matched");
        return (scored ? "위치 기반 탐지 결과 (점수 반영)" : "위치 기반 탐지 후보 (점수 미반영)")
                + "\n추가 후보: " + (add == null ? 0 : add.length())
                + " / 제거 후보: " + (remove == null ? 0 : remove.length())
                + " / 동일 객체 매칭: " + (matched == null ? 0 : matched.length());
    }

    private void loadImages(String token) {
        executor.execute(() -> {
            Bitmap before = null, after = null;
            try { before = downloadImage("before", token); } catch (Exception ignored) { }
            try { after = downloadImage("after", token); } catch (Exception ignored) { }
            final Bitmap first = before, second = after;
            runOnUiThread(() -> {
                if (!active) return;
                if (first != null) beforeImage.setImageBitmap(first);
                if (second != null) afterImage.setImageBitmap(second);
            });
        });
    }

    private Bitmap downloadImage(String kind, String token) throws Exception {
        URL url = new URL(GameAuthStore.normalize(server) + "/api/game/" + gameId + "/image/" + kind + "/");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("Authorization", "Token " + token);
        try {
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[8192];
                int len;
                while ((len = in.read(chunk)) != -1) {
                    if (out.size() + len > MAX_IMAGE_BYTES) return null;
                    out.write(chunk, 0, len);
                }
                byte[] data = out.toByteArray();
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 2;
                return BitmapFactory.decodeByteArray(data, 0, data.length, options);
            }
        } finally { conn.disconnect(); }
    }
}
