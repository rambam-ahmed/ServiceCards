package com.ar.watermarkcamera;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Lays its children out in the largest centred 3:4 box, the shape of the saved photo. */
public class RatioFrame extends ViewGroup {
    private int boxW, boxH;

    public RatioFrame(Context c, AttributeSet a) { super(c, a); }

    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
        setMeasuredDimension(w, h);
        boxW = Math.min(w, h * 3 / 4);
        boxH = boxW * 4 / 3;
        for (int i = 0; i < getChildCount(); i++)
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(boxW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(boxH, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = (r - l - boxW) / 2, y = (b - t - boxH) / 2;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.layout(x, y, x + boxW, y + boxH);
        }
    }
}
