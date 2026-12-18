package com.ar.watermarkcamera;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Linked photos: shoot, write, next, as many times as needed, then one PDF or Word file in the order they were taken.
 * Every step is kept encrypted, so a series survives the phone closing the app.
 */
final class Series {
    private static final class Entry {
        String text = "", number = "", link = "", mark = "", file;
        long taken;
    }

    private final MainActivity act;
    private final Vault vault;
    private final View screen, bar;
    private final TextView number, barText;
    private final ImageView image;
    private final EditText text, digits, link;
    private final Button next, finish, redo, barFinish;
    private final List<Entry> entries = new ArrayList<>();
    private boolean active, writing, busy;

    Series(MainActivity a, Vault v) {
        act = a;
        vault = v;
        screen = a.findViewById(R.id.seriesEntry);
        bar = a.findViewById(R.id.seriesBar);
        number = a.findViewById(R.id.seriesNumber);
        barText = a.findViewById(R.id.seriesBarText);
        image = a.findViewById(R.id.seriesImage);
        text = a.findViewById(R.id.seriesText);
        digits = a.findViewById(R.id.seriesDigits);
        link = a.findViewById(R.id.seriesLink);
        next = a.findViewById(R.id.seriesNext);
        finish = a.findViewById(R.id.seriesFinish);
        redo = a.findViewById(R.id.seriesRedo);
        barFinish = a.findViewById(R.id.seriesBarFinish);
        Digits.join(text, digits, link);
        next.setOnClickListener(x -> next());
        finish.setOnClickListener(x -> askFinish());
        barFinish.setOnClickListener(x -> askFinish());
        redo.setOnClickListener(x -> askRedo());
        a.findViewById(R.id.seriesCancel).setOnClickListener(x -> askCancel());
    }

    boolean active() { return active; }

    void start() {
        active = true;
        writing = false;
        entries.clear();
        refresh();
    }

    /** The finished photo is already stored as "file"; now its words are asked for. */
    void photoReady(String file, Bitmap picture, long taken, String mark) {
        Entry e = new Entry();
        e.file = file;
        e.taken = taken;
        e.mark = mark;
        entries.add(e);
        writing = true;
        save();
        showEntry(picture);
    }

    private void showEntry(Bitmap picture) {
        Entry e = entries.get(entries.size() - 1);
        image.setImageBitmap(picture);
        text.setText(e.text);
        digits.setText(e.number);
        link.setText(e.link);
        refresh();
    }

    private void refresh() {
        screen.setVisibility(active && writing ? View.VISIBLE : View.GONE);
        bar.setVisibility(active ? View.VISIBLE : View.GONE);
        number.setText("سلسلة مرتبطة: الصورة رقم " + entries.size());
        barText.setText("سلسلة مرتبطة: الصورة رقم " + (entries.size() + (writing ? 0 : 1)));
        barFinish.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
        finish.setText(busy ? "جارٍ الإنشاء…" : "الانتهاء والمشاركة");
        for (Button b : new Button[]{next, finish, redo, barFinish}) {
            b.setEnabled(!busy);
            b.setAlpha(busy ? 0.5f : 1f);
        }
        text.setEnabled(!busy);
        digits.setEnabled(!busy);
        link.setEnabled(!busy);
    }

    private void take() {
        if (!writing || entries.isEmpty()) return;
        Entry e = entries.get(entries.size() - 1);
        e.text = Words.joinDigits(text.getText().toString().trim());
        e.number = Words.joinDigits(digits.getText().toString().trim());
        e.link = Words.joinDigits(link.getText().toString().trim());
    }

    private void next() {
        if (busy) return;
        take();
        act.hideKeyboard();
        writing = false;
        image.setImageBitmap(null);
        text.setText("");
        digits.setText("");
        link.setText("");
        save();
        refresh();
    }

    // ---- keeping it safe ----

    void pause() {
        if (!active || busy || entries.isEmpty()) return;
        take();
        save();
    }

    private void save() {
        final String state;
        try {
            JSONArray list = new JSONArray();
            for (Entry e : entries) list.put(new JSONObject().put("text", e.text).put("number", e.number).put("link", e.link)
                    .put("mark", e.mark).put("taken", e.taken).put("file", e.file));
            state = new JSONObject().put("entries", list).put("writing", writing).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        act.background(() -> {
            try { vault.saveSeries(state); }
            catch (Exception e) {
                Log.e("ARCamera", "series save failed", e);
                act.runOnUiThread(() -> act.toast("تعذر حفظ السلسلة مؤقتاً، تأكد من وجود مساحة كافية"));
            }
        });
    }

    /** Runs in the background at launch. Returns false when there is nothing to go back to. */
    boolean restore() {
        try {
            JSONObject o = vault.series();
            if (o == null) return false;
            JSONArray list = o.getJSONArray("entries");
            if (list.length() == 0) return false;
            List<Entry> old = new ArrayList<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject j = list.getJSONObject(i);
                Entry e = new Entry();
                e.text = j.getString("text");
                e.number = j.optString("number");
                e.link = j.getString("link");
                e.mark = j.getString("mark");
                e.taken = j.getLong("taken");
                e.file = j.getString("file");
                old.add(e);
            }
            final boolean w = o.getBoolean("writing");
            final Bitmap b = w ? MainActivity.forScreen(vault.seriesPhoto(old.get(old.size() - 1).file)) : null;
            act.runOnUiThread(() -> {
                active = true;
                writing = w;
                entries.clear();
                entries.addAll(old);
                act.hidePanel();
                if (w) showEntry(b); else refresh();
                act.toast("هذه السلسلة لم تكتمل، يمكنك متابعتها");
            });
            return true;
        } catch (Exception | OutOfMemoryError e) {
            Log.e("ARCamera", "series restore failed", e);
            return false;
        }
    }

    // ---- leaving ----

    /** Returns false when no series is open. */
    boolean back() {
        if (!active) return false;
        if (busy) return true;
        if (writing) askRedo(); else askCancel();
        return true;
    }

    private void askRedo() {
        if (busy || !writing) return;
        act.hideKeyboard();
        act.show(new AlertDialog.Builder(act).setTitle("إعادة التصوير؟")
                .setMessage("ستُحذف هذه الصورة وما كتبته لها فقط. باقي السلسلة كما هو.")
                .setPositiveButton("البقاء", null)
                .setNegativeButton("إعادة التصوير", (d, w) -> {
                    if (busy || !writing) return;
                    final String file = entries.remove(entries.size() - 1).file;
                    writing = false;
                    image.setImageBitmap(null);
                    if (entries.isEmpty()) act.background(vault::clearSeries);
                    else {
                        save();
                        act.background(() -> vault.dropSeriesPhoto(file));
                    }
                    refresh();
                }));
    }

    private void askCancel() {
        if (busy) return;
        if (entries.isEmpty()) { close(); return; }
        act.show(new AlertDialog.Builder(act).setTitle("إلغاء السلسلة؟")
                .setMessage("ستُحذف كل صور هذه السلسلة وبياناتها. عددها: " + entries.size())
                .setPositiveButton("البقاء", null)
                .setNegativeButton("حذف السلسلة", (d, w) -> { act.background(vault::clearSeries); close(); }));
    }

    private void close() {
        active = writing = busy = false;
        entries.clear();
        image.setImageBitmap(null);
        text.setText("");
        digits.setText("");
        link.setText("");
        refresh();
        act.openPanel();
    }

    // ---- the file ----

    private void askFinish() {
        if (busy || entries.isEmpty()) return;
        take();
        act.hideKeyboard();
        save();
        EditText title = field("اسم الملف (اختياري)"), who = field("طالب البيان (لا يُشارك)");
        title.setId(R.id.seriesTitle);
        Digits.join(title, who);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * act.getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(title);
        box.addView(who);
        act.show(new AlertDialog.Builder(act).setTitle("الانتهاء والمشاركة")
                .setMessage("عدد الصور: " + entries.size() + ". اختر نوع الملف:").setView(box)
                .setNeutralButton("إلغاء", null)
                .setNegativeButton("Word", (d, w) -> export("docx", title.getText().toString(), who.getText().toString()))
                .setPositiveButton("PDF", (d, w) -> export("pdf", title.getText().toString(), who.getText().toString())));
    }

    private EditText field(String hint) {
        EditText e = new EditText(act);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        return e;
    }

    private void export(String format, String name, String requester) {
        if (busy) return;
        busy = true;
        refresh();
        act.toast("جارٍ إنشاء الملف…");
        final List<Entry> all = new ArrayList<>(entries);
        final long now = System.currentTimeMillis();
        final String title = name.trim().isEmpty() ? "سلسلة " + Watermark.dateText(now) : Words.joinDigits(name.trim()), who = Words.joinDigits(requester.trim());
        act.background(() -> {
            byte[] made = null;
            try {
                List<SeriesDocx.Row> rows = new ArrayList<>();
                StringBuilder body = new StringBuilder(), marks = new StringBuilder();
                byte[] thumb = null;
                for (int i = 0; i < all.size(); i++) {
                    Entry e = all.get(i);
                    Bitmap b = MainActivity.forScreen(vault.seriesPhoto(e.file));
                    if (thumb == null) thumb = jpeg(b, 240);
                    rows.add(new SeriesDocx.Row(Words.withNumber(e.text, e.number), e.link, jpeg(b, Math.min(1200, b.getWidth()))));
                    b.recycle();
                    if (i > 0) body.append("\n\n");
                    body.append(i + 1).append(") ").append(Words.withNumber(e.text, e.number));
                    if (!e.link.isEmpty()) body.append("\nالصلة: ").append(e.link);
                    if (("\n" + marks + "\n").contains("\n" + e.mark + "\n")) continue;
                    if (marks.length() > 0) marks.append('\n');
                    marks.append(e.mark);
                }
                String date = Watermark.dateText(now);
                byte[] file = format.equals("pdf") ? SeriesPdf.build(title, date, rows) : SeriesDocx.build(title, date, rows);
                vault.addFile(file, thumb, title, body.toString(), who, marks.toString(), now, format, all.size());
                vault.clearSeries();
                made = file;
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "series export failed", e);
            }
            final byte[] done = made;
            act.runOnUiThread(() -> {
                busy = false;
                if (done == null) {
                    refresh();
                    act.toast("تعذر إنشاء الملف. السلسلة ما زالت محفوظة، حاول مرة أخرى");
                    return;
                }
                close();
                act.toast("تم الحفظ في الأرشيف المشفر");
                act.shareFile(done, title, format);
            });
        });
    }

    private static byte[] jpeg(Bitmap b, int side) throws IOException {
        Bitmap s = Bitmap.createScaledBitmap(b, side, side, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!s.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException("compress failed");
        if (s != b) s.recycle();
        return out.toByteArray();
    }
}
