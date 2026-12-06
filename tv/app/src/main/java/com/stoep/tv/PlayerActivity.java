package com.stoep.tv;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;

import java.util.Collections;

/** Full-screen live view of one camera. Back returns to the wall. */
public class PlayerActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private SurfaceView surface;
    private TextView state;
    private LinearLayout overlay;
    private final Runnable hideOverlay = () -> overlay.animate().alpha(0f).setDuration(600).start();
    private String id;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        id = getIntent().getStringExtra("id");
        String name = getIntent().getStringExtra("name");

        FrameLayout root = new FrameLayout(this);
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundResource(R.drawable.top_scrim);
        int p = Ui.dp(this, 32);
        overlay.setPadding(p, Ui.dp(this, 24), p, Ui.dp(this, 48));
        overlay.addView(Ui.text(this, name, 26, R.color.chalk));
        state = Ui.text(this, "Connecting to the camera…", 16, R.color.amber);
        overlay.addView(state);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        if (Demo.index(id) >= 0) {
            // Demo: the sample photo, full screen. There is no live video without a helper.
            ImageView photo = new ImageView(this);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setImageResource(Demo.photo(id));
            photo.setImportantForAccessibility(ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(photo, 0, new FrameLayout.LayoutParams(-1, -1));
            surface.setVisibility(android.view.View.GONE);
            state.setText("Sample camera. Pair a Stoep helper to see your own cameras live.");
        }
        setContentView(root);
    }

    @Override
    protected void onStart() {
        super.onStart();
        startPlayer();
    }

    private void startPlayer() {
        if (Demo.index(id) >= 0) return;
        Api api = new Api(this);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(30000)
                .setDefaultRequestProperties(Collections.singletonMap("Authorization", "Bearer " + api.key()));
        // Small buffers: live view wants low delay, and the TV has little memory to spare.
        DefaultLoadControl load = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(2000, 8000, 1000, 1000)
                .build();
        player = new ExoPlayer.Builder(this).setLoadControl(load).build();
        player.setVideoSurfaceView(surface);
        MediaItem item = new MediaItem.Builder()
                .setUri(Uri.parse(api.base() + "/api/cameras/" + Uri.encode(id) + "/live/stream.m3u8"))
                .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(3000).build())
                .build();
        player.setMediaSource(new HlsMediaSource.Factory(http).createMediaSource(item));
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int s) {
                if (s == Player.STATE_READY) {
                    state.setText("Live");
                    main.postDelayed(hideOverlay, 4000);
                } else if (s == Player.STATE_BUFFERING) {
                    main.removeCallbacks(hideOverlay);
                    overlay.animate().alpha(1f).setDuration(200).start();
                    state.setText("Connecting to the camera…");
                }
            }

            @Override
            public void onPlayerError(PlaybackException e) {
                main.removeCallbacks(hideOverlay);
                overlay.setAlpha(1f);
                state.setText("Lost the stream. Reconnecting…");
                main.postDelayed(PlayerActivity.this::restart, 3000);
            }
        });
        player.setPlayWhenReady(true);
        player.prepare();
    }

    private void restart() {
        if (player == null) return;
        releasePlayer();
        startPlayer();
    }

    private void releasePlayer() {
        main.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    protected void onStop() {
        releasePlayer();
        super.onStop();
    }
}
