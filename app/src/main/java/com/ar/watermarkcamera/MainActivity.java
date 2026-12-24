package com.ar.watermarkcamera;

import android.Manifest;
import android.content.ClipData;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaActionSound;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.view.CameraController;
import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends ComponentActivity {
    private static final int[] COLORS = {0xFFFFFFFF, 0xFF000000, 0xFFFFEB3B, 0xFFFF9800, 0xFFF44336,
            0xFFFF4FA3, 0xFF9C27B0, 0xFF2196F3, 0xFF00E5FF, 0xFF4CAF50};
    private static final String[] COLOR_NAMES = {"أبيض", "أسود", "أصفر", "برتقالي", "أحمر",
            "وردي", "بنفسجي", "أزرق", "سماوي", "أخضر"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MediaActionSound sound = new MediaActionSound();
    private SharedPreferences prefs;
    private LifecycleCameraController camera;
    private boolean cameraStarted, askedOnce, flashOn, busy;
    private final Runnable watchdog = () -> {
        Log.w("ARCamera", "capture timed out");
        setBusy(false);
        toast("الكاميرا لم تستجب، حاول مرة أخرى");
    };

    private WatermarkView markView;
    private TextView chip;
    private EditText word;
    private View panel, noPermission, shutter, blink;
    private ImageButton flash;
    private ImageView reviewImage;
    private LinearLayout colors;
    private View review, adjust, done;
    private CropView crop;
    private SeekBar zoomBar;
    private Shot shot;
    private long backAt;

    /** A photo just taken, kept in memory until the user has adjusted it. */
    private static final class Shot {
        byte[] jpeg;
        int degrees;
        long taken;
        Watermark mark;
    }
    private EditText caption, number, requester;
    private Button save;
    private Vault vault;
    private Archive archive;
    /** The finished photo on the writing screen. savedId is 0 until it is stored in the archive. */
    private byte[] photo;
    private long photoTaken, savedId;
    private String savedText = "", savedNumber = "", savedWho = "", photoMark = "";
    private boolean saving;

    private final ActivityResultLauncher<String[]> askPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                askedOnce = true;
                refreshPermission();
            });

    private static final long SHARED_FOR = 2 * 60_000;
    private AlertDialog dialog;
    private Series series;
    private Button startSeries;
    private char[] password;

    private final ActivityResultLauncher<String> pickNew = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/octet-stream"), this::backup);
    private final ActivityResultLauncher<String[]> pickOld = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::restore);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Debug builds stay visible so the automatic test can take screenshots.
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0)
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prefs = getSharedPreferences("mark", MODE_PRIVATE);

        markView = findViewById(R.id.mark);
        chip = findViewById(R.id.chip);
        word = findViewById(R.id.word);
        panel = findViewById(R.id.panelBack);
        noPermission = findViewById(R.id.noPermission);
        shutter = findViewById(R.id.shutter);
        blink = findViewById(R.id.blink);
        flash = findViewById(R.id.flash);
        colors = findViewById(R.id.colors);
        review = findViewById(R.id.review);
        adjust = findViewById(R.id.adjust);
        done = findViewById(R.id.done);
        crop = findViewById(R.id.crop);
        zoomBar = findViewById(R.id.zoom);
        zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (user) crop.setZoom((float) (CropView.MIN * Math.pow(CropView.MAX / CropView.MIN, p / 1000.0)));
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        crop.onZoom = this::showZoom;
        findViewById(R.id.zoomIn).setOnClickListener(v -> { crop.setZoom(crop.getZoom() * 1.2f); showZoom(); });
        findViewById(R.id.zoomOut).setOnClickListener(v -> { crop.setZoom(crop.getZoom() / 1.2f); showZoom(); });
        findViewById(R.id.retake).setOnClickListener(v -> closeAdjust());
        done.setOnClickListener(v -> finishAdjust());
        reviewImage = findViewById(R.id.reviewImage);
        caption = findViewById(R.id.caption);

        markView.mark.text = prefs.getString("text", "");
        markView.mark.size = prefs.getInt("size", 25);
        markView.mark.alpha = prefs.getInt("alpha", 35);
        markView.mark.color = prefs.getInt("color", 0xFFFFFFFF);
        markView.mark.date = prefs.getBoolean("date", true);
        CheckBox showDate = findViewById(R.id.showDate);
        showDate.setChecked(markView.mark.date);
        showDate.setOnCheckedChangeListener((v, on) -> {
            markView.mark.date = on;
            markView.invalidate();
            prefs.edit().putBoolean("date", on).apply();
        });
        showWord(markView.mark.text);
        buildColors();

        word.setText(markView.mark.text);
        word.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                markView.mark.text = e.toString();
                markView.invalidate();
            }
        });
        word.setOnEditorActionListener((v, id, ev) -> { closePanel(); return true; });

        SeekBar size = findViewById(R.id.size), alpha = findViewById(R.id.alpha);
        size.setProgress(markView.mark.size);
        alpha.setProgress(markView.mark.alpha);
        SeekBar.OnSeekBarChangeListener slide = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (b.getId() == R.id.size) markView.mark.size = p; else markView.mark.alpha = p;
                markView.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { hideKeyboard(); }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        };
        size.setOnSeekBarChangeListener(slide);
        alpha.setOnSeekBarChangeListener(slide);

        findViewById(R.id.start).setOnClickListener(v -> closePanel());
        findViewById(R.id.edit).setOnClickListener(v -> openPanel());
        chip.setOnClickListener(v -> openPanel());
        shutter.setOnClickListener(v -> shoot());
        flash.setOnClickListener(v -> {
            flashOn = !flashOn;
            flash.setImageResource(flashOn ? R.drawable.ic_flash_on : R.drawable.ic_flash_off);
            if (camera != null) camera.setImageCaptureFlashMode(
                    flashOn ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF);
        });
        findViewById(R.id.flip).setOnClickListener(v -> flip());
        vault = new Vault(this);
        archive = new Archive(this, vault);
        series = new Series(this, vault);
        startSeries = findViewById(R.id.series);
        // Off until an unfinished series from last time has been looked for.
        startSeries.setEnabled(false);
        startSeries.setOnClickListener(v -> {
            closePanel();
            series.start();
        });
        save = findViewById(R.id.save);
        save.setOnClickListener(v -> saveRecord());
        requester = findViewById(R.id.requester);
        number = findViewById(R.id.number);
        TextWatcher changes = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { showSaveState(); }
        };
        Digits.join(word, caption, number, requester);
        caption.addTextChangedListener(changes);
        requester.addTextChangedListener(changes);
        number.addTextChangedListener(changes);
        IdCheck.watch(number, findViewById(R.id.numberCheck));
        findViewById(R.id.noPhoto).setOnClickListener(v -> {
            if (busy || shot != null || photo != null || series.active()) return;
            final long now = System.currentTimeMillis();
            showReview(new byte[0], null, now, "", "", "", "");
            caption.requestFocus();
            // Kept like a photo's draft, so the words survive the app being closed.
            background(() -> {
                try { vault.saveDraft(new byte[0], "", now); }
                catch (Exception e) { Log.e("ARCamera", "draft failed", e); }
            });
        });
        findViewById(R.id.search).setOnClickListener(v -> archive.open());
        findViewById(R.id.share).setOnClickListener(v -> {
            if (photo != null) share(photo, Words.joinDigits(Words.withNumber(caption.getText().toString().trim(), number.getText().toString().trim())), photoTaken);
        });
        findViewById(R.id.again).setOnClickListener(v -> leaveReview());
        findViewById(R.id.grant).setOnClickListener(v -> {
            if (askedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            else ask();
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (adjust.getVisibility() == View.VISIBLE) {
                    if (!done.isEnabled()) return;
                    long now = System.currentTimeMillis();
                    if (now - backAt < 3000) closeAdjust();
                    else { backAt = now; toast("الصورة لم تُحفظ بعد. اضغط رجوع مرة أخرى لإلغائها"); }
                } else if (archive.back()) return;
                else if (review.getVisibility() == View.VISIBLE) leaveReview();
                else if (panel.getVisibility() == View.VISIBLE && prefs.contains("text")) closePanel();
                else if (series.back()) return;
                else finish();
            }
        });

        // The word is asked for on every launch, with the last one ready to reuse.
        if (state != null && !state.getBoolean("panel", true)) panel.setVisibility(View.GONE);
        background(() -> {
            if (!series.restore()) restoreDraft();
            runOnUiThread(() -> startSeries.setEnabled(true));
        });
        if (!granted()) ask();
    }

    @Override protected void onStart() {
        super.onStart();
        background(this::cleanShared);
    }

    void background(Runnable r) { if (!worker.isShutdown()) worker.execute(r); }

    void show(AlertDialog.Builder b) { dialog = b.show(); }

    // ---- backup ----

    void askBackup() {
        askPassword("نسخة احتياطية", "اختر كلمة مرور من 8 أحرف على الأقل واحفظها جيداً. بدونها لا يمكن فتح النسخة أبداً.", true,
                () -> pickNew.launch("AR-Camera-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".arbackup"));
    }

    void askRestore() {
        askPassword("استعادة نسخة", "اكتب كلمة مرور النسخة ثم اختر ملفها. لن يُحذف شيء من الأرشيف الحالي.", false,
                () -> pickOld.launch(new String[]{"*/*"}));
    }

    private void askPassword(String title, String message, boolean twice, Runnable next) {
        hideKeyboard();
        EditText first = passwordField("كلمة المرور"), second = passwordField("أعد كتابة كلمة المرور");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(first);
        if (twice) box.addView(second);
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setView(box)
                .setNegativeButton("إلغاء", null).setPositiveButton("متابعة", null));
        // Set here, not in the builder, so a mistake does not close the dialog.
        final AlertDialog d = dialog;
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (first.length() < 8) { first.setError("8 أحرف على الأقل"); return; }
            if (twice && !first.getText().toString().equals(second.getText().toString())) {
                second.setError("الكلمتان غير متطابقتين");
                return;
            }
            password = first.getText().toString().toCharArray();
            d.dismiss();
            next.run();
        });
    }

    private EditText passwordField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setSaveEnabled(false);
        return e;
    }

    private char[] takePassword() {
        char[] p = password;
        password = null;
        return p;
    }

    private void backup(Uri to) {
        final char[] pass = takePassword();
        if (to == null) return;
        if (pass == null) { toast("أُغلق التطبيق أثناء الاختيار، أعد المحاولة"); return; }
        toast("جارٍ إنشاء النسخة الاحتياطية…");
        background(() -> {
            String say;
            try {
                int n;
                try (OutputStream out = getContentResolver().openOutputStream(to)) {
                    if (out == null) throw new IOException("no file");
                    n = vault.exportTo(out, pass);
                }
                // A backup only counts once it has been read back in full.
                try (InputStream in = getContentResolver().openInputStream(to)) {
                    if (in == null || Vault.check(in, pass) != n) throw new IOException("verify failed");
                }
                say = "اكتملت النسخة الاحتياطية. عدد السجلات: " + n;
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "backup failed", e);
                try { DocumentsContract.deleteDocument(getContentResolver(), to); } catch (Exception ignored) { }
                say = "تعذر إنشاء النسخة الاحتياطية";
            } finally {
                Arrays.fill(pass, '\0');
            }
            final String result = say;
            runOnUiThread(() -> toast(result));
        });
    }

    private void restore(Uri from) {
        final char[] pass = takePassword();
        if (from == null) return;
        if (pass == null) { toast("أُغلق التطبيق أثناء الاختيار، أعد المحاولة"); return; }
        toast("جارٍ فحص النسخة واستعادتها…");
        background(() -> {
            String say = "كلمة المرور خطأ أو الملف تالف. لم يتغير شيء";
            try {
                // The whole file is checked before the first record is added.
                try (InputStream in = getContentResolver().openInputStream(from)) { Vault.check(in, pass); }
                say = "توقفت الاستعادة قبل اكتمالها. أعدها ولن تتكرر السجلات";
                try (InputStream in = getContentResolver().openInputStream(from)) {
                    say = "تمت الاستعادة. سجلات جديدة: " + vault.importFrom(in, pass);
                }
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "restore failed", e);
            } finally {
                Arrays.fill(pass, '\0');
            }
            final String result = say;
            runOnUiThread(() -> { toast(result); archive.refresh(); });
        });
    }

    @Override protected void onPause() {
        super.onPause();
        series.pause();
        if (photo == null || savedId != 0) return;
        final String text = caption.getText().toString(), digits = number.getText().toString(), who = requester.getText().toString();
        final String mark = photoMark;
        final long taken = photoTaken;
        background(() -> {
            try { if (vault.hasDraft()) vault.saveDraftText(text, digits, who, mark, taken); }
            catch (Exception e) { Log.e("ARCamera", "draft text failed", e); }
        });
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("panel", panel.getVisibility() == View.VISIBLE);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshPermission();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdown();
        sound.release();
    }

    // ---- permissions ----

    private boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private boolean granted() { return has(Manifest.permission.CAMERA); }

    private void ask() { askPermission.launch(new String[]{Manifest.permission.CAMERA}); }

    private void refreshPermission() {
        boolean ok = granted();
        noPermission.setVisibility(!ok && askedOnce ? View.VISIBLE : View.GONE);
        if (askedOnce && !ok) noPermission.bringToFront();
        if (ok) startCamera();
    }

    // ---- watermark panel ----

    private void showWord(String t) { chip.setText(t.isEmpty() ? "بدون علامة مائية" : t); }

    void hidePanel() { panel.setVisibility(View.GONE); }

    void openPanel() {
        word.setText(markView.mark.text);
        startSeries.setVisibility(series.active() ? View.GONE : View.VISIBLE);
        panel.setVisibility(View.VISIBLE);
    }

    /** An empty word is fine: the photo then carries only the date. */
    private void closePanel() {
        String t = Words.joinDigits(word.getText().toString().trim());
        markView.mark.text = t;
        markView.invalidate();
        showWord(t);
        prefs.edit().putString("text", t).putInt("size", markView.mark.size)
                .putInt("alpha", markView.mark.alpha)
                .putInt("color", markView.mark.color).apply();
        hideKeyboard();
        panel.setVisibility(View.GONE);
    }

    private void buildColors() {
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < COLORS.length; i++) {
            final int c = COLORS[i];
            View v = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(40 * dp), Math.round(40 * dp));
            lp.setMarginEnd(Math.round(10 * dp));
            v.setLayoutParams(lp);
            v.setContentDescription(COLOR_NAMES[i]);
            v.setOnClickListener(x -> {
                markView.mark.color = c;
                markView.invalidate();
                paintColors();
            });
            colors.addView(v);
        }
        paintColors();
    }

    private void paintColors() {
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < COLORS.length; i++) {
            boolean on = COLORS[i] == markView.mark.color;
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(COLORS[i]);
            d.setStroke(Math.round((on ? 4 : 1) * dp), on ? 0xFFFFC44D : 0x88FFFFFF);
            View v = colors.getChildAt(i);
            v.setBackground(d);
            v.setSelected(on);
            v.setScaleX(on ? 1f : 0.82f);
            v.setScaleY(on ? 1f : 0.82f);
        }
    }

    // ---- photo review and sharing ----

    private void showReview(byte[] jpeg, Bitmap picture, long taken, String mark, String text, String digits, String who) {
        photo = jpeg;
        photoMark = mark;
        photoTaken = taken;
        savedId = 0;
        savedText = savedNumber = savedWho = "";
        reviewImage.setImageBitmap(picture);
        reviewImage.setVisibility(jpeg.length > 0 ? View.VISIBLE : View.INVISIBLE);
        caption.setText(text);
        number.setText(digits);
        requester.setText(who);
        showSaveState();
        review.setVisibility(View.VISIBLE);
    }

    /** True from pressing the shutter until the photo is ready to adjust. */
    boolean capturing() { return busy || shot != null; }

    boolean seriesOpen() { return series.active(); }

    /** Opens a saved record again, to be corrected and shared once more. */
    void edit(Vault.Item it, byte[] jpeg) {
        if (it.isFile()) { series.edit(it); return; }
        background(() -> {
            try {
                final Bitmap b = jpeg.length == 0 ? null : forScreen(jpeg);
                runOnUiThread(() -> {
                    if (photo != null || shot != null || series.active()) return;
                    showReview(jpeg, b, it.taken, it.mark, it.text, it.number, it.who);
                    savedId = it.id;
                    savedText = it.text;
                    savedNumber = it.number;
                    savedWho = it.who;
                    showSaveState();
                });
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "edit failed", e);
                runOnUiThread(() -> toast("تعذر فتح الصورة المشفرة"));
            }
        });
    }

    private boolean isSaved() {
        return savedId != 0 && caption.getText().toString().trim().equals(savedText)
                && number.getText().toString().trim().equals(savedNumber)
                && requester.getText().toString().trim().equals(savedWho);
    }

    private void showSaveState() {
        boolean same = isSaved();
        save.setEnabled(!saving && !same);
        save.setAlpha(saving || same ? 0.6f : 1f);
        save.setText(saving ? "جارٍ الحفظ…" : same ? "تم الحفظ في الأرشيف ✓"
                : savedId != 0 ? "حفظ التعديل" : "حفظ في الأرشيف");
    }

    /** Puts the photo and its text in the encrypted archive, and stays here so it can still be shared. */
    private void saveRecord() {
        if (photo == null || saving) return;
        for (EditText f : new EditText[]{caption, number, requester}) {
            String s = f.getText().toString(), j = Words.joinDigits(s);
            if (!j.equals(s)) f.setText(j);
        }
        final String text = caption.getText().toString().trim(), digits = number.getText().toString().trim(), who = requester.getText().toString().trim();
        hideKeyboard();
        saving = true;
        showSaveState();
        final byte[] jpeg = photo;
        final String mark = photoMark;
        final long taken = photoTaken, old = savedId;
        background(() -> {
            long id = 0;
            try {
                if (old == 0) {
                    id = vault.add(jpeg, thumbnail(jpeg), text, digits, who, mark, taken);
                    vault.clearDraft();
                } else {
                    vault.updateText(old, text, digits, who);
                    id = old;
                }
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "archive save failed", e);
            }
            final long result = id;
            runOnUiThread(() -> {
                saving = false;
                if (result != 0) {
                    savedId = result;
                    savedText = text;
                    savedNumber = digits;
                    savedWho = who;
                    toast("تم الحفظ في الأرشيف المشفر");
                } else toast("تعذر الحفظ، تأكد من وجود مساحة كافية ثم حاول مرة أخرى");
                showSaveState();
            });
        });
    }

    private static byte[] thumbnail(byte[] jpeg) throws IOException {
        if (jpeg.length == 0) return new byte[0];
        Bitmap b = forScreen(jpeg);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Bitmap.createScaledBitmap(b, 240, 240, true).compress(Bitmap.CompressFormat.JPEG, 85, out);
        return out.toByteArray();
    }

    /** Decodes at about screen size. */
    static Bitmap forScreen(byte[] jpeg) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        o.inSampleSize = 1;
        while (o.outWidth / o.inSampleSize > 2000) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) throw new IOException("decode failed");
        return b;
    }

    private void restoreDraft() {
        try {
            if (!vault.hasDraft()) return;
            byte[] jpeg = vault.draftPhoto();
            JSONObject info = vault.draftInfo();
            Bitmap b = jpeg.length == 0 ? null : forScreen(jpeg);
            String text = info.getString("text"), digits = info.optString("number"), who = info.optString("who"), mark = info.optString("mark");
            long taken = info.getLong("taken");
            runOnUiThread(() -> {
                if (photo != null || shot != null) return;
                panel.setVisibility(View.GONE);
                showReview(jpeg, b, taken, mark, text, digits, who);
                toast("هذه آخر صورة لم تحفظها");
            });
        } catch (Exception | OutOfMemoryError e) {
            Log.e("ARCamera", "draft restore failed", e);
        }
    }

    private void leaveReview() {
        if (saving) return;
        boolean same = isSaved();
        if (same) { closeReview(); return; }
        hideKeyboard();
        show(new AlertDialog.Builder(this)
                .setTitle(savedId == 0 ? photo.length == 0 ? "البيانات لم تُحفظ" : "الصورة لم تُحفظ" : "التعديل لم يُحفظ")
                .setMessage(savedId == 0 ? photo.length == 0 ? "لو خرجت الآن ستُحذف هذه البيانات." : "لو خرجت الآن ستُحذف الصورة وبياناتها." : "لو خرجت الآن سيبقى النص القديم في الأرشيف.")
                .setPositiveButton("البقاء", null)
                .setNegativeButton("خروج بدون حفظ", (d, w) -> closeReview()));
    }

    private void closeReview() {
        hideKeyboard();
        review.setVisibility(View.GONE);
        boolean unsaved = savedId == 0;
        photo = null;
        savedId = 0;
        savedText = savedNumber = savedWho = "";
        reviewImage.setImageBitmap(null);
        caption.setText("");
        number.setText("");
        requester.setText("");
        if (unsaved) background(vault::clearDraft);
    }

    /** Sends the picture as a picture and the words as real text (the caption in WhatsApp). */
    void share(byte[] jpeg, String words, long taken) {
        if (jpeg.length == 0) { shareText(words.trim()); return; }
        String name = "AR_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(taken)) + ".jpg";
        hand(jpeg, name, "image/jpeg", words.trim(), false);
    }

    /** Data without a photo goes out as plain text. */
    private void shareText(String words) {
        hideKeyboard();
        if (words.isEmpty()) { toast("لا توجد بيانات للمشاركة"); return; }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words);
        try { startActivity(Intent.createChooser(send, "مشاركة البيانات")); }
        catch (ActivityNotFoundException e) { toast("لا يوجد تطبيق للمشاركة"); }
    }

    private static String mime(String format) {
        return format.equals("pdf") ? "application/pdf" : "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    }

    private static String fileName(String title, String format) {
        String s = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "-").trim();
        // Phones limit a name by its bytes, and an Arabic letter takes two.
        if (s.length() > 80) s = s.substring(0, 80);
        return (s.isEmpty() ? "AR" : s) + "." + format;
    }

    /** Sends a PDF or Word file. */
    void shareFile(byte[] file, String title, String format) { hand(file, fileName(title, format), mime(format), "", false); }

    /** Opens a PDF or Word file in whichever app on the phone reads it. */
    void openFile(byte[] file, String title, String format) { hand(file, fileName(title, format), mime(format), "", true); }

    private void hand(byte[] content, String name, String type, String text, boolean view) {
        hideKeyboard();
        background(() -> {
            try {
                // Other apps cannot read the archive, so they get a temporary copy that is cleared later.
                File dir = new File(getCacheDir(), "share");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
                File f = new File(dir, name);
                try (FileOutputStream out = new FileOutputStream(f)) { out.write(content); }
                Uri uri = FileProvider.getUriForFile(this, "com.ar.watermarkcamera.share", f);
                Intent send = view ? new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                        : new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (!text.isEmpty()) send.putExtra(Intent.EXTRA_TEXT, text);
                send.setClipData(ClipData.newRawUri(null, uri));
                runOnUiThread(() -> {
                    try { startActivity(view ? send : Intent.createChooser(send, type.startsWith("image") ? "مشاركة الصورة والنص" : "مشاركة الملف")); }
                    catch (ActivityNotFoundException e) { toast("لا يوجد تطبيق يفتح هذا الملف. استخدم المشاركة"); }
                    panel.postDelayed(() -> background(this::cleanShared), SHARED_FOR + 1000);
                });
            } catch (Exception e) {
                Log.e("ARCamera", "share failed", e);
                runOnUiThread(() -> toast("تعذر فتح قائمة المشاركة"));
            }
        });
    }

    private void cleanShared() {
        File[] files = new File(getCacheDir(), "share").listFiles();
        if (files == null) return;
        for (File f : files)
            if (System.currentTimeMillis() - f.lastModified() > SHARED_FOR) f.delete();
    }

    void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(word.getWindowToken(), 0);
        word.clearFocus();
        caption.clearFocus();
        number.clearFocus();
        requester.clearFocus();
    }

    // ---- camera ----

    private void startCamera() {
        if (cameraStarted) return;
        cameraStarted = true;
        PreviewView view = findViewById(R.id.preview);
        view.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        camera = new LifecycleCameraController(this);
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE);
        camera.setPreviewTargetSize(new CameraController.OutputSize(AspectRatio.RATIO_4_3));
        camera.setImageCaptureTargetSize(new CameraController.OutputSize(AspectRatio.RATIO_4_3));
        camera.setImageCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY);
        camera.setImageCaptureFlashMode(flashOn ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF);
        view.setController(camera);
        camera.bindToLifecycle(this);
    }

    private void flip() {
        if (camera == null || busy) return;
        CameraSelector next = camera.getCameraSelector() == CameraSelector.DEFAULT_FRONT_CAMERA
                ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
        try {
            if (camera.hasCamera(next)) camera.setCameraSelector(next);
            else toast("لا توجد كاميرا أخرى في هذا الجهاز");
        } catch (RuntimeException e) {
            toast("الكاميرا لم تجهز بعد");
        }
    }

    private void shoot() {
        if (camera == null || busy || series.busy()) return;
        setBusy(true);
        final Watermark mark = markView.mark.copy();
        final long taken = System.currentTimeMillis();
        try {
            camera.takePicture(worker, new ImageCapture.OnImageCapturedCallback() {
                @Override public void onCaptureSuccess(@NonNull ImageProxy image) {
                    runOnUiThread(() -> {
                        sound.play(MediaActionSound.SHUTTER_CLICK);
                        blink.setVisibility(View.VISIBLE);
                        blink.postDelayed(() -> blink.setVisibility(View.GONE), 90);
                    });
                    Log.i("ARCamera", "captured " + image.getWidth() + "x" + image.getHeight()
                            + " rotation " + image.getImageInfo().getRotationDegrees());
                    byte[] jpeg;
                    int degrees;
                    try {
                        ByteBuffer buf = image.getPlanes()[0].getBuffer();
                        jpeg = new byte[buf.remaining()];
                        buf.get(jpeg);
                        degrees = image.getImageInfo().getRotationDegrees();
                    } finally {
                        image.close();
                    }
                    process(jpeg, degrees, mark, taken);
                }
                @Override public void onError(@NonNull ImageCaptureException e) {
                    Log.e("ARCamera", "capture failed", e);
                    fail("تعذر التقاط الصورة، حاول مرة أخرى");
                }
            });
        } catch (RuntimeException e) {
            fail("الكاميرا لم تجهز بعد");
        }
    }

    /** Opens the adjusting screen with a screen-sized copy; the original stays untouched for saving. */
    private void process(byte[] jpeg, int degrees, Watermark mark, long taken) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            int longest = Math.max(o.outWidth, o.outHeight);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (longest / o.inSampleSize > 3000) o.inSampleSize *= 2;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            if (b == null) throw new IOException("decode failed");
            Matrix m = new Matrix();
            m.postRotate(degrees);
            Bitmap up = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            Shot s = new Shot();
            s.jpeg = jpeg;
            s.degrees = degrees;
            s.taken = taken;
            s.mark = mark;
            runOnUiThread(() -> {
                shot = s;
                crop.mark = mark;
                crop.date = Watermark.dateText(taken);
                crop.setPhoto(up);
                showZoom();
                setBusy(false);
                adjust.setVisibility(View.VISIBLE);
            });
        } catch (Exception | OutOfMemoryError e) {
            Log.e("ARCamera", "open failed", e);
            fail("تعذر فتح الصورة، حاول مرة أخرى");
        }
    }

    private void showZoom() {
        zoomBar.setProgress((int) Math.round(1000 * Math.log(crop.getZoom() / CropView.MIN)
                / Math.log(CropView.MAX / CropView.MIN)));
    }

    private void closeAdjust() {
        if (!done.isEnabled()) return;
        adjust.setVisibility(View.GONE);
        crop.setPhoto(null);
        shot = null;
    }

    private void finishAdjust() {
        final Shot s = shot;
        if (s == null || !done.isEnabled()) return;
        final float[] area = crop.getCrop();
        final boolean linked = series.active();
        done.setEnabled(false);
        done.setAlpha(0.5f);
        worker.execute(() -> {
            byte[] jpeg = null;
            Bitmap small = null;
            String file = null;
            try {
                Bitmap full = null;
                // If a very large sensor does not fit in memory, retry at half size.
                for (int sample = 1; full == null && sample <= 8; sample *= 2) {
                    try { full = stamp(s, area, sample); }
                    catch (OutOfMemoryError e) { System.gc(); }
                }
                if (full == null) throw new IOException("out of memory");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!full.compress(Bitmap.CompressFormat.JPEG, 95, out)) throw new IOException("compress failed");
                full.recycle();
                jpeg = out.toByteArray();
                small = forScreen(jpeg);
                if (linked) file = vault.addSeriesPhoto(jpeg);
                else vault.saveDraft(jpeg, s.mark.text.trim(), s.taken);
            } catch (Exception | OutOfMemoryError e) {
                Log.e("ARCamera", "finish failed", e);
            }
            final byte[] ready = jpeg;
            final Bitmap picture = small;
            final String stored = file;
            runOnUiThread(() -> {
                done.setEnabled(true);
                done.setAlpha(1f);
                if (ready == null || picture == null || linked && stored == null) {
                    toast("تعذر تجهيز الصورة، حاول مرة أخرى");
                    return;
                }
                closeAdjust();
                if (linked) series.photoReady(stored, picture, s.taken, s.mark.text.trim());
                else showReview(ready, picture, s.taken, s.mark.text.trim(), "", "", "");
            });
        });
    }

    /** Cuts the chosen square out of the original, then prints the watermark and the date on it. */
    private static Bitmap stamp(Shot s, float[] area, int sample) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeByteArray(s.jpeg, 0, s.jpeg.length, o);
        if (b == null) throw new IOException("decode failed");
        // A strong zoom leaves few pixels; keep the output large enough for crisp text.
        int side = Math.max(1080, Math.round(Math.min(b.getWidth(), b.getHeight()) * area[2]));
        Bitmap square;
        try { square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); }
        catch (OutOfMemoryError e) { b.recycle(); throw e; }
        Matrix m = new Matrix();
        CropView.place(m, b, s.degrees, area, side);
        Canvas c = new Canvas(square);
        c.drawBitmap(b, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        b.recycle();
        s.mark.draw(c, side, side);
        s.mark.drawDate(c, side, side, Watermark.dateText(s.taken));
        return square;
    }

    private void setBusy(boolean b) {
        busy = b;
        shutter.setAlpha(b ? 0.4f : 1f);
        shutter.removeCallbacks(watchdog);
        if (b) shutter.postDelayed(watchdog, 20000);
    }

    private void fail(String message) { runOnUiThread(() -> { setBusy(false); toast(message); }); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
