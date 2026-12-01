package com.example.photoviewer;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** History is loaded from Django; no scores or game sessions are fabricated locally. */
public class HistoryActivity extends AppCompatActivity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<JSONObject> games = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private ListView listView;
    private TextView statusView;
    private Button reloadButton;
    private boolean active = false;
    private boolean inFlight = false;
    private String server;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);
        server = GameAuthStore.getServer(this);
        statusView = findViewById(R.id.history_status);
        listView = findViewById(R.id.history_list);
        reloadButton = findViewById(R.id.history_reload);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels);
        listView.setAdapter(adapter);
        reloadButton.setOnClickListener(v -> reload());
        findViewById(R.id.history_back).setOnClickListener(v -> finish());
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= games.size()) return;
            String gameId = games.get(position).optString("id", "");
            if (gameId.isEmpty()) return;
            Intent intent = new Intent(this, GameResultActivity.class);
            intent.putExtra("server", server);
            intent.putExtra("game_id", gameId);
            startActivity(intent);
        });
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        reload();
    }

    @Override protected void onStop() {
        active = false;
        super.onStop();
    }

    @Override protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private void reload() {
        if (!active || inFlight) return;
        final String token = GameAuthStore.tokenFor(this, server);
        if (token == null) {
            statusView.setText("로그인 정보가 없습니다. 게임 시작에서 로그인한 뒤 다시 열어주세요.");
            return;
        }
        inFlight = true;
        reloadButton.setEnabled(false);
        statusView.setText("서버에서 플레이 기록을 불러오는 중...");
        executor.execute(() -> {
            try {
                JSONArray fetched = new GameApiClient(this, server, token).getGames();
                List<JSONObject> nextGames = new ArrayList<>();
                List<String> nextLabels = new ArrayList<>();
                for (int i = 0; i < fetched.length(); i++) {
                    JSONObject item = fetched.optJSONObject(i);
                    if (item == null) continue;
                    String gameId = item.optString("id", "");
                    if (gameId.isEmpty()) continue;
                    nextGames.add(item);
                    nextLabels.add(formatEntry(item));
                }
                runOnUiThread(() -> {
                    inFlight = false;
                    if (!active) return;
                    reloadButton.setEnabled(true);
                    games.clear(); games.addAll(nextGames);
                    labels.clear(); labels.addAll(nextLabels);
                    adapter.notifyDataSetChanged();
                    statusView.setText(games.isEmpty()
                            ? "아직 플레이 기록이 없습니다. 게임을 먼저 생성해보세요."
                            : "총 " + games.size() + "개 기록 · 항목을 누르면 상세 결과를 확인합니다.");
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    inFlight = false;
                    if (!active) return;
                    reloadButton.setEnabled(true);
                    statusView.setText("조회 실패: " + ex.getMessage() + "\n서버와 로그인 상태를 확인해 주세요.");
                });
            }
        });
    }

    private static String formatEntry(JSONObject game) {
        int number = game.optInt("play_number", 0);
        String demoId = game.optString("demo_id", "");
        String title = !demoId.isEmpty()
                ? demoId + " · " + String.format(Locale.US, "Play #%03d", number)
                : (number > 0 ? String.format(Locale.US, "Play #%03d", number) : "Play");
        String state = game.optString("status", "UNKNOWN");
        String score = "COMPLETED".equals(state) && !game.isNull("score")
                ? game.optInt("score") + "/100점" : "점수 대기";
        JSONObject details = game.optJSONObject("score_details");
        String winner = details == null ? "" : details.optString("winner", "");
        String winning = "USER".equals(winner) ? " · USER 승리"
                : "AI".equals(winner) ? " · AI 승리" : "";
        String date = game.optString("created_at", "");
        if (date.length() >= 10) date = date.substring(0, 10);
        return title + "  |  " + state + "\n" + score + winning + "\n" + date;
    }
}
