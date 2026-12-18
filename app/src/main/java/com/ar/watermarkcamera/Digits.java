package com.ar.watermarkcamera;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.BaseInputConnection;
import android.widget.EditText;

/** Joins numbers spoken one digit at a time: voice typing writes "1 2 3", and the field turns it into "123". */
final class Digits implements TextWatcher {
    private final EditText field;
    private final Runnable tidy = this::tidy;

    private Digits(EditText f) { field = f; }

    static void join(EditText... fields) {
        for (EditText f : fields) f.addTextChangedListener(new Digits(f));
    }

    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
    @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

    /** Waits for a short pause, so the keyboard is not disturbed in the middle of a word. */
    @Override public void afterTextChanged(Editable e) {
        field.removeCallbacks(tidy);
        if (Words.gap(e, 0) != null) field.postDelayed(tidy, 350);
    }

    private void tidy() {
        Editable e = field.getText();
        int from = BaseInputConnection.getComposingSpanStart(e), to = BaseInputConnection.getComposingSpanEnd(e);
        boolean later = false;
        int[] g = Words.gap(e, 0);
        while (g != null) {
            // Text the keyboard is still working on is left alone until it is done.
            if (from >= 0 && g[0] >= from && g[1] <= to) {
                later = true;
                g = Words.gap(e, g[1]);
                continue;
            }
            e.delete(g[0], g[1]);
            from = BaseInputConnection.getComposingSpanStart(e);
            to = BaseInputConnection.getComposingSpanEnd(e);
            g = Words.gap(e, g[0]);
        }
        field.removeCallbacks(tidy);
        if (later) field.postDelayed(tidy, 350);
    }
}
