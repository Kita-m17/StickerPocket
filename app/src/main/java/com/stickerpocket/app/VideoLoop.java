package com.stickerpocket.app;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Handler;
import android.view.Surface;
import android.view.TextureView;
import java.io.File;

/** Plays the chosen part of a video over and over, silently, behind the crop box. */
final class VideoLoop implements TextureView.SurfaceTextureListener, MediaPlayer.OnPreparedListener,
        MediaPlayer.OnSeekCompleteListener, MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener {
    interface Shown { void picture(boolean live); }

    final TextureView view;
    private final File file;
    private final Shown shown;
    private final Handler clock = new Handler();
    private MediaPlayer player;
    private Surface surface;
    private int start, length = 10000, next = -1;
    private boolean ready, seeking, held, asleep, live;

    VideoLoop(Context c, File file, Shown shown) {
        this.file = file;
        this.shown = shown;
        view = new TextureView(c);
        view.setSurfaceTextureListener(this);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            if (player == null) return;
            if (ready && !seeking && !held && !asleep) {
                try {
                    if (player.getCurrentPosition() >= start + length - 20) seek(start);
                } catch (IllegalStateException e) { stop(); return; }
            }
            clock.postDelayed(this, 40);
        }
    };

    /** Plays this part from its beginning. */
    void play(int startMs, int lengthMs) {
        start = startMs;
        length = Math.max(100, lengthMs);
        held = false;
        seek(start);
        go();
    }

    /** Shows one moment, while a slider is being dragged. */
    void hold(int ms) {
        held = true;
        go();
        seek(ms);
    }

    void sleep(boolean on) {
        asleep = on;
        go();
    }

    private void go() {
        if (!ready) return;
        try {
            boolean run = !held && !asleep;
            if (run && !player.isPlaying()) player.start();
            else if (!run && player.isPlaying()) player.pause();
        } catch (IllegalStateException e) { stop(); }
    }

    /** One seek at a time; while one is under way only the latest wish is remembered. */
    private void seek(int ms) {
        if (!ready || seeking) { next = ms; return; }
        seeking = true;
        next = -1;
        try {
            try { // to the exact picture: newer than the library this is compiled against
                MediaPlayer.class.getMethod("seekTo", long.class, int.class).invoke(player, (long) ms, 3);
            } catch (Exception e) {
                player.seekTo(ms);
            }
        } catch (IllegalStateException e) { stop(); }
    }

    void stop() {
        clock.removeCallbacks(tick);
        ready = false;
        if (player != null) player.release();
        player = null;
        if (surface != null) surface.release();
        surface = null;
        if (live) { live = false; shown.picture(false); }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        stop();
        seeking = false;
        try {
            surface = new Surface(t);
            player = new MediaPlayer();
            player.setSurface(surface);
            player.setVolume(0, 0);
            player.setOnPreparedListener(this);
            player.setOnSeekCompleteListener(this);
            player.setOnCompletionListener(this);
            player.setOnErrorListener(this);
            player.setDataSource(file.getPath());
            player.prepareAsync();
        } catch (Exception e) { // the still picture stays
            android.util.Log.w("StickerPocket", "no video preview", e);
            stop();
        }
    }

    @Override
    public void onPrepared(MediaPlayer p) {
        if (p != player) return;
        ready = true;
        int from = next >= 0 ? next : start;
        next = -1;
        seek(from);
        go();
        clock.removeCallbacks(tick);
        clock.postDelayed(tick, 40);
    }

    @Override
    public void onSeekComplete(MediaPlayer p) {
        if (p != player) return;
        seeking = false;
        if (next >= 0) seek(next);
    }

    @Override
    public void onCompletion(MediaPlayer p) {
        if (p != player || held) return;
        seeking = false;
        seek(start);
        go();
    }

    @Override
    public boolean onError(MediaPlayer p, int what, int extra) {
        android.util.Log.w("StickerPocket", "video preview stopped: " + what + " " + extra);
        if (p == player) stop();
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {
        if (!live && player != null) { live = true; shown.picture(true); }
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) { }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { stop(); return true; }
}
