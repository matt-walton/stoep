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
    private TextView status;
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
    }

    private static final int MAX_TILE_FAILURES = 3;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        api = new Api(this);
        int pad = Ui.dp(this, 40);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Ui.dp(this, 28), pad, Ui.dp(this, 20));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_mark);
        header.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        TextView title = Ui.text(this, "Stoep", 30, R.color.chalk);
        title.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 24), 0);
        header.addView(title);
        status = Ui.text(this, "", 16, R.color.muted);
        header.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button repair = Ui.button(this, "Pair again");
        // The old key stays until a new pairing succeeds, so a stray OK press does not unpair the TV.
        repair.setOnClickListener(v -> startActivityForResult(new Intent(this, PairActivity.class), REQ_PAIR));
        header.addView(repair, new LinearLayout.LayoutParams(Ui.dp(this, 160), Ui.dp(this, 48)));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        grid = new GridLayout(this);
        grid.setUseDefaultMargins(false);
        grid.setClipChildren(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        if (!api.isPaired()) startActivityForResult(new Intent(this, PairActivity.class), REQ_PAIR);
        else loadCameras();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        if (req != REQ_PAIR) return;
        if (api.isPaired()) {
            main.removeCallbacksAndMessages(null);
            loadCameras();
        }
        else finish();
    }

    private void loadCameras() {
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
        status.setText(n == 0 ? "No cameras on this Ring account." : n + (n == 1 ? " camera" : " cameras"));
        int cols = n <= 1 ? 1 : n <= 4 ? 2 : 3;
        grid.setColumnCount(cols);
        int screenW = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 80);
        int gap = Ui.dp(this, 16);
        int rows = Math.max(1, (n + cols - 1) / cols);
        int availH = getResources().getDisplayMetrics().heightPixels - Ui.dp(this, 150);
        int w = n <= 1 ? Ui.dp(this, 720) : (screenW - gap * (cols - 1)) / cols - gap;
        int h = w * 9 / 16;
        // Keep up to two rows on screen at once; more rows scroll.
        int maxH = availH / Math.min(rows, 2) - gap;
        if (h > maxH) {
            h = maxH;
            w = h * 16 / 9;
        }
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
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundResource(R.drawable.tile_bg);
        int p = Ui.dp(this, 4);
        f.setPadding(p, p, p, p);
        f.setFocusable(true);
        f.setClipToOutline(true);
        t.image = new ImageView(this);
        // Until the first snapshot arrives: the halo, small and centred.
        t.image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int ip = Ui.dp(this, 48);
        t.image.setPadding(ip, ip / 2, ip, ip);
        t.image.setImageResource(R.drawable.ic_mark);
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
        bar.setPadding(bp, Ui.dp(this, 28), bp, Ui.dp(this, 10));
        t.label = Ui.text(this, t.name, 20, R.color.chalk);
        t.age = Ui.text(this, offline ? "Offline" : powerText(t) + " · " + (t.liveTile ? "starting live view" : "waiting for a snapshot"), 14, R.color.muted);
        bar.addView(t.label);
        bar.addView(t.age);
        f.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        f.setOnFocusChangeListener((v, has) -> v.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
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
                Api.Response r = api.get("/api/cameras/" + t.id + "/snapshot");
                if (r.status == 200 && r.body.length > 0) {
                    bmp = decode(r.body, targetW);
                    taken = SystemClock.elapsedRealtime() - r.snapshotAge * 1000L;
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
                t.age.setText(powerText(t) + " · Live");
                t.age.setTextColor(getColor(R.color.amber));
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
            t.age.setTextColor(getColor(R.color.muted));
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
