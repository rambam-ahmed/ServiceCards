package com.ar.player;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.Rational;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import java.util.Collections;
import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONObject;

@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends Activity {
    /** Set by MainActivity; a channel list can be too large for an Intent. */
    static JSONObject request;
    /** The open player, so starting another video closes one still playing in the small window. */
    private static PlayerActivity current;
    private static final String TOGGLE = "com.ar.player.TOGGLE";
    private static final int[] MODES = {AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM};
    private static final String[] MODE_NAMES = {"الحجم الأصلي", "ملء الشاشة", "تكبير"};
    private static final int MAX_RETRIES = 6;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private PlayerView view;
    private LinearLayout bar, errorBox;
    private LevelBar volumeBar, brightBar;
    private AudioManager audio;
    /** Brightness chosen for the player only; kept until the app closes. Below zero means follow the phone. */
    private static float brightness = -1;
    private final BroadcastReceiver volumeChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showVolume(); }
    };
    private TextView title, errorText;
    private JSONArray items;
    private int index, mode, retries;
    private boolean live, useAlt, wasPip, resumed, receiving;
    private long resumeAt;

    private final Runnable saver = new Runnable() {
        @Override public void run() { savePosition(); handler.postDelayed(this, 10000); }
    };
    private final BroadcastReceiver toggle = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (player == null) return;
            if (player.getPlayWhenReady()) player.pause();
            else { if (live) player.seekToDefaultPosition(); player.play(); }
        }
    };
    private final Runnable retry = () -> { if (player != null) { player.seekToDefaultPosition(); load(); } };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        JSONObject r = request;
        if (r == null || r.optJSONArray("items") == null) { finish(); return; }
        if (current != null && current != this) current.finish();
        current = this;
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(toggle, new IntentFilter(TOGGLE), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(toggle, new IntentFilter(TOGGLE), getPackageName() + ".INTERNAL", null);
        IntentFilter vf = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(volumeChanged, vf, Context.RECEIVER_EXPORTED);
        else registerReceiver(volumeChanged, vf);
        receiving = true;
        items = r.optJSONArray("items");
        index = r.optInt("index");
        live = r.optBoolean("live");
        resumeAt = r.optLong("start", 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        view = new PlayerView(this);
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        view.setShowNextButton(false);
        view.setShowPreviousButton(false);
        view.setShowRewindButton(!live);
        view.setShowFastForwardButton(!live);
        view.setShowSubtitleButton(true);
        view.setControllerShowTimeoutMs(4000);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));

        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bar.setPadding(dp(16), dp(8), dp(16), dp(24));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xB0000000, 0}));
        button(R.drawable.ic_back, "رجوع", v -> finish());
        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (items.length() > 1) {
            button(R.drawable.ic_prev, "السابق", v -> move(-1));
            button(R.drawable.ic_next, "التالي", v -> move(1));
        }
        button(R.drawable.ic_fit, "حجم الصورة", v -> {
            mode = (mode + 1) % MODES.length;
            view.setResizeMode(MODES[mode]);
            Toast.makeText(this, MODE_NAMES[mode], Toast.LENGTH_SHORT).show();
        });
        if (hasPip())
            button(R.drawable.ic_pip, "نافذة عائمة", v -> pip());
        button(R.drawable.ic_ext, "مشغل خارجي", v -> { if (player != null) player.pause(); MainActivity.openExternal(this, url()); });
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        addLevelBars(root);

        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorBox.setPadding(dp(24), dp(20), dp(24), dp(20));
        errorBox.setBackgroundColor(0xE6161D21);
        errorText = new TextView(this);
        errorText.setTextColor(Color.WHITE);
        errorText.setTextSize(16);
        errorText.setGravity(Gravity.CENTER);
        errorBox.addView(errorText);
        TextView again = new TextView(this);
        again.setText("إعادة المحاولة");
        again.setTextColor(0xFF1B1300);
        again.setTextSize(16);
        again.setFocusable(true);
        again.setPadding(dp(24), dp(12), dp(24), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFB52E);
        g.setCornerRadius(dp(10));
        again.setBackground(g);
        again.setOnClickListener(v -> { retries = 0; useAlt = false; load(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(16);
        errorBox.addView(again, lp);
        errorBox.setVisibility(View.GONE);
        root.addView(errorBox, new FrameLayout.LayoutParams(dp(420), -2, Gravity.CENTER));

        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) vis -> showBars(isPip() ? View.GONE : vis));
        setContentView(root);
        immersive();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void button(int icon, String label, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(label);
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        b.setBackgroundResource(tv.resourceId);
        b.setOnClickListener(l);
        bar.addView(b, new LinearLayout.LayoutParams(dp(52), dp(52)));
    }

    /** Brightness on the left, volume on the right; both appear and hide with the other controls. */
    private void addLevelBars(FrameLayout root) {
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        brightBar = new LevelBar(this, R.drawable.ic_bright, "السطوع", new LevelBar.Listener() {
            @Override public void onLevel(float v) { brightness = Math.max(0.01f, v); applyBrightness(brightness); }
            @Override public void onTouching(boolean t) { holdControls(t); }
        });
        volumeBar = new LevelBar(this, R.drawable.ic_volume, "الصوت", new LevelBar.Listener() {
            @Override public void onLevel(float v) {
                try {
                    int n = Math.round(v * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    if (n != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) audio.setStreamVolume(AudioManager.STREAM_MUSIC, n, 0);
                } catch (SecurityException e) { Log.w("ARPlayer", "volume refused"); }
            }
            @Override public void onTouching(boolean t) { holdControls(t); if (!t) showVolume(); }
        });
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        int h = Math.max(dp(130), Math.min(dp(230), Math.min(m.widthPixels, m.heightPixels) - dp(180)));
        for (LevelBar b : new LevelBar[]{brightBar, volumeBar}) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(52), h,
                    Gravity.CENTER_VERTICAL | (b == brightBar ? Gravity.LEFT : Gravity.RIGHT));
            lp.leftMargin = lp.rightMargin = dp(40);
            root.addView(b, lp);
            b.setVisibility(View.GONE);
        }
        applyBrightness(brightness);
    }

    private void showBars(int vis) {
        bar.setVisibility(vis);
        if (vis == View.VISIBLE) { showVolume(); showBrightness(); }
        brightBar.setVisibility(vis);
        volumeBar.setVisibility(vis);
        if (BuildConfig.DEBUG) volumeBar.post(() -> {
            int[] a = new int[2], b = new int[2];
            brightBar.getLocationOnScreen(a); volumeBar.getLocationOnScreen(b);
            Log.i("ARPlayer", "bars " + (vis == View.VISIBLE) + " " + a[0] + " " + b[0] + " " + b[1] + " " + volumeBar.getWidth() + " " + volumeBar.getHeight());
        });
    }

    /** Controls must not fade away under the finger. */
    private void holdControls(boolean hold) {
        view.setControllerShowTimeoutMs(hold ? 0 : 4000);
        view.showController();
    }

    private void showVolume() {
        if (volumeBar != null && !volumeBar.touching)
            volumeBar.setLevel(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    }

    private void showBrightness() {
        if (brightBar.touching) return;
        brightBar.setLevel(brightness >= 0 ? brightness : Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f);
    }

    private void applyBrightness(float v) {
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.screenBrightness = v;
        getWindow().setAttributes(p);
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }

    private JSONObject item() { return items.optJSONObject(index); }

    private String url() {
        JSONObject o = item();
        String alt = o.optString("alt");
        return useAlt && !alt.isEmpty() ? alt : o.optString("url");
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (items == null || player != null) return;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(MainActivity.ua())
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000);
        player = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, http)))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10000)
                .setSeekForwardIncrementMs(10000)
                .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int s) {
                if (s == Player.STATE_READY) {
                    retries = 0;
                    Log.i("ARPlayer", "ready " + title.getText());
                }
                if (s == Player.STATE_ENDED) {
                    if (live) scheduleRetry(null);
                    else { savePosition(); if (index + 1 < items.length()) move(1); else finish(); }
                }
            }
            @Override public void onPlayWhenReadyChanged(boolean p, int why) { updatePip(); }
            @Override public void onVideoSizeChanged(VideoSize v) { updatePip(); }
            @Override
            public void onPlayerError(PlaybackException e) {
                Log.w("ARPlayer", "error " + e.getErrorCodeName());
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition();
                    player.prepare();
                } else scheduleRetry(e);
            }
        });
        view.setPlayer(player);
        load();
        handler.postDelayed(saver, 10000);
    }

    private void load() {
        handler.removeCallbacks(retry);
        errorBox.setVisibility(View.GONE);
        title.setText(item().optString("title"));
        player.setMediaItem(MediaItem.fromUri(Uri.parse(url())), live ? C.TIME_UNSET : resumeAt);
        player.prepare();
        player.play();
    }

    /** Tries the other stream format first, then reconnects a few times before asking the viewer. */
    private void scheduleRetry(PlaybackException e) {
        if (!live && player.getCurrentPosition() > 0) resumeAt = player.getCurrentPosition();
        boolean fatal = e != null && (e.errorCode / 1000 == 4 || refused(e));
        boolean hasAlt = !item().optString("alt").isEmpty();
        if (retries < MAX_RETRIES && (hasAlt ? (!fatal || retries < 2) : !fatal)) {
            retries++;
            if (hasAlt && e != null) useAlt = !useAlt;
            handler.removeCallbacks(retry);
            handler.postDelayed(retry, retries < 2 ? 200 : 2000);
            return;
        }
        errorText.setText(explain(e));
        errorBox.setVisibility(View.VISIBLE);
    }

    private static int httpCode(PlaybackException e) {
        Throwable c = e == null ? null : e.getCause();
        return c instanceof HttpDataSource.InvalidResponseCodeException ? ((HttpDataSource.InvalidResponseCodeException) c).responseCode : 0;
    }

    private static boolean refused(PlaybackException e) { int c = httpCode(e); return c >= 400 && c < 500; }

    private static String explain(PlaybackException e) {
        int c = httpCode(e);
        if (c == 401 || c == 403) return "السيرفر رفض التشغيل. قد يكون الاشتراك منتهيًا أو مفتوحًا على جهاز آخر.";
        if (c == 404) return "هذه القناة أو الفيديو غير متاح حاليًا على السيرفر.";
        if (c > 0) return "السيرفر رد بخطأ رقم " + c + ". جرّب مرة أخرى بعد قليل.";
        if (e != null && e.errorCode / 1000 == 4) return "هاتفك لا يدعم ترميز هذا الفيديو. جرّب زر المشغل الخارجي في الأعلى.";
        if (e != null && e.errorCode / 1000 == 3) return "صيغة البث غير مدعومة أو البث متوقف. جرّب زر المشغل الخارجي في الأعلى.";
        return "انقطع البث. تأكد من الإنترنت ثم أعد المحاولة.";
    }

    private void move(int step) {
        savePosition();
        index = (index + step + items.length()) % items.length();
        retries = 0;
        useAlt = false;
        resumeAt = 0;
        load();
    }

    private void savePosition() {
        if (live || player == null) return;
        String key = item().optString("key");
        long d = player.getDuration(), p = player.getCurrentPosition();
        if (key.isEmpty() || d <= 0 || p < 5000) return;
        try {
            SharedPreferences sp = getSharedPreferences("pos", MODE_PRIVATE);
            JSONObject all = new JSONObject(sp.getString("all", "{}"));
            all.remove(key);
            while (all.length() >= 500) { Iterator<String> it = all.keys(); it.next(); it.remove(); }
            all.put(key, new JSONArray().put(p).put(d));
            sp.edit().putString("all", all.toString()).apply();
        } catch (Exception e) { Log.w("ARPlayer", "position not saved"); }
    }

    private boolean isPip() { return isInPictureInPictureMode(); }

    private boolean hasPip() { return getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE); }

    private boolean playing() { return player != null && player.getPlayWhenReady() && errorBox.getVisibility() != View.VISIBLE; }

    private PictureInPictureParams pipParams() {
        VideoSize v = player == null ? VideoSize.UNKNOWN : player.getVideoSize();
        float f = v.height > 0 ? v.width * v.pixelWidthHeightRatio / v.height : 16f / 9;
        f = Math.max(0.45f, Math.min(2.35f, f));
        boolean on = playing();
        String label = on ? "إيقاف مؤقت" : "تشغيل";
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, new Intent(TOGGLE).setPackage(getPackageName()),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        RemoteAction act = new RemoteAction(Icon.createWithResource(this, on ? R.drawable.ic_pause : R.drawable.ic_play), label, label, pi);
        PictureInPictureParams.Builder p = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(Math.round(f * 1000), 1000))
                .setActions(Collections.singletonList(act));
        if (Build.VERSION.SDK_INT >= 31) p.setAutoEnterEnabled(on).setSeamlessResizeEnabled(true);
        return p.build();
    }

    /** Keeps the system ready to shrink the video by itself when the viewer goes to another app. */
    private void updatePip() {
        if (!hasPip() || isFinishing()) return;
        try { setPictureInPictureParams(pipParams()); } catch (Exception e) { Log.w("ARPlayer", "pip params refused"); }
    }

    private void pip() {
        try {
            enterPictureInPictureMode(pipParams());
        } catch (Exception e) { Toast.makeText(this, "النافذة العائمة غير متاحة", Toast.LENGTH_SHORT).show(); }
    }

    /** Android 8 to 11 have no automatic mode, so the small window is opened here. */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT < 31 && hasPip() && playing() && !isFinishing()) pip();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean on, Configuration c) {
        super.onPictureInPictureModeChanged(on, c);
        Log.i("ARPlayer", "pip " + on);
        if (on) wasPip = true;
        else handler.postDelayed(() -> { if (resumed) wasPip = false; }, 700);
        view.setUseController(!on);
        showBars(View.GONE);
        applyBrightness(on ? -1 : brightness);
    }

    @Override protected void onResume() { super.onResume(); resumed = true; if (!isPip()) wasPip = false; }

    @Override protected void onPause() { super.onPause(); resumed = false; savePosition(); }

    @Override
    protected void onDestroy() {
        if (receiving) { unregisterReceiver(toggle); unregisterReceiver(volumeChanged); }
        if (current == this) current = null;
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && items != null && items.length() > 1) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_MEDIA_NEXT) { move(1); return true; }
            if (k == KeyEvent.KEYCODE_CHANNEL_DOWN || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { move(-1); return true; }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacksAndMessages(null);
        if (player != null) {
            savePosition();
            if (!live && player.getCurrentPosition() > 0) resumeAt = player.getCurrentPosition();
            view.setPlayer(null);
            player.release();
            player = null;
        }
        if (wasPip && !isPip()) finish();
    }
}
