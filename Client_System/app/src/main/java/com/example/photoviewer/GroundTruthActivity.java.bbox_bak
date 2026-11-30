package com.example.photoviewer;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.content.Intent;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

public class GroundTruthActivity extends AppCompatActivity {
    // Exact COCO 80 names, ordered as the pretrained YOLOv5 model.
    private static final String[] CLASSES = {
            "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat",
            "traffic light", "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat",
            "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "backpack",
            "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball",
            "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket",
            "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
            "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake",
            "chair", "couch", "potted plant", "bed", "dining table", "toilet", "tv", "laptop",
            "mouse", "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink",
            "refrigerator", "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush"
    };

    private final JSONArray items = new JSONArray();
    private Spinner classSpinner, changeSpinner;
    private EditText countInput;
    private CheckBox publishCheck;
    private TextView itemText, statusText;
    private Button addButton, submitButton;
    private String server, token, gameId;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ground_truth);
        server = getIntent().getStringExtra("server");
        token = GameAuthStore.tokenFor(this, server);
        gameId = getIntent().getStringExtra("game_id");
        if (server == null || token == null || gameId == null) {
            Toast.makeText(this, "게임 인증 정보가 없습니다. 다시 로그인하세요.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        classSpinner = findViewById(R.id.truth_class_spinner);
        changeSpinner = findViewById(R.id.truth_change_spinner);
        countInput = findViewById(R.id.truth_count);
        publishCheck = findViewById(R.id.truth_publish);
        itemText = findViewById(R.id.truth_items);
        statusText = findViewById(R.id.truth_status);
        addButton = findViewById(R.id.truth_add);
        submitButton = findViewById(R.id.truth_submit);
        classSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, CLASSES));
        changeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"ADDED", "REMOVED"}));
        int number = getIntent().getIntExtra("play_number", 0);
        ((TextView) findViewById(R.id.truth_title)).setText("Play #" + String.format(java.util.Locale.US, "%03d", number) + " 정답 입력");
        addButton.setOnClickListener(v -> addItem());
        findViewById(R.id.truth_reset).setOnClickListener(v -> {
            while (items.length() > 0) items.remove(items.length() - 1);
            renderItems();
        });
        submitButton.setOnClickListener(v -> submit());
        renderItems();
    }

    private void addItem() {
        try {
            String name = classSpinner.getSelectedItem().toString();
            String change = changeSpinner.getSelectedItem().toString();
            int count = Integer.parseInt(countInput.getText().toString().trim());
            if (count < 1 || count > 20) throw new IllegalArgumentException("수량은 1~20만 허용됩니다");
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                if (name.equals(item.getString("class_name")) && change.equals(item.getString("change_type"))) {
                    throw new IllegalArgumentException("같은 물체·변화 종류는 중복 등록할 수 없습니다");
                }
            }
            JSONObject item = new JSONObject();
            item.put("class_name", name);
            item.put("change_type", change);
            item.put("count", count);
            items.put(item);
            renderItems();
        } catch (Exception e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void renderItems() {
        StringBuilder sb = new StringBuilder("등록된 실제 변화: " + items.length() + "종류\n");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null) sb.append("• ").append(item.optString("class_name"))
                    .append(" / ").append(item.optString("change_type"))
                    .append(" / ").append(item.optInt("count")).append("개\n");
        }
        itemText.setText(sb.toString());
    }

    private void submit() {
        if (items.length() == 0) {
            Toast.makeText(this, "최소 한 개의 실제 변화를 등록하세요", Toast.LENGTH_LONG).show();
            return;
        }
        addButton.setEnabled(false);
        submitButton.setEnabled(false);
        statusText.setText("GroundTruth 저장 중...");
        new Thread(() -> {
            try {
                GameApiClient api = new GameApiClient(this, server, token);
                JSONObject result = api.submitGroundTruth(gameId, items, publishCheck.isChecked());
                if (!"READY".equals(result.optString("status"))) {
                    throw new IllegalStateException("Expected READY: " + result);
                }
                runOnUiThread(() -> {
                    statusText.setText("READY! 결과 화면으로 이동합니다.");

                    Toast.makeText(this, "정답 등록 완료", Toast.LENGTH_LONG).show();
                    Intent intent = new Intent(this, GameResultActivity.class);
                    intent.putExtra("server", server);
                    intent.putExtra("game_id", gameId);
                    startActivity(intent);
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    statusText.setText("저장 실패: " + e.getMessage());
                    addButton.setEnabled(true);
                    submitButton.setEnabled(true);
                });
            }
        }).start();
    }
}
