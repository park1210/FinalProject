package com.example.photoviewer;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

public class GameCreateActivity extends AppCompatActivity {
    private Uri beforeUri;
    private Uri afterUri;
    private EditText editServer, editToken;
    private Button buttonCreate;
    private TextView status;
    private ImageView beforePreview, afterPreview;

    private final ActivityResultLauncher<String> beforePicker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) { beforeUri = uri; beforePreview.setImageURI(uri); }
            });
    private final ActivityResultLauncher<String> afterPicker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) { afterUri = uri; afterPreview.setImageURI(uri); }
            });

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game_create);
        editServer = findViewById(R.id.game_server_url);
        editToken = findViewById(R.id.game_player_token);
        status = findViewById(R.id.game_create_status);
        buttonCreate = findViewById(R.id.game_create_button);
        beforePreview = findViewById(R.id.game_before_preview);
        afterPreview = findViewById(R.id.game_after_preview);
        editServer.setText("http://10.0.2.2:8000");
        findViewById(R.id.game_pick_before).setOnClickListener(v -> beforePicker.launch("image/*"));
        findViewById(R.id.game_pick_after).setOnClickListener(v -> afterPicker.launch("image/*"));
        buttonCreate.setOnClickListener(v -> create());
    }

    private void create() {
        String server = editServer.getText().toString().trim();
        String token = editToken.getText().toString().trim();
        if (beforeUri == null || afterUri == null || token.isEmpty()) {
            Toast.makeText(this, "Before/After 사진과 PLAYER Token을 입력하세요", Toast.LENGTH_LONG).show();
            return;
        }
        buttonCreate.setEnabled(false);
        status.setText("사진 업로드 중...");
        new Thread(() -> {
            try {
                GameApiClient api = new GameApiClient(this, server, token);
                JSONObject game = api.createGame(beforeUri, afterUri);
                String id = game.getString("id");
                if (!"DRAFT".equals(game.optString("status"))) {
                    throw new IllegalStateException("Expected DRAFT, got " + game.optString("status"));
                }
                runOnUiThread(() -> {
                    status.setText("DRAFT 생성 성공: " + id);
                    Intent intent = new Intent(this, GroundTruthActivity.class);
                    intent.putExtra("server", server);
                    intent.putExtra("player_token", token);
                    intent.putExtra("game_id", id);
                    intent.putExtra("play_number", game.optInt("play_number", 0));
                    startActivity(intent);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("업로드 실패: " + e.getMessage());
                    buttonCreate.setEnabled(true);
                });
            }
        }).start();
    }
}
