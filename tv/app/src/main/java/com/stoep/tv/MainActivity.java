package com.stoep.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.net.Uri;
import android.view.Gravity;
import android.view.TextureView;
import android.view.ViewOutlineProvider;
import android.graphics.Outline;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The camera wall: one tile per camera, refreshed snapshots, OK opens live view. */
public class MainActivity extends Activity {
    private static final int REQ_PAIR = 1;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final List<Tile> tiles = new ArrayList<>();
    private Api api;
    private GridLayout grid;
    private LinearLayout column;
    private TextView status;
    private Button repair;
    private boolean resumed;

    private static final class Tile {
        String id, name;
        boolean battery;
        int refreshMs;
        int widthPx;
        ImageView image;
        TextView label, age;
        long lastShot;
        long takenAt;
        boolean loading;
        Bitmap bitmap;
        // Live tile (plugged-in cameras only)
        boolean powered, liveTile, liveShowing;
        int batteryLevel = -1;
        int failures;
        TextureView video;
        ExoPlayer player;
        TextView badge;
    }

    private static final int MAX_TILE_FAILURES = 3;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        api = new Api(this);
        int safeH = getResources().getDimensionPixelSize(R.dimen.safe_h);
        int safeV = getResources().getDimensionPixelSize(R.dimen.safe_v);
        int halfGap = getResources().getDimensionPixelSize(R.dimen.tile_gap) / 2;

        FrameLayout root = new FrameLayout(this);
        root.setPadding(safeH, safeV, safeH, safeV);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        // One centred column: the header lines up with the grid's outer tile edges.
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER_HORIZONTAL));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(halfGap, 0, halfGap, 0);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_mark_inline);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));

        // Title and camera count share a baseline.
        LinearLayout titles = new LinearLayout(this);
        titles.setBaselineAligned(true);
        TextView title = Ui.text(this, "Stoep", 26, R.color.chalk);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        titles.addView(title);
        status = Ui.text(this, "", 15, R.color.muted);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.leftMargin = Ui.dp(this, 12);
        titles.addView(status, sp);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = Ui.dp(this, 12);
        header.addView(titles, tp);

        repair = Ui.button(this, api.isDemo() ? "Pair a helper" : "Pair again");
        repair.setTextSize(15);
        repair.setMinWidth(0);
        repair.setMinimumWidth(0);
        repair.setMinHeight(0);
        repair.setMinimumHeight(0);
        repair.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        // The old key stays until a new pairing succeeds, so a stray OK press does not unpair the TV.
        repair.setOnClickListener(v -> startActivityForResult(new Intent(this, PairActivity.class), REQ_PAIR));
        header.addView(repair, new LinearLayout.LayoutParams(-2, Ui.dp(this, 40)));
        column.addView(header, new LinearLayout.LayoutParams(-1, getResources().getDimensionPixelSize(R.dimen.header_h)));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setPadding(0, Ui.dp(this, 12), 0, 0);
        grid = new GridLayout(this);
        grid.setUseDefaultMargins(false);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (!api.isPaired()) startActivityForResult(new Intent(this, PairActivity.class), REQ_PAIR);
        else loadCameras();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        if (req != REQ_PAIR) return;
        if (api.isPaired()) {
            main.removeCallbacksAndMessages(null);
            repair.setText(api.isDemo() ? "Pair a helper" : "Pair again");
            loadCameras();
        }
        else finish();
    }

    private void loadCameras() {
        if (api.isDemo()) {
            build(Demo.cameras());
            return;
        }
        status.setText("Looking for your cameras…");
        io.execute(() -> {
            String err = null;
            JSONArray cams = null;
            try {
                Api.Response r = api.get("/api/cameras");
                if (r.status == 200) cams = new JSONObject(r.text()).getJSONArray("cameras");
                else err = new JSONObject(r.text()).optString("error", "Helper error " + r.status);
                if (r.status == 401) err = "This TV is no longer paired. Choose Pair again.";
            } catch (Exception e) {
                err = "Can't reach the helper at " + api.base() + ". Is it running?";
            }
            JSONArray fCams = cams;
            String fErr = err;
            main.post(() -> {
                if (fErr != null) {
                    status.setText(fErr);
                    main.postDelayed(this::loadCameras, 15000);
                } else build(fCams);
            });
        });
    }

    /** What decides the grid's shape: rebuild only when this changes (a camera plugged in, added, removed). */
    private static String signature(JSONArray cams) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cams.length(); i++) {
            JSONObject c = cams.optJSONObject(i);
            b.append(c.optString("id")).append(c.optBoolean("liveTile")).append(c.optBoolean("powered"))
                    .append(c.optBoolean("offline")).append(';');
        }
        return b.toString();
    }

    private String builtSignature = "";
    private final Runnable recheck = this::loadCameras;

    private void build(JSONArray cams) {
        main.removeCallbacks(recheck);
        main.postDelayed(recheck, 5 * 60 * 1000); // notice a camera being plugged in or unplugged
        String sig = signature(cams);
        if (sig.equals(builtSignature) && !tiles.isEmpty()) return;
        builtSignature = sig;
        stopTilePlayers();
        grid.removeAllViews();
        tiles.clear();
        int n = cams.length();
        if (api.isDemo()) status.setText(n + " sample cameras · photos only");
        else status.setText(n == 0 ? "No cameras on this Ring account." : n + (n == 1 ? " camera" : " cameras"));
        int cols = n <= 1 ? 1 : n <= 4 ? 2 : 3;
        grid.setColumnCount(cols);
        // Sizes: the safe area, a 48dp header, then 16:9 tiles with a 24dp gap, at most two rows on screen.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int safeH = getResources().getDimensionPixelSize(R.dimen.safe_h);
        int safeV = getResources().getDimensionPixelSize(R.dimen.safe_v);
        int gap = getResources().getDimensionPixelSize(R.dimen.tile_gap);
        int availW = dm.widthPixels - 2 * safeH;
        int availH = dm.heightPixels - 2 * safeV - getResources().getDimensionPixelSize(R.dimen.header_h) - Ui.dp(this, 12);
        int rows = Math.max(1, (n + cols - 1) / cols);
        int visibleRows = Math.min(rows, 2);
        int w = availW / cols - gap;
        int h = w * 9 / 16;
        int maxH = availH / visibleRows - gap;
        if (h > maxH) {
            h = maxH;
            w = h * 16 / 9;
        }
        // The column (header + grid) is exactly as wide as the tiles, centred.
        ViewGroup.LayoutParams clp = column.getLayoutParams();
        clp.width = cols * (w + gap);
        column.setLayoutParams(clp);
        for (int i = 0; i < n; i++) {
            JSONObject c = cams.optJSONObject(i);
            Tile t = new Tile();
            t.id = c.optString("id");
            t.name = c.optString("name");
            t.battery = c.optBoolean("battery");
            t.powered = c.optBoolean("powered", !t.battery);
            t.liveTile = c.optBoolean("liveTile", false);
            t.batteryLevel = c.isNull("batteryLevel") ? -1 : c.optInt("batteryLevel", -1);
            t.refreshMs = Math.max(5, c.optInt("refreshSeconds", 10)) * 1000;
            t.widthPx = w;
            grid.addView(tileView(t, c.optBoolean("offline")), tileParams(w, h, gap));
            tiles.add(t);
        }
        if (!tiles.isEmpty()) ((View) tiles.get(0).image.getParent()).requestFocus();
        tick();
        startTilePlayers();
    }

    private View tileView(Tile t, boolean offline) {
        final int radius = getResources().getDimensionPixelSize(R.dimen.tile_radius);
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(getColor(R.color.navy_light));
        f.setForeground(getDrawable(R.drawable.tile_ring));
        f.setFocusable(true);
        // Clip the picture, video and label to the rounded card (and give it a shadow outline).
        f.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        f.setClipToOutline(true);

        t.image = new ImageView(this);
        // Until the first snapshot arrives: the halo, small and centred.
        t.image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        // Above the label area: the halo at about 56dp.
        t.image.setPadding(0, Ui.dp(this, 36), 0, Ui.dp(this, 88));
        t.image.setImageResource(R.drawable.ic_mark_inline);
        t.image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(t.image, new FrameLayout.LayoutParams(-1, -1));
        if (t.liveTile) {
            // Live video sits over the snapshot and only shows once its first frame is drawn.
            t.video = new TextureView(this);
            t.video.setAlpha(0f);
            f.addView(t.video, new FrameLayout.LayoutParams(-1, -1));
        }

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundResource(R.drawable.label_scrim);
        int bp = Ui.dp(this, 14);
        bar.setPadding(bp, Ui.dp(this, 24), bp, Ui.dp(this, 12));
        t.label = Ui.text(this, t.name, 18, R.color.chalk);
        t.label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        t.label.setSingleLine(true);
        t.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.age = Ui.text(this, offline ? "Offline" : powerText(t) + (t.liveTile ? "" : " · waiting for a snapshot"), 13, R.color.muted);
        t.age.setSingleLine(true);
        t.age.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(t.label);
        bar.addView(t.age);
        f.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        t.badge = Ui.text(this, "LIVE", 11, R.color.navy);
        t.badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.badge.setLetterSpacing(0.08f);
        t.badge.setBackgroundResource(R.drawable.badge_bg);
        t.badge.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        t.badge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        blp.setMargins(Ui.dp(this, 12), Ui.dp(this, 12), 0, 0);
        f.addView(t.badge, blp);

        f.setOnFocusChangeListener((v, has) -> v.animate()
                .scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f)
                .translationZ(has ? Ui.dp(this, 8) : 0)
                .setDuration(150).start());
        f.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)
                .putExtra("id", t.id).putExtra("name", t.name)));
        f.setContentDescription(t.name);
        return f;
    }

    private GridLayout.LayoutParams tileParams(int w, int h, int gap) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = w;
        lp.height = h;
        lp.setMargins(gap / 2, gap / 2, gap / 2, gap / 2);
        return lp;
    }

    // ---- snapshot refresh loop: one pass a second, each tile on its own interval ----
    private final Runnable ticker = this::tick;

    private void tick() {
        main.removeCallbacks(ticker);
        if (!resumed) return;
        long now = SystemClock.elapsedRealtime();
        for (Tile t : tiles) {
            if (t.liveShowing) continue;
            if (!t.loading && now - t.lastShot >= t.refreshMs) fetch(t);
            if (t.takenAt > 0 && t.bitmap != null) {
                long s = (now - t.takenAt) / 1000;
                String age = s < 5 ? "just now" : s < 120 ? s + "s ago" : (s / 60) + " min ago";
                t.age.setText(powerText(t) + " · " + age);
            }
        }
        main.postDelayed(ticker, 1000);
    }

    private void fetch(Tile t) {
        t.loading = true;
        // Before the first layout the view has no width yet: use the tile's planned width.
        int targetW = t.image.getWidth() > 0 ? t.image.getWidth() : t.widthPx;
        io.execute(() -> {
            Bitmap bmp = null;
            long taken = 0;
            try {
                if (Demo.index(t.id) >= 0) {
                    bmp = decodeResource(Demo.photo(t.id), targetW);
                    taken = SystemClock.elapsedRealtime() - Demo.ageSeconds(t.id) * 1000L;
                } else {
                    Api.Response r = api.get("/api/cameras/" + t.id + "/snapshot");
                    if (r.status == 200 && r.body.length > 0) {
                        bmp = decode(r.body, targetW);
                        taken = SystemClock.elapsedRealtime() - r.snapshotAge * 1000L;
                    }
                }
            } catch (Exception ignored) {
            }
            Bitmap fBmp = bmp;
            long fTaken = taken;
            main.post(() -> {
                t.loading = false;
                t.lastShot = SystemClock.elapsedRealtime();
                if (fBmp != null) {
                    t.takenAt = fTaken;
                    t.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    t.image.setPadding(0, 0, 0, 0);
                    t.image.setImageBitmap(fBmp);
                    if (t.bitmap != null) t.bitmap.recycle();
                    t.bitmap = fBmp;
                }
            });
        });
    }

    private static Bitmap decode(byte[] data, int targetW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= targetW) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, d);
    }

    private Bitmap decodeResource(int res, int targetW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(getResources(), res, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= targetW) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeResource(getResources(), res, d);
    }

    private static String powerText(Tile t) {
        if (!t.battery) return "Wired";
        if (t.powered) return "Plugged in";
        return t.batteryLevel >= 0 ? "On battery · " + t.batteryLevel + "%" : "On battery";
    }

    // ---- live tiles ----
    private void startTilePlayers() {
        if (!resumed) return;
        for (Tile t : tiles) if (t.liveTile && t.player == null && t.failures < MAX_TILE_FAILURES) startTilePlayer(t);
    }

    private void startTilePlayer(Tile t) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(30000)
                .setDefaultRequestProperties(Collections.singletonMap("Authorization", "Bearer " + api.key()));
        DefaultLoadControl load = new DefaultLoadControl.Builder().setBufferDurationsMs(1500, 6000, 1000, 1000).build();
        ExoPlayer p = new ExoPlayer.Builder(this).setLoadControl(load).build();
        t.player = p;
        p.setVolume(0f);
        p.setVideoTextureView(t.video);
        MediaItem item = new MediaItem.Builder()
                .setUri(Uri.parse(api.base() + "/api/cameras/" + Uri.encode(t.id) + "/live/tile.m3u8"))
                .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(3000).build())
                .build();
        p.setMediaSource(new HlsMediaSource.Factory(http).createMediaSource(item));
        p.addListener(new Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                t.failures = 0;
                t.liveShowing = true;
                t.video.animate().alpha(1f).setDuration(400).start();
                t.age.setText(powerText(t));
                t.badge.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPlayerError(PlaybackException e) {
                stopTilePlayer(t);
                t.failures++;
                // Back to snapshots; try live again in a few seconds (or give up after a few failures).
                if (t.failures < MAX_TILE_FAILURES) main.postDelayed(() -> {
                    if (resumed && t.player == null) startTilePlayer(t);
                }, 5000);
            }
        });
        p.setPlayWhenReady(true);
        p.prepare();
    }

    private void stopTilePlayer(Tile t) {
        if (t.player != null) {
            t.player.release();
            t.player = null;
        }
        if (t.liveShowing) {
            t.liveShowing = false;
            t.video.setAlpha(0f);
            t.badge.setVisibility(View.GONE);
            t.lastShot = 0; // fetch a fresh snapshot now
        }
    }

    private void stopTilePlayers() {
        for (Tile t : tiles) stopTilePlayer(t);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        for (Tile t : tiles) t.failures = 0;
        tick();
        startTilePlayers();
    }

    @Override
    protected void onPause() {
        resumed = false;
        main.removeCallbacks(ticker);
        // Free the decoders before full screen (or another app) needs them.
        stopTilePlayers();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
