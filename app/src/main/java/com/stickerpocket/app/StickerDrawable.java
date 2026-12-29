package com.stickerpocket.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plays a Reel. Android's own player is only there from Android 9 and shows an empty tile when it gives up;
 * this one always has a picture, works the same on every phone, and rests while it is off screen.
 */
final class StickerDrawable extends Drawable {
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Reel reel;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap now;
    private boolean running;

    /** first is the reel's opening picture. */
    StickerDrawable(Reel reel, Bitmap first) {
        this.reel = reel;
        now = first;
    }

    private final Runnable step = new Runnable() {
        public void run() {
            if (!onScreen()) { running = false; return; }
            final long began = android.os.SystemClock.uptimeMillis();
            WORKERS.execute(new Runnable() {
                public void run() {
                    Bitmap b = null;
                    int hold = 100;
                    try {
                        b = reel.next();
                        hold = reel.hold();
                    } catch (Throwable e) { // keep the picture that is there
                        android.util.Log.w("StickerPocket", "a sticker stopped moving", e);
                    }
                    final Bitmap got = b;
                    final int wait = hold;
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (got == null) return;
                            now = got;
                            invalidateSelf();
                            long spent = android.os.SystemClock.uptimeMillis() - began;
                            MAIN.postDelayed(step, Math.max(15, wait - spent));
                        }
                    });
                }
            });
        }
    };

    /** Call on the main thread. Does nothing if it is already playing. */
    void play() {
        if (running) return;
        running = true;
        MAIN.postDelayed(step, reel.hold());
    }

    private boolean onScreen() {
        Object c = getCallback();
        return isVisible() && c instanceof View && ((View) c).isAttachedToWindow()
                && ((View) c).getWindowVisibility() == View.VISIBLE;
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        if (visible) play(); // step() stops it when hidden
        return changed;
    }

    @Override
    public void draw(Canvas c) {
        if (now != null) c.drawBitmap(now, null, getBounds(), paint);
    }

    @Override public int getIntrinsicWidth() { return reel.width; }
    @Override public int getIntrinsicHeight() { return reel.height; }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
}
