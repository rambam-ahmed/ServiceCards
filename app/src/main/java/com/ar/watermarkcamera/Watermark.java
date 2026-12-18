package com.ar.watermarkcamera;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Draws the small repeated text. The preview and the saved photo both use this, so they match. */
final class Watermark {
    String text = "";
    int size = 25;   // 0..100
    int alpha = 35;  // 0..100
    int color = 0xFFFFFFFF;
    /** Whether the date is printed on the photo. */
    boolean date = true;

    /** Side of the saved square, as a share of the picture's short side. */
    static final float SQUARE = 0.9f;

    static String dateText(long time) {
        return new SimpleDateFormat("d/M/yyyy", Locale.US).format(new Date(time));
    }

    /** Date and time as shown in the archive, for example 18/12/2026 - 12:13 ص. */
    static String dateTimeText(long time) {
        return new SimpleDateFormat("d/M/yyyy - h:mm a", Locale.forLanguageTag("ar-EG-u-nu-latn")).format(new Date(time));
    }

    /** Prints the date once, small and black, at the bottom right; a hairline light edge keeps it readable on dark photos. */
    void drawDate(Canvas c, float w, float h, String day) {
        if (!date) return;
        float ts = Math.min(w, h) * 0.026f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(ts);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextAlign(Paint.Align.RIGHT);
        float x = w - ts * 0.8f, y = h - ts * 0.9f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(ts * 0.14f);
        p.setColor(0xB3FFFFFF);
        c.drawText(day, x, y, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        c.drawText(day, x, y, p);
    }

    private static final float ANGLE = -30f;

    Watermark copy() {
        Watermark m = new Watermark();
        m.text = text; m.size = size; m.alpha = alpha; m.color = color; m.date = date;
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
