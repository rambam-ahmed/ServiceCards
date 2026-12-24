package com.ar.watermarkcamera;

import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

/** A small circle beside a number field: green with a tick at exactly 14 digits, red with a cross otherwise, hidden when empty. */
final class IdCheck implements TextWatcher {
    static final int LENGTH = 14;
    private final TextView mark;
    private final GradientDrawable dot = new GradientDrawable();

    private IdCheck(TextView m) {
        mark = m;
        dot.setShape(GradientDrawable.OVAL);
        mark.setBackground(dot);
    }

    static void watch(EditText field, TextView mark) {
        IdCheck c = new IdCheck(mark);
        field.addTextChangedListener(c);
        c.afterTextChanged(field.getText());
    }

    /** True when the text is digits only, exactly 14 of them, spaces aside. */
    static boolean valid(CharSequence s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c)) n++;
            else if (!Character.isWhitespace(c) && !Character.isSpaceChar(c) && Character.getType(c) != Character.FORMAT) return false;
        }
        return n == LENGTH;
    }

    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
    @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

    @Override public void afterTextChanged(Editable e) {
        if (e.toString().trim().isEmpty()) { mark.setVisibility(View.GONE); return; }
        boolean ok = valid(e);
        mark.setVisibility(View.VISIBLE);
        mark.setText(ok ? "✓" : "✕");
        dot.setColor(ok ? 0xFF2E9E4F : 0xFFD93A3A);
        mark.setContentDescription(ok ? "الرقم 14 رقماً" : "الرقم ليس 14 رقماً");
    }
}
