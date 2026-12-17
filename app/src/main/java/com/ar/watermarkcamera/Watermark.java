package com.ar.watermarkcamera;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

/** Draws the small repeated text. The preview and the saved photo both use this, so they match. */
final class Watermark {
    String text = "";
    int size = 25;   // 0..100
    int alpha = 35;  // 0..100
    int color = 0xFFFFFFFF;

    private static final float ANGLE = -30f;

    Watermark copy() {
        Watermark m = new Watermark();
        m.text = text; m.size = size; m.alpha = alpha; m.color = color;
        return m;
    }

    void draw(Canvas c, float w, float h) {
        String s = text.trim();
        if (s.isEmpty() || w <= 0 || h <= 0) return;
        float ts = Math.min(w, h) * (0.018f + 0.042f * size / 100f);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        fill.setTextSize(ts);
        fill.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        int a = Math.round(255 * (0.12f + 0.83f * alpha / 100f));
        fill.setColor(color);
        fill.setAlpha(a);
        Paint edge = new Paint(fill);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(ts * 0.10f);
        edge.setStrokeJoin(Paint.Join.ROUND);
        // Dark outline around light text and light outline around dark text, to stay readable.
        edge.setColor(Color.luminance(color) > 0.18f ? 0xFF000000 : 0xFFFFFFFF);
        edge.setAlpha(Math.round(a * 0.45f));

        float stepX = fill.measureText(s) + ts * 3.2f;
        float stepY = ts * 4.2f;
        // A square of this half-side covers the picture at any rotation.
        float r = (float) Math.hypot(w, h) / 2f;
        int rows = (int) Math.ceil(r / stepY) + 1;
        int cols = (int) Math.ceil(r / stepX) + 2;
        float base = -(fill.ascent() + fill.descent()) / 2f;
        fill.setTextAlign(Paint.Align.CENTER);
        edge.setTextAlign(Paint.Align.CENTER);

        c.save();
        c.clipRect(0, 0, w, h);
        c.translate(w / 2f, h / 2f);
        c.rotate(ANGLE);
        for (int i = -rows; i <= rows; i++) {
            float shift = (i & 1) == 0 ? 0 : stepX / 2f;
            for (int j = -cols; j <= cols; j++) {
                float x = j * stepX + shift, y = i * stepY + base;
                c.drawText(s, x, y, edge);
                c.drawText(s, x, y, fill);
            }
        }
        c.restore();
    }
}
