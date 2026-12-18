package com.ar.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** Upright bar for volume or brightness: drag anywhere on it, up for more. */
class LevelBar extends View {
    interface Listener { void onLevel(float level); void onTouching(boolean touching); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Drawable icon;
    private final String name;
    private final Listener listener;
    private final float dp;
    private float level;
    boolean touching;

    LevelBar(Context c, int iconRes, String name, Listener listener) {
        super(c);
        icon = c.getDrawable(iconRes);
        this.name = name;
        this.listener = listener;
        dp = getResources().getDisplayMetrics().density;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(13 * dp);
    }

    void setLevel(float v) {
        level = Math.max(0, Math.min(1, v));
        setContentDescription(name + " " + Math.round(level * 100) + "%");
        invalidate();
    }

    private float trackTop() { return 30 * dp; }
    private float trackBottom() { return getHeight() - 40 * dp; }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), mid = w / 2, top = trackTop(), bottom = trackBottom(), half = 4 * dp;
        rect.set(0, 0, w, getHeight());
        paint.setColor(0x99000000);
        c.drawRoundRect(rect, 14 * dp, 14 * dp, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawText(Math.round(level * 100) + "%", mid, 20 * dp, paint);
        rect.set(mid - half, top, mid + half, bottom);
        paint.setColor(0x55FFFFFF);
        c.drawRoundRect(rect, half, half, paint);
        float y = bottom - level * (bottom - top);
        rect.top = y;
        paint.setColor(0xFFFFB52E);
        c.drawRoundRect(rect, half, half, paint);
        c.drawCircle(mid, y, (touching ? 11 : 8) * dp, paint);
        int s = Math.round(22 * dp), l = Math.round(mid - s / 2f), t = Math.round(getHeight() - 30 * dp);
        icon.setBounds(l, t, l + s, t + s);
        icon.draw(c);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) { touching = true; listener.onTouching(true); }
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            setLevel((trackBottom() - e.getY()) / (trackBottom() - trackTop()));
            listener.onLevel(level);
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { touching = false; listener.onTouching(false); invalidate(); }
        return true;
    }
}
