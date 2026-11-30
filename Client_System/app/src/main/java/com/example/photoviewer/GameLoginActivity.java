package com.example.photoviewer;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** One-time username/password sign-in using existing DRF /api-token-auth/. */
public class GameLoginActivity extends AppCompatActivity {
    private EditText serverEdit, usernameEdit, passwordEdit;
    private TextView status;
    private Button loginButton;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game_login);
        serverEdit = findViewById(R.id.login_server);
        usernameEdit = findViewById(R.id.login_username);
        passwordEdit = findViewById(R.id.login_password);
        status = findViewById(R.id.login_status);
        loginButton = findViewById(R.id.login_button);
        serverEdit.setText(GameAuthStore.getServer(this));
        usernameEdit.setText("game_player");
        loginButton.setOnClickListener(v -> login());
    }

    private static String readText(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (InputStream in = stream; ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] data = new byte[8192];
            int n;
            while ((n = in.read(data)) != -1) buffer.write(data, 0, n);
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String fetchToken(String server, String username, String password) throws Exception {
        URL target = new URL(server + "/api-token-auth/");
        HttpURLConnection conn = (HttpURLConnection) target.openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(false);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            JSONObject credentials = new JSONObject();
            credentials.put("username", username);
            credentials.put("password", password);
            byte[] body = credentials.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = conn.getOutputStream()) { out.write(body); }
            int code = conn.getResponseCode();
            String response = readText(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (code != 200) throw new Exception("로그인 실패 (HTTP " + code + ") - 아이디·비밀번호와 서버 주소 확인");
            String token = new JSONObject(response).optString("token", "");
            if (token.isEmpty()) throw new Exception("서버에서 인증 Token이 반환되지 않았습니다");
            return token;
        } finally { conn.disconnect(); }
    }

    private void login() {
        String server = GameAuthStore.normalize(serverEdit.getText().toString());
        String username = usernameEdit.getText().toString().trim();
        String password = passwordEdit.getText().toString();
        if (username.isEmpty() || password.isEmpty() || server.isEmpty()) {
            status.setText("서버 주소·아이디·비밀번호를 모두 입력하세요");
            return;
        }
        // HTTPS in production. Emulator-only HTTP exception for local Django development.
        if (!(server.startsWith("https://") || server.equals("http://10.0.2.2:8000"))) {
            status.setText("HTTPS 서버를 사용하세요. 로컬 개발은 http://10.0.2.2:8000만 허용합니다.");
            return;
        }
        loginButton.setEnabled(false);
        status.setText("로그인 중...");
        new Thread(() -> {
            try {
                String token = fetchToken(server, username, password);
                GameAuthStore.save(this, server, token);
                runOnUiThread(() -> {
                    passwordEdit.setText("");
                    setResult(RESULT_OK);
                    finish();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    status.setText(ex.getMessage());
                    loginButton.setEnabled(true);
                });
            }
        }).start();
    }
}
