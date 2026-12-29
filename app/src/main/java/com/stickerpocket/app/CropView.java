package com.stickerpocket.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** Shows a picture, or lets a video behind it show through, with a crop box: drag inside to move it, drag a corner to resize. */
public class CropView extends View {
    private Bitmap bitmap;
    private final RectF image = new RectF();
    private final RectF crop = new RectF(0, 0, 1, 1); // fractions of the picture
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private StickerDrawable moves; // for GIFs and animated pictures
    private View behind;           // the playing video, kept exactly under the picture
    private boolean live;          // the video has a picture, so the still one isn't drawn
    private int corner = -1;
    private boolean moving;
    private float lastX, lastY;

    public CropView(Context c) { super(c); }

    void setBitmap(Bitmap b) {
        bitmap = b;
        crop.set(0, 0, 1, 1);
        place();
        invalidate();
    }

    void setMoving(StickerDrawable d) {
        moves = d;
        d.setCallback(this);
        d.play();
        invalidate();
    }

    void setBehind(View v) { behind = v; place(); }

    void setLive(boolean on) { live = on; invalidate(); }

    @Override
    protected boolean verifyDrawable(Drawable d) { return d == moves || super.verifyDrawable(d); }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (moves != null) moves.setVisible(visibility == VISIBLE, false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) { place(); }

    /** Works out where the picture goes, and puts the video in the same spot. */
    private void place() {
        if (bitmap == null || getWidth() == 0) return;
        float pad = Ui.dp(getContext(), 20);
        float s = Math.min((getWidth() - 2 * pad) / bitmap.getWidth(), (getHeight() - 2 * pad) / bitmap.getHeight());
        float w = Math.max(1, bitmap.getWidth() * s), h = Math.max(1, bitmap.getHeight() * s);
        image.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
        if (behind == null) return;
        final android.widget.FrameLayout.LayoutParams l = new android.widget.FrameLayout.LayoutParams(Math.round(w), Math.round(h));
        l.leftMargin = Math.round(image.left);
        l.topMargin = Math.round(image.top);
        post(new Runnable() { // not in the middle of a layout
            public void run() { behind.setLayoutParams(l); }
        });
    }

    RectF crop() { return new RectF(crop); }

    private RectF box() {
        return new RectF(image.left + crop.left * image.width(), image.top + crop.top * image.height(),
                image.left + crop.right * image.width(), image.top + crop.bottom * image.height());
    }

    @Override
    protected void onDraw(Canvas c) {
        if (bitmap == null) return;
        if (moves != null) {
            moves.setBounds(Math.round(image.left), Math.round(image.top), Math.round(image.right), Math.round(image.bottom));
            moves.draw(c);
        } else if (!live) c.drawBitmap(bitmap, null, image, paint);
        RectF b = box();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 2));
        paint.setColor(Ui.FILL);
        c.drawRect(b, paint);
        paint.setStyle(Paint.Style.FILL);
        float r = Ui.dp(getContext(), 8);
        c.drawCircle(b.left, b.top, r, paint);
        c.drawCircle(b.right, b.top, r, paint);
        c.drawCircle(b.left, b.bottom, r, paint);
        c.drawCircle(b.right, b.bottom, r, paint);
        paint.setColor(0xFF000000);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null || image.width() <= 0) return false;
        float x = e.getX(), y = e.getY();
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            RectF b = box();
            float grab = Ui.dp(getContext(), 32);
            float[][] pts = {{b.left, b.top}, {b.right, b.top}, {b.left, b.bottom}, {b.right, b.bottom}};
            corner = -1;
            float best = grab;
            for (int i = 0; i < 4; i++) {
                float d = (float) Math.hypot(x - pts[i][0], y - pts[i][1]);
                if (d < best) { best = d; corner = i; }
            }
            moving = corner < 0 && b.contains(x, y);
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
            float dx = (x - lastX) / image.width(), dy = (y - lastY) / image.height();
            float fx = (x - image.left) / image.width(), fy = (y - image.top) / image.height();
            fx = Math.max(0, Math.min(1, fx));
            fy = Math.max(0, Math.min(1, fy));
            if (moving) {
                dx = Math.max(-crop.left, Math.min(1 - crop.right, dx));
                dy = Math.max(-crop.top, Math.min(1 - crop.bottom, dy));
                crop.offset(dx, dy);
            } else if (corner >= 0) {
                if (corner == 0 || corner == 2) crop.left = Math.min(fx, crop.right - 0.05f);
                else crop.right = Math.max(fx, crop.left + 0.05f);
                if (corner < 2) crop.top = Math.min(fy, crop.bottom - 0.05f);
                else crop.bottom = Math.max(fy, crop.top + 0.05f);
            }
            invalidate();
        }
        lastX = x;
        lastY = y;
        return true;
    }
}
