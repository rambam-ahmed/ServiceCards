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
 * An entry may also have words only, when there is no photo to take.
 * Every step is kept encrypted, so a series survives the phone closing the app.
 * A finished file opens here again to be corrected or added to, and is then written anew.
 */
final class Series {
    private static final class Entry {
        String text = "", number = "", link = "", mark = "", file = "";
        long taken;
        boolean hasPhoto() { return !file.isEmpty(); }
    }

    private final MainActivity act;
    private final Vault vault;
    private final View screen, bar;
    private final TextView number, barText;
    private final ImageView image;
    private final EditText text, digits, link;
    private final Button previous, next, finish, redo, delete, barFinish, noPhoto, up, down;
    private final List<Entry> entries = new ArrayList<>();
    private boolean active, writing, busy;
    /** The photo on the writing screen, and the one being taken again, or -1. */
    private int index, retake = -1;
    /** The archive record being changed, or 0 for a new series. */
    private long editing;
    private String oldTitle = "", oldWho = "";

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
        previous = a.findViewById(R.id.seriesPrevious);
        delete = a.findViewById(R.id.seriesDelete);
        next = a.findViewById(R.id.seriesNext);
        finish = a.findViewById(R.id.seriesFinish);
        redo = a.findViewById(R.id.seriesRedo);
        barFinish = a.findViewById(R.id.seriesBarFinish);
        noPhoto = a.findViewById(R.id.seriesNoPhoto);
        up = a.findViewById(R.id.seriesUp);
        down = a.findViewById(R.id.seriesDown);
        up.setOnClickListener(x -> move(-1));
        down.setOnClickListener(x -> move(1));
        noPhoto.setOnClickListener(x -> addWithoutPhoto());
        Digits.join(text, digits, link);
        IdCheck.watch(digits, a.findViewById(R.id.seriesDigitsCheck));
        next.setOnClickListener(x -> next());
        finish.setOnClickListener(x -> askFinish());
        barFinish.setOnClickListener(x -> askFinish());
        previous.setOnClickListener(x -> { if (!busy && index > 0) go(index - 1); });
        delete.setOnClickListener(x -> askDelete());
        redo.setOnClickListener(x -> redo());
        a.findViewById(R.id.seriesCancel).setOnClickListener(x -> askCancel());
    }

    boolean active() { return active; }

    /** True while a file is being made or opened, when no photo can be taken. */
    boolean busy() { return busy; }

    void start() {
        reset();
        active = true;
        refresh();
    }

    private void reset() {
        active = writing = busy = false;
        index = 0;
        retake = -1;
        editing = 0;
        oldTitle = oldWho = "";
        entries.clear();
        clearScreen();
    }

    private void clearScreen() {
        image.setImageBitmap(null);
        text.setText("");
        digits.setText("");
        link.setText("");
    }

    /** The finished photo is already stored as "file"; now its words are asked for. */
    void photoReady(String file, Bitmap picture, long taken, String mark) {
        String old = null;
        Entry e;
        if (retake >= 0 && retake < entries.size()) {
            // Taken again: the words stay, only the photo changes.
            index = retake;
            e = entries.get(index);
            old = e.file;
        } else {
            e = new Entry();
            entries.add(e);
            index = entries.size() - 1;
        }
        e.file = file;
        e.taken = taken;
        e.mark = mark;
        retake = -1;
        writing = true;
        save();
        if (old != null && !old.isEmpty()) {
            final String gone = old;
            act.background(() -> vault.dropSeriesPhoto(gone));
        }
        showEntry(picture);
    }

    /** Goes straight to the words. A photo can still be taken for this entry later. */
    /** Moves the person on screen one place earlier (-1) or later (+1); the one in that place takes this one's place. */
    private void move(int by) {
        int to = index + by;
        if (busy || !writing || to < 0 || to >= entries.size()) return;
        take();
        Entry e = entries.get(index);
        entries.set(index, entries.get(to));
        entries.set(to, e);
        index = to;
        save();
        refresh();
        act.toast("أصبح رقم " + (index + 1));
    }

    private void addWithoutPhoto() {
        if (!active || busy || writing || retake >= 0 || act.capturing()) return;
        Entry e = new Entry();
        e.taken = System.currentTimeMillis();
        entries.add(e);
        index = entries.size() - 1;
        writing = true;
        save();
        showEntry(null);
    }

    private void showEntry(Bitmap picture) {
        Entry e = entries.get(index);
        image.setImageBitmap(picture);
        text.setText(e.text);
        digits.setText(e.number);
        link.setText(e.link);
        refresh();
    }

    /** Opens the writing screen of one photo, keeping what was typed for the one on screen now. */
    private void go(int to) {
        act.hideKeyboard();
        take();
        index = to;
        writing = true;
        retake = -1;
        save();
        final Entry e = entries.get(to);
        showEntry(null);
        if (!e.hasPhoto()) return;
        act.background(() -> {
            try {
                final Bitmap b = MainActivity.forScreen(vault.seriesPhoto(e.file));
                act.runOnUiThread(() -> { if (writing && index < entries.size() && entries.get(index) == e) image.setImageBitmap(b); });
            } catch (Exception | OutOfMemoryError x) {
                Log.e("ARCamera", "series photo failed", x);
                act.runOnUiThread(() -> act.toast("تعذر فتح الصورة المشفرة"));
            }
        });
    }

    private void refresh() {
        boolean last = index >= entries.size() - 1;
        String kind = editing != 0 ? "تعديل السلسلة: " : "سلسلة مرتبطة: ";
        screen.setVisibility(active && writing ? View.VISIBLE : View.GONE);
        bar.setVisibility(active ? View.VISIBLE : View.GONE);
        act.findViewById(R.id.noPhoto).setVisibility(active ? View.GONE : View.VISIBLE);
        boolean photo = index >= entries.size() || entries.get(index).hasPhoto();
        number.setText(kind + "رقم " + (index + 1) + (entries.size() > 1 ? " من " + entries.size() : "") + (photo ? "" : " (بدون صورة)"));
        redo.setText(photo ? "إعادة التصوير" : "التقاط صورة");
        noPhoto.setVisibility(retake >= 0 ? View.GONE : View.VISIBLE);
        barText.setText(retake >= 0 ? "تصوير رقم " + (retake + 1) : kind + "رقم " + (entries.size() + 1));
        barFinish.setVisibility(entries.isEmpty() || retake >= 0 ? View.GONE : View.VISIBLE);
        finish.setText(busy ? "جارٍ الإنشاء…" : "الانتهاء والمشاركة");
        next.setText(editing != 0 && last ? "إضافة جديد" : "التالي");
        previous.setVisibility(index > 0 ? View.VISIBLE : View.GONE);
        up.setVisibility(entries.size() > 1 ? View.VISIBLE : View.GONE);
        down.setVisibility(entries.size() > 1 ? View.VISIBLE : View.GONE);
        for (Button b : new Button[]{previous, next, finish, redo, delete, barFinish, up, down}) {
            b.setEnabled(!busy);
            b.setAlpha(busy ? 0.5f : 1f);
        }
        if (!busy) {
            up.setEnabled(index > 0);
            up.setAlpha(index > 0 ? 1f : 0.4f);
            down.setEnabled(index < entries.size() - 1);
            down.setAlpha(index < entries.size() - 1 ? 1f : 0.4f);
        }
        text.setEnabled(!busy);
        digits.setEnabled(!busy);
        link.setEnabled(!busy);
    }

    private void take() {
        if (!writing || index >= entries.size()) return;
        Entry e = entries.get(index);
        e.text = Words.joinDigits(text.getText().toString().trim());
        e.number = Words.joinDigits(digits.getText().toString().trim());
        e.link = Words.joinDigits(link.getText().toString().trim());
    }

    private void next() {
        if (busy) return;
        if (index < entries.size() - 1) { go(index + 1); return; }
        take();
        toCamera();
    }

    private void toCamera() {
        act.hideKeyboard();
        writing = false;
        clearScreen();
        save();
        refresh();
    }

    /** Takes the photo on screen again and keeps its words. */
    private void redo() {
        if (busy || !writing) return;
        take();
        retake = index;
        toCamera();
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
            state = new JSONObject().put("entries", list).put("writing", writing || retake >= 0)
                    .put("index", retake >= 0 ? retake : index).put("editing", editing).put("title", oldTitle).put("oldWho", oldWho).toString();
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
                old.add(entry(list.getJSONObject(i)));
            }
            final boolean w = o.getBoolean("writing");
            final int at = Math.max(0, Math.min(o.optInt("index", old.size() - 1), old.size() - 1));
            final long record = o.optLong("editing");
            final String title = o.optString("title"), who = o.optString("oldWho");
            final Bitmap b = w && old.get(at).hasPhoto() ? MainActivity.forScreen(vault.seriesPhoto(old.get(at).file)) : null;
            act.runOnUiThread(() -> {
                reset();
                active = true;
                writing = w;
                index = at;
                editing = record;
                oldTitle = title;
                oldWho = who;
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

    /** Opens a finished file again. Its record stays as it is until the new file has been written. */
    void edit(Vault.Item it) {
        if (active) return;
        active = busy = true;
        act.toast("جارٍ فتح الملف للتعديل…");
        act.background(() -> {
            try {
                vault.clearSeries();
                List<byte[]> photos = vault.sources(it);
                JSONArray list = new JSONArray(it.entries);
                if (photos.isEmpty() || photos.size() != list.length()) throw new IOException("photos missing");
                List<Entry> all = new ArrayList<>();
                for (int i = 0; i < photos.size(); i++) {
                    Entry e = entry(list.getJSONObject(i));
                    e.file = photos.get(i).length == 0 ? "" : vault.addSeriesPhoto(photos.get(i));
                    all.add(e);
                }
                act.runOnUiThread(() -> {
                    reset();
                    active = true;
                    editing = it.id;
                    oldTitle = it.text;
                    oldWho = it.who;
                    entries.addAll(all);
                    go(0);
                });
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "series edit failed", e);
                vault.clearSeries();
                act.runOnUiThread(() -> { reset(); refresh(); act.toast("تعذر فتح الملف للتعديل"); });
            }
        });
    }

    private static Entry entry(JSONObject j) throws JSONException {
        Entry e = new Entry();
        e.text = j.getString("text");
        e.number = j.optString("number");
        e.link = j.getString("link");
        e.mark = j.getString("mark");
        e.taken = j.getLong("taken");
        e.file = j.optString("file");
        return e;
    }

    // ---- leaving ----

    /** Returns false when no series is open. */
    boolean back() {
        if (!active) return false;
        if (busy) return true;
        if (writing) askCancel();
        else if (retake >= 0) go(retake);
        else if (!entries.isEmpty()) go(entries.size() - 1);
        else askCancel();
        return true;
    }

    private void askDelete() {
        if (busy || !writing) return;
        act.hideKeyboard();
        act.show(new AlertDialog.Builder(act).setTitle("حذف هذا البيان؟")
                .setMessage("سيُحذف رقم " + (index + 1) + " بصورته وما كتبته له من السلسلة. الباقي كما هو.")
                .setPositiveButton("البقاء", null)
                .setNegativeButton("حذف", (d, w) -> {
                    if (busy || !writing || index >= entries.size()) return;
                    take();
                    final String file = entries.remove(index).file;
                    // What is on screen belongs to the deleted photo and must not reach the next one.
                    writing = false;
                    if (entries.isEmpty()) {
                        index = 0;
                        toCamera();
                    } else go(Math.min(index, entries.size() - 1));
                    if (!file.isEmpty()) act.background(() -> vault.dropSeriesPhoto(file));
                }));
    }

    private void askCancel() {
        if (busy) return;
        if (entries.isEmpty() && editing == 0) { act.background(vault::clearSeries); close(); return; }
        act.hideKeyboard();
        act.show(new AlertDialog.Builder(act).setTitle(editing != 0 ? "إلغاء التعديل؟" : "إلغاء السلسلة؟")
                .setMessage(editing != 0 ? "لن تُحفظ تعديلاتك، ويبقى الملف الأصلي في الأرشيف كما هو."
                        : "ستُحذف كل بيانات هذه السلسلة وصورها. عددها: " + entries.size())
                .setPositiveButton("البقاء", null)
                .setNegativeButton(editing != 0 ? "إلغاء التعديل" : "حذف السلسلة", (d, w) -> { act.background(vault::clearSeries); close(); }));
    }

    private void close() {
        reset();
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
        title.setText(oldTitle);
        who.setText(oldWho);
        Digits.join(title, who);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * act.getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(title);
        box.addView(who);
        act.show(new AlertDialog.Builder(act).setTitle("الانتهاء والمشاركة")
                .setMessage("عدد البيانات: " + entries.size() + ". اختر نوع الملف:").setView(box)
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
        final long now = System.currentTimeMillis(), record = editing;
        final String title = name.trim().isEmpty() ? "سلسلة " + Watermark.dateText(now) : Words.joinDigits(name.trim()), who = Words.joinDigits(requester.trim());
        act.background(() -> {
            byte[] made = null;
            try {
                List<SeriesDocx.Row> rows = new ArrayList<>();
                StringBuilder body = new StringBuilder(), marks = new StringBuilder();
                byte[] thumb = null;
                List<byte[]> photos = new ArrayList<>();
                JSONArray list = new JSONArray();
                for (int i = 0; i < all.size(); i++) {
                    Entry e = all.get(i);
                    byte[] page = new byte[0];
                    if (e.hasPhoto()) {
                        byte[] full = vault.seriesPhoto(e.file);
                        Bitmap b = MainActivity.forScreen(full);
                        if (thumb == null) thumb = jpeg(b, 240);
                        // A photo that is small enough is kept as it is, so editing a file again and again does not wear it out.
                        page = b.getWidth() <= 1200 ? full : jpeg(b, 1200);
                        b.recycle();
                    }
                    rows.add(new SeriesDocx.Row(Words.withNumber(e.text, e.number), e.link, page));
                    photos.add(page);
                    list.put(new JSONObject().put("text", e.text).put("number", e.number).put("link", e.link).put("mark", e.mark).put("taken", e.taken));
                    if (i > 0) body.append("\n\n");
                    body.append(i + 1).append(") ").append(Words.withNumber(e.text, e.number));
                    if (!e.link.isEmpty()) body.append("\nالصلة: ").append(e.link);
                    if (e.mark.isEmpty() || ("\n" + marks + "\n").contains("\n" + e.mark + "\n")) continue;
                    if (marks.length() > 0) marks.append('\n');
                    marks.append(e.mark);
                }
                String date = Watermark.dateText(now);
                byte[] file = format.equals("pdf") ? SeriesPdf.build(title, date, rows) : SeriesDocx.build(title, date, rows);
                vault.saveFile(record, Vault.bundle(file, photos), thumb == null ? new byte[0] : thumb, title, body.toString(), who, marks.toString(), now, format, all.size(), list.toString());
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
