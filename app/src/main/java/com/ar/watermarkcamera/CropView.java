package com.ar.watermarkcamera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** A square window onto the photo: drag to move, pinch or use the slider to zoom. */
public class CropView extends View {
    static final float MIN = Watermark.SQUARE, MAX = 6f;

    Watermark mark = new Watermark();
    String date = "";
    Runnable onZoom = () -> { };

    private Bitmap photo;
    /** Zoom 1 is the square framed while shooting; the centre is a share of width and height. */
    private float zoom = 1f, cx = 0.5f, cy = 0.5f;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final ScaleGestureDetector pinch;
    private float lastX, lastY;

    public CropView(Context c, AttributeSet a) {
        super(c, a);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                setZoom(zoom * d.getScaleFactor());
                onZoom.run();
                return true;
            }
        });
    }

    void setPhoto(Bitmap b) {
        photo = b;
        zoom = 1f;
        cx = cy = 0.5f;
        invalidate();
    }

    float getZoom() { return zoom; }

    void setZoom(float z) {
        zoom = Math.max(MIN, Math.min(MAX, z));
        clamp();
        invalidate();
    }

    /** {centre x, centre y, side}; the side is a share of the photo's short side. */
    float[] getCrop() { return new float[]{cx, cy, Math.min(1f, Watermark.SQUARE / zoom)}; }

    private void clamp() {
        if (photo == null) return;
        float w = photo.getWidth(), h = photo.getHeight();
        float half = Math.min(1f, Watermark.SQUARE / zoom) * Math.min(w, h) / 2f;
        cx = Math.max(half / w, Math.min(1 - half / w, cx));
        cy = Math.max(half / h, Math.min(1 - half / h, cy));
    }

    @Override protected void onMeasure(int ws, int hs) {
        int s = Math.min(MeasureSpec.getSize(ws), MeasureSpec.getSize(hs));
        setMeasuredDimension(s, s);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (photo == null) return false;
        pinch.onTouchEvent(e);
        // Follow the midpoint of the fingers; restart it when a finger lands or lifts.
        int action = e.getActionMasked(), skip = action == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        float x = 0, y = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == skip) continue;
            x += e.getX(i);
            y += e.getY(i);
            n++;
        }
        x /= n;
        y /= n;
        if (action == MotionEvent.ACTION_MOVE) {
            float side = getCrop()[2] * Math.min(photo.getWidth(), photo.getHeight());
            cx -= (x - lastX) / getWidth() * side / photo.getWidth();
            cy -= (y - lastY) / getHeight() * side / photo.getHeight();
            clamp();
            invalidate();
        }
        lastX = x;
        lastY = y;
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (photo == null) return;
        float s = getWidth();
        place(matrix, photo, 0, getCrop(), s);
        c.drawBitmap(photo, matrix, paint);
        mark.draw(c, s, s);
        Watermark.drawDate(c, s, s, date);
    }

    /** Maps a photo that still needs turning by "degrees" so the chosen square fills out x out. */
    static void place(Matrix m, Bitmap b, int degrees, float[] crop, float out) {
        boolean turned = degrees % 180 != 0;
        float w = turned ? b.getHeight() : b.getWidth(), h = turned ? b.getWidth() : b.getHeight();
        float k = out / (crop[2] * Math.min(w, h));
        m.reset();
        m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
        m.postRotate(degrees);
        m.postTranslate(w / 2f - crop[0] * w, h / 2f - crop[1] * h);
        m.postScale(k, k);
        m.postTranslate(out / 2f, out / 2f);
    }
}
