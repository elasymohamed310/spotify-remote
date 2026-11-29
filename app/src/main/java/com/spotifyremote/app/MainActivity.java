package com.spotifyremote.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String SPOTIFY = "com.spotify.music";

    private MediaSessionManager msm;
    private MediaController controller;

    private TextView trackTitle, trackArtist, statusText, posText, durText;
    private ImageView albumArt;
    private SeekBar seekBar, volumeBar;
    private Button btnPlayPause;
    private View accessBanner;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean seeking = false;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refreshController();
            updateNow();
            handler.postDelayed(this, 500);
        }
    };

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { updateNow(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { updateNow(); }
        @Override public void onSessionDestroyed() { controller = null; updateNow(); }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        trackTitle = findViewById(R.id.trackTitle);
        trackArtist = findViewById(R.id.trackArtist);
        statusText = findViewById(R.id.statusText);
        posText = findViewById(R.id.posText);
        durText = findViewById(R.id.durText);
        albumArt = findViewById(R.id.albumArt);
        seekBar = findViewById(R.id.seekBar);
        volumeBar = findViewById(R.id.volumeBar);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        accessBanner = findViewById(R.id.accessBanner);

        msm = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);

        findViewById(R.id.btnGrant).setOnClickListener(v ->
                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));

        findViewById(R.id.btnOpenSpotify).setOnClickListener(v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(SPOTIFY);
            if (i != null) startActivity(i);
        });

        findViewById(R.id.btnPrev).setOnClickListener(v -> {
            if (controller != null) controller.getTransportControls().skipToPrevious();
        });
        findViewById(R.id.btnNext).setOnClickListener(v -> {
            if (controller != null) controller.getTransportControls().skipToNext();
        });
        btnPlayPause.setOnClickListener(v -> toggle());

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                if (controller != null) controller.getTransportControls().seekTo(s.getProgress());
            }
        });

        final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        volumeBar.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volumeBar.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC));
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    private void refreshController() {
        if (!hasAccess()) { controller = null; return; }
        if (controller != null) {
            try {
                controller.getPlaybackState();
                return;
            } catch (Exception e) {
                controller = null;
            }
        }
        try {
            List<MediaController> list = msm.getActiveSessions(
                    new ComponentName(this, MediaBridgeService.class));
            for (MediaController c : list) {
                if (SPOTIFY.equals(c.getPackageName())) {
                    controller = c;
                    try { controller.registerCallback(cb); } catch (Exception ignored) { }
                    break;
                }
            }
        } catch (SecurityException ignored) { }
    }

    private void toggle() {
        if (controller == null) return;
        PlaybackState st = controller.getPlaybackState();
        if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
            controller.getTransportControls().pause();
        } else {
            controller.getTransportControls().play();
        }
    }

    private void updateNow() {
        accessBanner.setVisibility(hasAccess() ? View.GONE : View.VISIBLE);
        if (controller == null) {
            statusText.setText(hasAccess()
                    ? "سبوتيفاي مش شغال. افتحه وشغّل أي حاجة وارجع هنا."
                    : "");
            trackTitle.setText("—");
            trackArtist.setText("");
            albumArt.setImageResource(R.drawable.ic_launcher);
            return;
        }
        statusText.setText("");
        MediaMetadata md = controller.getMetadata();
        if (md != null) {
            String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            trackTitle.setText(t == null ? "" : t);
            trackArtist.setText(a == null ? "" : a);
            Bitmap art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (art != null) albumArt.setImageBitmap(art);
            long dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (dur > 0) seekBar.setMax((int) dur);
            durText.setText(fmt(dur));
        }
        PlaybackState st = controller.getPlaybackState();
        if (st != null) {
            boolean playing = st.getState() == PlaybackState.STATE_PLAYING;
            btnPlayPause.setText(playing ? "⏸" : "▶");
            long pos = st.getPosition();
            if (playing) {
                pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime())
                        * st.getPlaybackSpeed());
            }
            if (!seeking) seekBar.setProgress((int) Math.min(pos, seekBar.getMax()));
            posText.setText(fmt(pos));
        }
    }

    private boolean hasAccess() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
    }

    private String fmt(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
