package com.example.photoviewer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Touch-driven box annotator, normalized xyxy image coordinates.
 * Drag empty space: new box; drag inside: move; drag bottom-right corner: resize.
 * Tap an existing box: edit class or delete. Boxes overlay only the fitted bitmap.
 */
public class BoxEditorView extends View {
    public interface Callback {
        void onNewBox(int index);
        void onTapBox(int index);
        void onBoxesChanged();
    }
    private static class Item {
        String name;
        RectF box;
        Item(String n, RectF b) { name = n; box = b; }
    }
    private final List<Item> items = new ArrayList<>();
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF imageRect = new RectF();
    private Bitmap bitmap;
    private Callback callback;
    private int selected = -1;
    private String dragMode = "";
    private float downX, downY, prevX, prevY;
    private boolean didMove = false;
    public BoxEditorView(Context context, AttributeSet attrs) { super(context, attrs); setLayerType(View.LAYER_TYPE_SOFTWARE, null); }
    public void setCallback(Callback callback) { this.callback = callback; }
    public void setBitmap(Bitmap bitmap) { this.bitmap = bitmap; invalidate(); }
    public int size() { return items.size(); }
    public String getClassName(int index) { return items.get(index).name; }
    public void setClassName(int index, String name) {
        items.get(index).name = name; invalidate(); if (callback != null) callback.onBoxesChanged();
    }
    public void remove(int index) {
        if (index >= 0 && index < items.size()) items.remove(index);
        selected = -1; invalidate(); if (callback != null) callback.onBoxesChanged();
    }
    public JSONArray toJson() {
        JSONArray array = new JSONArray();

        for (Item item : items) {
            try {
                JSONObject entry = new JSONObject();
                JSONArray box = new JSONArray();

                box.put((double) item.box.left);
                box.put((double) item.box.top);
                box.put((double) item.box.right);
                box.put((double) item.box.bottom);

                entry.put("class_name", item.name);
                entry.put("bbox", box);

                array.put(entry);

            } catch (org.json.JSONException e) {
                android.util.Log.e(
                        "BoxEditorView",
                        "Bounding Box JSON 변환 실패",
                        e
                );
            }
        }

        return array;
    }
    public void fromJson(JSONArray array) {
        items.clear(); selected = -1;
        if (array != null) for (int i=0; i<array.length(); i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry == null) continue;
            JSONArray box = entry.optJSONArray("bbox");
            if (box == null || box.length()!=4) continue;
            items.add(new Item(entry.optString("class_name", "person"),
                    new RectF((float)box.optDouble(0), (float)box.optDouble(1),
                            (float)box.optDouble(2), (float)box.optDouble(3))));
        }
        invalidate();
        if (callback != null) callback.onBoxesChanged();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.rgb(24, 28, 36));
        if (bitmap == null || bitmap.getWidth()==0 || bitmap.getHeight()==0) return;
        float scale = Math.min(getWidth()/(float)bitmap.getWidth(), getHeight()/(float)bitmap.getHeight());
        float w = bitmap.getWidth()*scale, h = bitmap.getHeight()*scale;
        imageRect.set((getWidth()-w)/2, (getHeight()-h)/2, (getWidth()+w)/2, (getHeight()+h)/2);
        brush.setStyle(Paint.Style.FILL); brush.setColor(Color.WHITE);
        canvas.drawBitmap(bitmap, null, imageRect, brush);
        for (int i=0; i<items.size(); i++) {
            Item item = items.get(i);
            RectF r = toScreen(item.box);
            brush.setStyle(Paint.Style.STROKE); brush.setStrokeWidth(i==selected ? 5 : 3);
            brush.setColor(i==selected ? Color.YELLOW : Color.rgb(0, 220, 140));
            canvas.drawRect(r, brush);
            brush.setStyle(Paint.Style.FILL); brush.setTextSize(30);
            float labelY = Math.max(imageRect.top+30, r.top-8);
            canvas.drawText(item.name, r.left, labelY, brush);
            if (i==selected) canvas.drawCircle(r.right, r.bottom, 10, brush);
        }
    }
    private RectF toScreen(RectF box) {
        return new RectF(imageRect.left+box.left*imageRect.width(),
                imageRect.top+box.top*imageRect.height(),
                imageRect.left+box.right*imageRect.width(),
                imageRect.top+box.bottom*imageRect.height());
    }
    private float nx(float x) { return Math.max(0, Math.min(1, (x-imageRect.left)/imageRect.width())); }
    private float ny(float y) { return Math.max(0, Math.min(1, (y-imageRect.top)/imageRect.height())); }
    private float limit(float n) { return Math.max(0, Math.min(1, n)); }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null || imageRect.isEmpty()) return false;
        float x=e.getX(), y=e.getY();
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!imageRect.contains(x,y)) return false;
                downX=prevX=nx(x); downY=prevY=ny(y); didMove=false;
                selected=-1; dragMode="create";
                for (int i=items.size()-1; i>=0; i--) {
                    RectF b=items.get(i).box;
                    if (Math.abs(b.right-downX)<0.06f && Math.abs(b.bottom-downY)<0.06f) {
                        selected=i; dragMode="resize"; break;
                    }
                    if (b.contains(downX,downY)) { selected=i; dragMode="move"; break; }
                }
                if (selected==-1) {
                    selected=items.size();
                    items.add(new Item("person",new RectF(downX,downY,downX,downY)));
                }
                invalidate(); return true;
            case MotionEvent.ACTION_MOVE:
                if (selected<0 || selected>=items.size()) return false;
                float cx=nx(x),cy=ny(y);
                if (Math.abs(cx-downX)+Math.abs(cy-downY)>0.015f) didMove=true;
                RectF b=items.get(selected).box;
                if (dragMode.equals("create")) {
                    b.set(Math.min(downX,cx),Math.min(downY,cy),Math.max(downX,cx),Math.max(downY,cy));
                } else if (dragMode.equals("resize")) {
                    b.right=Math.max(b.left+0.025f,cx); b.bottom=Math.max(b.top+0.025f,cy);
                    b.right=limit(b.right); b.bottom=limit(b.bottom);
                } else if (dragMode.equals("move")) {
                    float dx=cx-prevX,dy=cy-prevY;
                    dx=Math.max(-b.left,Math.min(1-b.right,dx));
                    dy=Math.max(-b.top,Math.min(1-b.bottom,dy));
                    b.offset(dx,dy);
                }
                prevX=cx;prevY=cy;invalidate();return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragMode.equals("create") && selected>=0) items.remove(selected);
                selected=-1;dragMode="";invalidate();return true;
            case MotionEvent.ACTION_UP:
                if (selected<0 || selected>=items.size()) return true;
                int index=selected;
                if (dragMode.equals("create")) {
                    if (items.get(index).box.width()<0.025f || items.get(index).box.height()<0.025f) {
                        items.remove(index); selected=-1; invalidate(); return true;
                    }
                    if (callback != null) callback.onNewBox(index);
                } else if (!didMove && callback != null) callback.onTapBox(index);
                if (callback != null) callback.onBoxesChanged();
                dragMode=""; invalidate();return true;
        }
        return true;
    }
}
