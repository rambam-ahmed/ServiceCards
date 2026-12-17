package com.ar.watermarkcamera;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.View;

public class WatermarkView extends View {
    Watermark mark = new Watermark();
    public WatermarkView(Context c, AttributeSet a) { super(c, a); }
    @Override protected void onDraw(Canvas c) { mark.draw(c, getWidth(), getHeight()); }
}
