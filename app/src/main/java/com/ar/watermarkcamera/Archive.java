package com.ar.watermarkcamera;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The search screen and the full record screen. Everything is listed, newest first, until something is typed. */
final class Archive {
    private final MainActivity act;
    private final Vault vault;
    private final View screen, detail;
    private final EditText query;
    private final TextView info, text, date, who, mark;
    private final ImageView image;
    private final LruCache<Long, Bitmap> thumbs = new LruCache<>(60);
    private List<Vault.Item> all = new ArrayList<>(), found = new ArrayList<>();
    private Vault.Item shown;
    private byte[] shownJpeg;
    private final TextView scopeAll, scopeFiles;
    private final View openFile;
    private boolean filesOnly;

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return found.size(); }
        @Override public Object getItem(int i) { return found.get(i); }
        @Override public long getItemId(int i) { return found.get(i).id; }
        @Override public View getView(int i, View v, ViewGroup parent) {
            if (v == null) {
                v = act.getLayoutInflater().inflate(R.layout.row, parent, false);
                v.findViewById(R.id.rowImage).setClipToOutline(true);
            }
            Vault.Item it = found.get(i);
            ((TextView) v.findViewById(R.id.rowText)).setText(it.text.isEmpty() && it.number.isEmpty() ? "بدون بيانات" : Words.withNumber(it.text, it.number));
            ((TextView) v.findViewById(R.id.rowDate)).setText((it.isFile() ? kind(it) + "\n" : "") + Watermark.dateTimeText(it.taken)
                    + (it.who.isEmpty() ? "" : "  |  طالب البيان: " + it.who));
            ((ImageView) v.findViewById(R.id.rowImage)).setImageBitmap(thumb(it.id));
            return v;
        }
    };

    Archive(MainActivity a, Vault v) {
        act = a;
        vault = v;
        screen = a.findViewById(R.id.archive);
        detail = a.findViewById(R.id.detail);
        query = a.findViewById(R.id.query);
        info = a.findViewById(R.id.info);
        image = a.findViewById(R.id.detailImage);
        text = a.findViewById(R.id.detailText);
        date = a.findViewById(R.id.detailDate);
        who = a.findViewById(R.id.detailWho);
        mark = a.findViewById(R.id.detailMark);
        Digits.join(query);
        ListView list = a.findViewById(R.id.results);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, x, i, id) -> show(found.get(i)));
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int b, int c, int d) { }
            @Override public void onTextChanged(CharSequence s, int b, int c, int d) { }
            @Override public void afterTextChanged(Editable e) { filter(); }
        });
        scopeAll = a.findViewById(R.id.scopeAll);
        scopeFiles = a.findViewById(R.id.scopeFiles);
        openFile = a.findViewById(R.id.detailOpen);
        scopeAll.setOnClickListener(x -> scope(false));
        scopeFiles.setOnClickListener(x -> scope(true));
        openFile.setOnClickListener(x -> {
            if (shownJpeg != null && shown.isFile()) act.openFile(shownJpeg, shown.text, shown.format);
        });
        a.findViewById(R.id.closeArchive).setOnClickListener(x -> back());
        a.findViewById(R.id.backup).setOnClickListener(x -> act.askBackup());
        a.findViewById(R.id.restore).setOnClickListener(x -> act.askRestore());
        a.findViewById(R.id.closeDetail).setOnClickListener(x -> back());
        // The requester is for the archive only and is never shared.
        a.findViewById(R.id.detailShare).setOnClickListener(x -> {
            if (shownJpeg == null) return;
            if (shown.isFile()) act.shareFile(shownJpeg, shown.text, shown.format);
            else act.share(shownJpeg, Words.withNumber(shown.text, shown.number), shown.taken);
        });
        a.findViewById(R.id.detailEdit).setOnClickListener(x -> edit());
        a.findViewById(R.id.detailDelete).setOnClickListener(x -> askDelete());
    }

    void open() {
        query.setText("");
        scope(false);
        info.setText("جارٍ فتح الأرشيف…");
        screen.setVisibility(View.VISIBLE);
        load();
    }

    private static String kind(Vault.Item i) { return (i.format.equals("pdf") ? "ملف PDF" : "ملف Word") + "، عدد البيانات: " + i.count; }

    /** Searches everything, or only the PDF and Word files. */
    private void scope(boolean files) {
        filesOnly = files;
        for (TextView t : new TextView[]{scopeAll, scopeFiles}) {
            boolean on = (t == scopeFiles) == files;
            t.setSelected(on);
            t.setBackgroundResource(on ? R.drawable.bg_button : R.drawable.bg_chip);
            t.setTextColor(on ? 0xFF16202B : 0xFFFFFFFF);
        }
        filter();
    }

    /** Reloads the list after a restore, if it is on screen. */
    void refresh() { if (screen.getVisibility() == View.VISIBLE) load(); }

    private void load() {
        act.background(() -> {
            try {
                List<Vault.Item> list = vault.all();
                act.runOnUiThread(() -> { all = list; filter(); });
            } catch (Exception e) {
                Log.e("ARCamera", "archive failed", e);
                act.runOnUiThread(() -> info.setText("تعذر فتح الأرشيف المشفر"));
            }
        });
    }

    private void filter() {
        String q = Words.joinDigits(query.getText().toString());
        found = new ArrayList<>();
        boolean every = q.trim().isEmpty();
        int total = 0;
        for (Vault.Item i : all) {
            if (filesOnly && !i.isFile()) continue;
            total++;
            if (every || Words.match(i.plain, q)) found.add(i);
        }
        adapter.notifyDataSetChanged();
        if (every) info.setText(total == 0 ? filesOnly ? "لا توجد ملفات PDF أو Word بعد" : "الأرشيف فارغ. احفظ أول صورة لتظهر هنا"
                : filesOnly ? "اكتب أي كلمة من داخل الملفات أو اسمها أو تاريخها. عدد الملفات: " + total
                : "اكتب أي كلمة من البيانات أو العلامة المائية أو التاريخ. عدد المحفوظ: " + total);
        else info.setText(found.isEmpty() ? "لا توجد نتائج" : "عدد النتائج: " + found.size());
    }

    private Bitmap thumb(long id) {
        Bitmap b = thumbs.get(id);
        if (b != null) return b;
        try {
            byte[] j = vault.thumb(id);
            b = j == null ? null : BitmapFactory.decodeByteArray(j, 0, j.length);
        } catch (Exception e) {
            Log.e("ARCamera", "thumb failed", e);
        }
        if (b != null) thumbs.put(id, b);
        return b;
    }

    private void show(Vault.Item it) {
        act.hideKeyboard();
        shown = it;
        shownJpeg = null;
        text.setText(it.isFile() ? it.text + "\n" + kind(it) + "\n\n" + it.body : Words.withNumber(it.text, it.number));
        ((TextView) act.findViewById(R.id.detailTitle)).setText(it.isFile() ? "بيانات الملف" : "البيانات");
        openFile.setVisibility(it.isFile() ? View.VISIBLE : View.GONE);
        who.setText("طالب البيان: " + it.who);
        who.setVisibility(it.who.isEmpty() ? View.GONE : View.VISIBLE);
        mark.setText("العلامة المائية: " + it.mark.replace("\n", "، "));
        mark.setVisibility(it.mark.isEmpty() ? View.GONE : View.VISIBLE);
        date.setText((it.isFile() ? "تاريخ ووقت الإنشاء: " : "تاريخ ووقت التصوير: ") + Watermark.dateTimeText(it.taken));
        image.setImageBitmap(it.isFile() ? null : thumb(it.id));
        image.setVisibility(it.isFile() ? View.GONE : View.VISIBLE);
        detail.setVisibility(View.VISIBLE);
        act.background(() -> {
            try {
                byte[] j = vault.photo(it);
                Bitmap b = it.isFile() || j.length == 0 ? null : MainActivity.forScreen(j);
                act.runOnUiThread(() -> {
                    if (shown != it) return;
                    shownJpeg = j;
                    image.setImageBitmap(b);
                    if (!it.isFile() && j.length == 0) image.setVisibility(View.GONE);
                });
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "photo failed", e);
                act.runOnUiThread(() -> act.toast(it.isFile() ? "تعذر فتح الملف المشفر" : "تعذر فتح الصورة المشفرة"));
            }
        });
    }

    private void edit() {
        final Vault.Item it = shown;
        final byte[] jpeg = shownJpeg;
        if (it == null || jpeg == null) return;
        if (act.seriesOpen()) { act.toast("أنهِ السلسلة المفتوحة أولاً ثم عدّل"); return; }
        if (it.isFile() && it.entries.isEmpty()) { act.toast("هذا الملف من إصدار أقدم ولا يمكن تعديله"); return; }
        // Closes the record, then the list, to reach the writing screen underneath.
        back();
        back();
        act.edit(it, jpeg);
    }

    private void askDelete() {
        final Vault.Item it = shown;
        if (it == null) return;
        act.show(new AlertDialog.Builder(act).setTitle("حذف السجل؟")
                .setMessage((it.isFile() ? "سيُحذف الملف وبياناته" : "ستُحذف الصورة وبياناتها") + " نهائياً ولا يمكن الرجوع عن ذلك.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("حذف", (d, w) -> act.background(() -> {
                    try {
                        vault.delete(it);
                        act.runOnUiThread(() -> { if (shown == it) back(); act.toast("تم الحذف"); });
                    } catch (RuntimeException e) {
                        act.runOnUiThread(() -> act.toast("تعذر الحذف"));
                    }
                    load();
                })));
    }

    /** Returns false when neither screen is open. */
    boolean back() {
        act.hideKeyboard();
        if (detail.getVisibility() == View.VISIBLE) {
            detail.setVisibility(View.GONE);
            shown = null;
            shownJpeg = null;
            image.setImageBitmap(null);
            return true;
        }
        if (screen.getVisibility() != View.VISIBLE) return false;
        screen.setVisibility(View.GONE);
        query.setText("");
        all = new ArrayList<>();
        found = new ArrayList<>();
        adapter.notifyDataSetChanged();
        thumbs.evictAll();
        return true;
    }
}
