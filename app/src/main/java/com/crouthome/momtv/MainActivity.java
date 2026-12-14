package com.crouthome.momtv;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

/**
 * Plays the MomTV channel full screen. No controls, no settings. Back or Home leaves the app.
 *
 * - Starts playing as soon as the app opens.
 * - If the stream drops or the network goes away, it quietly keeps retrying.
 * - Pause requests (e.g. a stray media key) are ignored, so the picture is always live.
 */
public class MainActivity extends Activity {

    private static final long RETRY_DELAY_MS = 3000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PlayerView playerView;
    private ExoPlayer player;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback networkCallback;

    private final Runnable retry = this::startPlayback;

    // Reporting to Home Assistant (see Heartbeat). Does nothing if no webhook was built in.
    private static final long HEARTBEAT_INTERVAL_MS = 30000;
    private Heartbeat heartbeat;
    private boolean retrying;
    private String lastError = "";
    private long lastTickPosition = -1;
    private final Runnable heartbeatTick = new Runnable() {
        @Override
        public void run() {
            report(true, true);
            handler.postDelayed(this, HEARTBEAT_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        playerView = findViewById(R.id.player_view);
        connectivity = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        heartbeat = new Heartbeat(BuildConfig.HEARTBEAT_URL, BuildConfig.VERSION_NAME,
                getString(R.string.stream_url));
        startPlayback();
        registerNetworkCallback();
        handler.post(heartbeatTick);
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacks(retry);
        handler.removeCallbacks(heartbeatTick);
        unregisterNetworkCallback();
        releasePlayer();
        if (heartbeat != null) {
            heartbeat.send(true, "stopped", false, false, lastError, 0);
            heartbeat.shutdown();
            heartbeat = null;
        }
    }

    /**
     * Tell Home Assistant what is happening. "playing" means the player says it is playing
     * AND, on the periodic report, the position moved since the last one (so a frozen
     * picture is not reported as playing).
     */
    private void report(boolean force, boolean periodic) {
        if (heartbeat == null) {
            return;
        }
        String state = "idle";
        boolean playing = false;
        long pos = 0;
        if (player != null) {
            pos = player.getCurrentPosition();
            switch (player.getPlaybackState()) {
                case Player.STATE_BUFFERING:
                    state = "buffering";
                    break;
                case Player.STATE_READY:
                    state = player.isPlaying() ? "playing" : "paused";
                    break;
                case Player.STATE_ENDED:
                    state = "ended";
                    break;
                default:
                    state = "idle";
            }
            playing = player.isPlaying();
            if (periodic) {
                if (playing && pos == lastTickPosition) {
                    playing = false;
                    state = "stalled";
                }
                lastTickPosition = pos;
            }
            if (retrying && !playing) {
                state = "retrying";
            }
        }
        heartbeat.send(force, state, playing, true, lastError, pos);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void startPlayback() {
        handler.removeCallbacks(retry);
        releasePlayer();

        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(), /* handleAudioFocus= */ true)
                .setHandleAudioBecomingNoisy(false)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                lastError = error.getErrorCodeName();
                scheduleRetry();
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) {
                    scheduleRetry();
                }
                report(false, false);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying) {
                    retrying = false;
                    lastError = "";
                }
                report(false, false);
            }

            @Override
            public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    player.setPlayWhenReady(true);
                }
            }
        });
        playerView.setPlayer(player);
        player.setMediaItem(MediaItem.fromUri(getString(R.string.stream_url)));
        player.setPlayWhenReady(true);
        player.prepare();
    }

    private void scheduleRetry() {
        retrying = true;
        report(false, false);
        handler.removeCallbacks(retry);
        handler.postDelayed(retry, RETRY_DELAY_MS);
    }

    private void releasePlayer() {
        if (player != null) {
            playerView.setPlayer(null);
            player.release();
            player = null;
        }
    }

    /** When the network comes back after being down, reconnect right away instead of waiting. */
    private void registerNetworkCallback() {
        if (connectivity == null || networkCallback != null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                handler.post(() -> {
                    if (player != null && player.getPlayerError() != null) {
                        startPlayback();
                    }
                });
            }
        };
        try {
            connectivity.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException e) {
            networkCallback = null;
        }
    }

    private void unregisterNetworkCallback() {
        if (connectivity != null && networkCallback != null) {
            try {
                connectivity.unregisterNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) {
            }
            networkCallback = null;
        }
    }
}
