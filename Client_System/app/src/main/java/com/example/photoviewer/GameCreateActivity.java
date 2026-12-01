package com.example.photoviewer;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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
    private Uri beforeUri, afterUri;
    private EditText serverEdit;
    private Button createButton;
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
    private final ActivityResultLauncher<Intent> loginLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> refreshLoginStatus());

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game_create);
        serverEdit = findViewById(R.id.game_server_url);
        status = findViewById(R.id.game_create_status);
        createButton = findViewById(R.id.game_create_button);
        beforePreview = findViewById(R.id.game_before_preview);
        afterPreview = findViewById(R.id.game_after_preview);
        serverEdit.setText(GameAuthStore.getServer(this));
        findViewById(R.id.game_login_button).setOnClickListener(v ->
                loginLauncher.launch(new Intent(this, GameLoginActivity.class)));
        findViewById(R.id.game_logout_button).setOnClickListener(v -> {
            GameAuthStore.clearToken(this);
            refreshLoginStatus();
        });
        findViewById(R.id.game_pick_before).setOnClickListener(v -> beforePicker.launch("image/*"));
        findViewById(R.id.game_pick_after).setOnClickListener(v -> afterPicker.launch("image/*"));
        createButton.setOnClickListener(v -> create());
        refreshLoginStatus();
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null) refreshLoginStatus();
    }

    private void refreshLoginStatus() {
        String server = GameAuthStore.normalize(serverEdit.getText().toString());
        status.setText(GameAuthStore.tokenFor(this, server) == null
                ? "로그인이 필요합니다. '최초 로그인 / 계정 변경'을 누르세요."
                : "로그인 정보가 저장되어 있습니다. 사진을 선택해 게임을 생성하세요.");
    }

    private void create() {
        String server = GameAuthStore.normalize(serverEdit.getText().toString());
        String token = GameAuthStore.tokenFor(this, server);
        if (token == null) {
            Toast.makeText(this, "먼저 로그인해 주세요", Toast.LENGTH_LONG).show();
            loginLauncher.launch(new Intent(this, GameLoginActivity.class));
            return;
        }
        if (beforeUri == null || afterUri == null) {
            Toast.makeText(this, "Before/After 사진 두 장을 선택하세요", Toast.LENGTH_LONG).show();
            return;
        }
        createButton.setEnabled(false);
        status.setText("사진 업로드 중...");
        new Thread(() -> {
            try {
                GameApiClient api = new GameApiClient(this, server, token);
                JSONObject game = api.createGame(beforeUri, afterUri);
                String id = game.getString("id");
                if (!"DRAFT".equals(game.optString("status")))
                    throw new IllegalStateException("예상 상태 DRAFT가 아닙니다: " + game.optString("status"));
                runOnUiThread(() -> {
                    Intent intent = new Intent(this, BoundingBoxTruthActivity.class);
                    intent.putExtra("server", server);
                    intent.putExtra("game_id", id);
                    intent.putExtra("play_number", game.optInt("play_number", 0));
                    intent.putExtra("demo_id", game.optString("demo_id", ""));
                    startActivity(intent);
                    status.setText("DRAFT 생성 성공: " + game.optString("demo_id", id));
                    createButton.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("업로드 실패: " + e.getMessage());
                    createButton.setEnabled(true);
                });
            }
        }).start();
    }
}
