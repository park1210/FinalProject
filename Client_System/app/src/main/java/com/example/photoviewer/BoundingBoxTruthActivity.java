package com.example.photoviewer;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One image at a time. Box draw -> choose COCO class. Change types inferred on Django. */
public class BoundingBoxTruthActivity extends AppCompatActivity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private String server, gameId;
    private BoxEditorView editor;
    private TextView status, sideText, countText;
    private Button submit;
    private CheckBox publish;
    private JSONArray before = new JSONArray(), after = new JSONArray();
    private Bitmap beforeBitmap, afterBitmap;
    private boolean beforeSide = true, imagesLoaded = false;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_bbox_truth);
        server = getIntent().getStringExtra("server");
        gameId = getIntent().getStringExtra("game_id");
        editor=findViewById(R.id.bbox_editor);
        status=findViewById(R.id.bbox_status);
        sideText=findViewById(R.id.bbox_side);
        countText=findViewById(R.id.bbox_count);
        submit=findViewById(R.id.bbox_submit);
        publish=findViewById(R.id.bbox_publish);
        submit.setEnabled(false);
        int n=getIntent().getIntExtra("play_number",0);
        String demoId = getIntent().getStringExtra("demo_id");
        ((TextView)findViewById(R.id.bbox_title)).setText(
                demoId != null && !demoId.isEmpty()
                        ? demoId + " · Bounding Box"
                        : String.format(Locale.US,"Play #%03d · Bounding Box",n));
        editor.setCallback(new BoxEditorView.Callback() {
            @Override public void onNewBox(int index) { selectClass(index, true); }
            @Override public void onTapBox(int index) {
                new AlertDialog.Builder(BoundingBoxTruthActivity.this)
                        .setTitle(editor.getClassName(index))
                        .setItems(new String[]{"객체 종류 수정", "이 상자 삭제"}, (d,choice)-> {
                            if(choice==0) selectClass(index,false); else editor.remove(index);
                        }).show();
            }
            @Override public void onBoxesChanged() { countText.setText("현재 사진에 표시한 객체: " + editor.size() + "개"); }
        });
        findViewById(R.id.bbox_before).setOnClickListener(v->switchSide(true));
        findViewById(R.id.bbox_after).setOnClickListener(v->switchSide(false));
        submit.setOnClickListener(v->submit());
        if(server==null || gameId==null || GameAuthStore.tokenFor(this,server)==null) {
            status.setText("인증 정보가 없습니다. 로그인 후 다시 시도하세요.");return;
        }
        loadImages();
    }

    private void selectClass(int index, boolean newlyCreated) {
        new AlertDialog.Builder(this).setTitle("물체 종류를 선택하세요")
                .setItems(GroundTruthActivity.CLASSES,(dialog, which)-> editor.setClassName(index,GroundTruthActivity.CLASSES[which]))
                .setNegativeButton("취소",(dialog,which)-> { if(newlyCreated) editor.remove(index); })
                .setOnCancelListener(dialog -> { if(newlyCreated) editor.remove(index); })
                .show();
    }

    private void switchSide(boolean nextBefore) {
        if(!imagesLoaded || nextBefore==beforeSide) return;
        if(beforeSide) before=editor.toJson(); else after=editor.toJson();
        beforeSide=nextBefore;
        editor.fromJson(beforeSide ? before : after);
        editor.setBitmap(beforeSide ? beforeBitmap : afterBitmap);
        sideText.setText(beforeSide ? "Before의 모든 객체 위치" : "After의 모든 객체 위치");
    }

    private Bitmap fetchImage(String kind,String token) throws Exception {
        HttpURLConnection conn=(HttpURLConnection)new URL(GameAuthStore.normalize(server)+"/api/game/"+gameId+"/image/"+kind+"/").openConnection();
        conn.setConnectTimeout(15000);conn.setReadTimeout(30000);
        conn.setRequestProperty("Authorization","Token "+token);
        try {
            int code=conn.getResponseCode();
            if(code!=200) throw new Exception("이미지 다운로드 HTTP "+code);
            try(InputStream in=conn.getInputStream(); ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                byte[] chunk=new byte[8192];int n;
                while((n=in.read(chunk))!=-1) {
                    if(bytes.size()+n>12*1024*1024) throw new Exception("이미지가 너무 큽니다");
                    bytes.write(chunk,0,n);
                }
                byte[] data=bytes.toByteArray();
                BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=2;
                Bitmap bitmap=BitmapFactory.decodeByteArray(data,0,data.length,options);
                if(bitmap==null) throw new Exception("이미지를 해석할 수 없습니다");
                return bitmap;
            }
        }finally{conn.disconnect();}
    }

    private void loadImages() {
        status.setText("서버에서 두 사진을 불러오는 중...");
        final String token=GameAuthStore.tokenFor(this,server);
        worker.execute(()-> {
            try {
                Bitmap a=fetchImage("before",token),b=fetchImage("after",token);
                runOnUiThread(()-> {
                    beforeBitmap=a;afterBitmap=b;imagesLoaded=true;
                    editor.setBitmap(a);
                    status.setText("Before의 모든 물체를 표시하고 After로 넘어가세요. 변하지 않은 물체도 표시해야 합니다.");
                    submit.setEnabled(true);
                });
            }catch(Exception ex){runOnUiThread(()->status.setText("사진 로드 실패: "+ex.getMessage()));}
        });
    }

    private void submit() {
        if(!imagesLoaded) return;
        if(beforeSide) before=editor.toJson(); else after=editor.toJson();
        if(before.length()==0 && after.length()==0) { status.setText("최소 한 개 객체를 지정하세요.");return; }
        submit.setEnabled(false);
        status.setText("위치 정답을 서버에 저장하는 중...");
        JSONArray beforeSnapshot=before,afterSnapshot=after;
        boolean publishValue=publish.isChecked();
        worker.execute(()-> {
            try {
                JSONObject payload=new JSONObject();
                payload.put("before",beforeSnapshot);payload.put("after",afterSnapshot);
                payload.put("publish_to_blog",publishValue);
                String token=GameAuthStore.tokenFor(this,server);
                if(token==null) throw new Exception("로그인이 필요합니다");
                HttpURLConnection conn=(HttpURLConnection)new URL(GameAuthStore.normalize(server)+"/api/game/"+gameId+"/ground-truth/boxes/").openConnection();
                JSONObject result;
                try {
                    conn.setRequestMethod("POST");conn.setConnectTimeout(15000);conn.setReadTimeout(60000);
                    conn.setDoOutput(true);conn.setRequestProperty("Authorization","Token "+token);
                    conn.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                    byte[] data=payload.toString().getBytes(StandardCharsets.UTF_8);
                    conn.setFixedLengthStreamingMode(data.length);
                    try(OutputStream out=conn.getOutputStream()){out.write(data);}
                    int code=conn.getResponseCode();
                    try(InputStream in=code>=400 ? conn.getErrorStream():conn.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                        if(in!=null){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)bytes.write(buf,0,n);}
                        String response=bytes.toString("UTF-8");
                        if(code!=200) throw new Exception("HTTP "+code+" "+response);
                        result=new JSONObject(response);
                    }
                }finally{conn.disconnect();}
                if(!"READY".equals(result.optString("status"))) throw new Exception("서버 상태가 READY가 아닙니다");
                runOnUiThread(()-> {
                    Intent intent=new Intent(this,GameResultActivity.class);
                    intent.putExtra("server",server);intent.putExtra("game_id",gameId);
                    startActivity(intent);finish();
                });
            }catch(Exception ex){runOnUiThread(()-> {
                status.setText("저장 실패: "+ex.getMessage());submit.setEnabled(true);
            });}
        });
    }
    @Override protected void onDestroy() { worker.shutdownNow();super.onDestroy(); }
}
