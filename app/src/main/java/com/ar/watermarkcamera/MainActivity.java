package com.ar.watermarkcamera;

import android.Manifest;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaActionSound;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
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
import androidx.camera.core.AspectRatio;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.view.CameraController;
import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends ComponentActivity {
    private static final String FOLDER = "A-R Camera";
    private static final int[] COLORS = {0xFFFFFFFF, 0xFF000000, 0xFFFFEB3B, 0xFFFF9800, 0xFFF44336,
            0xFFFF4FA3, 0xFF9C27B0, 0xFF2196F3, 0xFF00E5FF, 0xFF4CAF50};
    private static final String[] COLOR_NAMES = {"أبيض", "أسود", "أصفر", "برتقالي", "أحمر",
            "وردي", "بنفسجي", "أزرق", "سماوي", "أخضر"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MediaActionSound sound = new MediaActionSound();
    private SharedPreferences prefs;
    private LifecycleCameraController camera;
    private boolean cameraStarted, askedOnce, flashOn, busy;
    private Uri lastPhoto;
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
    private ImageView thumb, reviewImage;
    private LinearLayout colors;
    private View review;
    private TextView reviewDate;
    private EditText caption;
    private CheckBox withDate;

    private final ActivityResultLauncher<String[]> askPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                askedOnce = true;
                refreshPermission();
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("mark", MODE_PRIVATE);

        markView = findViewById(R.id.mark);
        chip = findViewById(R.id.chip);
        word = findViewById(R.id.word);
        panel = findViewById(R.id.panelBack);
        noPermission = findViewById(R.id.noPermission);
        shutter = findViewById(R.id.shutter);
        blink = findViewById(R.id.blink);
        flash = findViewById(R.id.flash);
        thumb = findViewById(R.id.thumb);
        colors = findViewById(R.id.colors);
        review = findViewById(R.id.review);
        reviewImage = findViewById(R.id.reviewImage);
        reviewDate = findViewById(R.id.reviewDate);
        caption = findViewById(R.id.caption);
        withDate = findViewById(R.id.withDate);

        markView.mark.text = prefs.getString("text", "");
        markView.mark.size = prefs.getInt("size", 25);
        markView.mark.alpha = prefs.getInt("alpha", 35);
        markView.mark.color = prefs.getInt("color", 0xFFFFFFFF);
        chip.setText(markView.mark.text);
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
        thumb.setOnClickListener(v -> {
            if (lastPhoto == null) toast("لم تلتقط صورة بعد");
            else review.setVisibility(View.VISIBLE);
        });
        reviewImage.setOnClickListener(v -> openLast());
        findViewById(R.id.share).setOnClickListener(v -> share());
        findViewById(R.id.again).setOnClickListener(v -> closeReview());
        withDate.setChecked(prefs.getBoolean("withDate", true));
        withDate.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean("withDate", on).apply());
        findViewById(R.id.grant).setOnClickListener(v -> {
            if (askedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            else ask();
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (review.getVisibility() == View.VISIBLE) closeReview();
                else if (panel.getVisibility() == View.VISIBLE && !prefs.getString("text", "").isEmpty()
                        && !markView.mark.text.trim().isEmpty()) closePanel();
                else finish();
            }
        });

        // The word is asked for on every launch, with the last one ready to reuse.
        if (state != null && !state.getBoolean("panel", true)) panel.setVisibility(View.GONE);
        if (!granted()) ask();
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

    private boolean granted() {
        return has(Manifest.permission.CAMERA)
                && (Build.VERSION.SDK_INT > 28 || has(Manifest.permission.WRITE_EXTERNAL_STORAGE));
    }

    private void ask() {
        askPermission.launch(Build.VERSION.SDK_INT > 28
                ? new String[]{Manifest.permission.CAMERA}
                : new String[]{Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE});
    }

    private void refreshPermission() {
        boolean ok = granted();
        noPermission.setVisibility(!ok && askedOnce ? View.VISIBLE : View.GONE);
        if (askedOnce && !ok) noPermission.bringToFront();
        if (ok) startCamera();
    }

    // ---- watermark panel ----

    private void openPanel() {
        word.setText(markView.mark.text);
        panel.setVisibility(View.VISIBLE);
    }

    private void closePanel() {
        String t = word.getText().toString().trim();
        if (t.isEmpty()) {
            word.setError("اكتب الكلمة أولاً");
            word.requestFocus();
            return;
        }
        markView.mark.text = t;
        markView.invalidate();
        chip.setText(t);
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

    private void showReview(Bitmap picture, long taken) {
        reviewImage.setImageBitmap(picture);
        reviewDate.setText("تاريخ التصوير: " + new SimpleDateFormat("EEEE d/M/yyyy - h:mm a",
                Locale.forLanguageTag("ar-EG-u-nu-latn")).format(new Date(taken)));
        caption.setText("");
        review.setVisibility(View.VISIBLE);
    }

    private void closeReview() {
        hideKeyboard();
        review.setVisibility(View.GONE);
    }

    /** Sends the picture as a picture and the words as real text (the caption in WhatsApp). */
    private void share() {
        if (lastPhoto == null) return;
        hideKeyboard();
        String text = caption.getText().toString().trim();
        if (withDate.isChecked()) text = (text.isEmpty() ? "" : text + "\n") + reviewDate.getText();
        Intent send = new Intent(Intent.ACTION_SEND).setType("image/jpeg")
                .putExtra(Intent.EXTRA_STREAM, lastPhoto)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!text.isEmpty()) send.putExtra(Intent.EXTRA_TEXT, text);
        send.setClipData(ClipData.newRawUri(null, lastPhoto));
        try {
            startActivity(Intent.createChooser(send, "مشاركة الصورة والنص"));
        } catch (RuntimeException e) {
            toast("تعذر فتح قائمة المشاركة");
        }
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(word.getWindowToken(), 0);
        word.clearFocus();
        caption.clearFocus();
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
        if (camera == null || busy) return;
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

    private void process(byte[] jpeg, int degrees, Watermark mark, long taken) {
        try {
            Bitmap done = null;
            // If a very large sensor does not fit in memory, retry at half size.
            for (int sample = 1; done == null && sample <= 4; sample *= 2) {
                try { done = stamp(jpeg, degrees, mark, sample); }
                catch (OutOfMemoryError e) { System.gc(); }
            }
            if (done == null) throw new IOException("decode failed");
            Uri uri = save(done, taken);
            float k = Math.min(1f, 1080f / Math.min(done.getWidth(), done.getHeight()));
            Bitmap small = Bitmap.createScaledBitmap(done, Math.round(done.getWidth() * k),
                    Math.round(done.getHeight() * k), true);
            if (small != done) done.recycle();
            runOnUiThread(() -> {
                lastPhoto = uri;
                thumb.setImageBitmap(small);
                thumb.setClipToOutline(true);
                setBusy(false);
                showReview(small, taken);
                toast("تم حفظ الصورة في المعرض");
            });
        } catch (Exception e) {
            Log.e("ARCamera", "save failed", e);
            fail("تعذر حفظ الصورة، تأكد من وجود مساحة كافية");
        }
    }

    private static Bitmap stamp(byte[] jpeg, int degrees, Watermark mark, int sample) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) throw new IOException("decode failed");
        if (degrees % 360 != 0) {
            boolean side = degrees % 180 != 0;
            int w = side ? b.getHeight() : b.getWidth(), h = side ? b.getWidth() : b.getHeight();
            Bitmap up;
            try { up = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); }
            catch (OutOfMemoryError e) { b.recycle(); throw e; }
            Matrix m = new Matrix();
            m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
            m.postRotate(degrees);
            m.postTranslate(w / 2f, h / 2f);
            new Canvas(up).drawBitmap(b, m, new Paint(Paint.FILTER_BITMAP_FLAG));
            b.recycle();
            b = up;
        }
        mark.draw(new Canvas(b), b.getWidth(), b.getHeight());
        return b;
    }

    private Uri save(Bitmap b, long now) throws IOException {
        String name = "AR_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date(now)) + ".jpg";
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.Images.Media.DATE_TAKEN, now);
        if (Build.VERSION.SDK_INT >= 29) {
            v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/" + FOLDER);
            v.put(MediaStore.Images.Media.IS_PENDING, 1);
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), FOLDER);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
            v.put(MediaStore.Images.Media.DATA, new File(dir, name).getAbsolutePath());
        }
        Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("no entry");
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null || !b.compress(Bitmap.CompressFormat.JPEG, 95, out)) throw new IOException("write failed");
        } catch (IOException | RuntimeException e) {
            getContentResolver().delete(uri, null, null);
            throw e;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues ready = new ContentValues();
            ready.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(uri, ready, null, null);
        }
        return uri;
    }

    private void openLast() {
        if (lastPhoto == null) { toast("لم تلتقط صورة بعد"); return; }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(lastPhoto, "image/jpeg")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) {
            toast("افتح الصورة من معرض الصور");
        }
    }

    private void setBusy(boolean b) {
        busy = b;
        shutter.setAlpha(b ? 0.4f : 1f);
        shutter.removeCallbacks(watchdog);
        if (b) shutter.postDelayed(watchdog, 20000);
    }

    private void fail(String message) { runOnUiThread(() -> { setBusy(false); toast(message); }); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
