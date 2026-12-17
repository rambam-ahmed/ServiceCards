package com.ar.watermarkcamera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

public class WatermarkView extends View {
    Watermark mark = new Watermark();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    public WatermarkView(Context c, AttributeSet a) { super(c, a); }

    /** Dims what will not be saved and shows the square exactly as it will be stamped. */
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), side = Math.min(w, h) * Watermark.SQUARE;
        float l = (w - side) / 2f, t = (h - side) / 2f, r = l + side, b = t + side;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xA6000000);
        c.drawRect(0, 0, w, t, paint);
        c.drawRect(0, b, w, h, paint);
        c.drawRect(0, t, l, b, paint);
        c.drawRect(r, t, w, b, paint);
        c.save();
        c.translate(l, t);
        mark.draw(c, side, side);
        Watermark.drawDate(c, side, side, Watermark.dateText(System.currentTimeMillis()));
        c.restore();
        float line = 2 * getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(line);
        paint.setColor(0xFFFFC44D);
        c.drawRect(l - line / 2, t - line / 2, r + line / 2, b + line / 2, paint);
    }
}
