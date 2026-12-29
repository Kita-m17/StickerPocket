package com.stickerpocket.app;

import android.graphics.*;
import java.io.*;
import java.util.*;

/** The pictures of a moving sticker, one after the other, forever. Used by StickerDrawable, off the main thread. */
abstract class Reel {
    int width, height;

    /** The next picture. It may be drawn into again once two more have been asked for. Null if it can't be read. */
    abstract Bitmap next();

    /** How long the picture last given stays on screen, in milliseconds. */
    abstract int hold();

    /** For anything that moves; null for a still picture. side is about how large it will be shown. */
    static Reel open(File f, int side) throws IOException {
        byte[] head = new byte[64];
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try {
            int n = 0, k;
            while (n < head.length && (k = in.read(head, n, head.length - n)) > 0) n += k;
        } finally {
            in.close();
        }
        return Converter.isVideo(head) ? video(f) : of(read(f), side);
    }

    static Reel of(byte[] data, int side) {
        if (WebpMux.isAnimated(data)) {
            WebpMux.Anim a = WebpMux.parse(data);
            int n = a.frames.size();
            // Converter.animate gives a still a tiny second picture that changes nothing, so there is nothing to play.
            if (n < 2 || n == 2 && a.frames.get(1).w <= 2 && a.frames.get(1).h <= 2) return null;
            return new Webp(a, side);
        }
        if (data.length > 6 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F') {
            Movie m = Movie.decodeByteArray(data, 0, data.length);
            return m == null || m.duration() < 1 ? null : new Gif(m, side);
        }
        return null;
    }

    static byte[] read(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try { in.readFully(b); } finally { in.close(); }
        return b;
    }

    /** True for an empty picture or a single-colour block, such as the start of a clip that fades in. */
    static boolean plain(Bitmap b) {
        final int n = 24;
        int[] low = {255, 255, 255}, high = {0, 0, 0};
        int count = 0, left = n, right = -1, top = n, bottom = -1;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int c = b.getPixel((int) ((x + 0.5f) * b.getWidth() / n), (int) ((y + 0.5f) * b.getHeight() / n));
                if (Color.alpha(c) < 40) continue;
                count++;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                int[] rgb = {Color.red(c), Color.green(c), Color.blue(c)};
                for (int i = 0; i < 3; i++) {
                    low[i] = Math.min(low[i], rgb[i]);
                    high[i] = Math.max(high[i], rgb[i]);
                }
            }
        }
        if (count == 0) return true;
        for (int i = 0; i < 3; i++) if (high[i] - low[i] > 24) return false;
        return count == (right - left + 1) * (bottom - top + 1); // a one-colour cut-out shape is a real picture
    }

    /** The first picture worth showing, so nothing starts out as an empty tile. */
    Bitmap opening() {
        Bitmap b = next();
        for (int i = 0; i < 40 && b != null && plain(b); i++) b = next();
        return b;
    }

    private static final class Webp extends Reel {
        private final WebpMux.Anim anim;
        private final int step; // 2 draws everything at half size, which is far quicker
        private final Bitmap[] shown = new Bitmap[2];
        private final Bitmap canvas;
        private final Canvas pen;
        private final Paint over = new Paint(), replace = new Paint(), clear = new Paint();
        private int at = -1, turn;

        Webp(WebpMux.Anim a, int side) {
            anim = a;
            int s = 1;
            while (Math.max(a.width, a.height) / (s * 2) >= side) s *= 2;
            step = s;
            width = (a.width + s - 1) / s;
            height = (a.height + s - 1) / s;
            canvas = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            pen = new Canvas(canvas);
            for (int i = 0; i < 2; i++) shown[i] = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            replace.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        }

        Bitmap next() {
            if (at >= 0 && anim.frames.get(at).dispose) wipe(anim.frames.get(at));
            at = (at + 1) % anim.frames.size();
            if (at == 0) canvas.eraseColor(0);
            WebpMux.Frame f = anim.frames.get(at);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = Math.min(step, Math.max(1, Math.min(f.w, f.h)));
            Bitmap part = BitmapFactory.decodeByteArray(f.webp, 0, f.webp.length, o);
            if (part != null) {
                Rect to = area(f);
                pen.drawBitmap(part, null, to, f.blend ? over : replace);
                part.recycle();
            }
            turn = 1 - turn;
            new Canvas(shown[turn]).drawBitmap(canvas, 0, 0, replace);
            return shown[turn];
        }

        private Rect area(WebpMux.Frame f) {
            return new Rect(f.x / step, f.y / step, (f.x + f.w + step - 1) / step, (f.y + f.h + step - 1) / step);
        }

        private void wipe(WebpMux.Frame f) { pen.drawRect(area(f), clear); }

        int hold() { return Math.max(40, anim.frames.get(Math.max(0, at)).duration); }
    }

    private static final class Gif extends Reel {
        private static final int STEP = 80;
        private final Movie movie;
        private final Bitmap[] shown = new Bitmap[2];
        private final float scale;
        private int at = -STEP, turn;

        Gif(Movie m, int side) {
            movie = m;
            scale = Math.min(1f, side / (float) Math.max(m.width(), m.height()));
            width = Math.max(1, Math.round(m.width() * scale));
            height = Math.max(1, Math.round(m.height() * scale));
            for (int i = 0; i < 2; i++) shown[i] = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }

        Bitmap next() {
            at += STEP;
            if (at >= Math.min(movie.duration(), 10000)) at = 0;
            turn = 1 - turn;
            shown[turn].eraseColor(0);
            Canvas c = new Canvas(shown[turn]);
            c.scale(scale, scale);
            movie.setTime(at);
            movie.draw(c, 0, 0);
            return shown[turn];
        }

        int hold() { return STEP; }
    }

    // ---- videos in the TikTok picker: a few small pictures from the first seconds

    private static final int GAP = 150;
    private static final LinkedHashMap<String, List<Bitmap>> CLIPS = new LinkedHashMap<String, List<Bitmap>>();

    private static Reel video(File f) throws IOException {
        List<Bitmap> made;
        synchronized (CLIPS) { made = CLIPS.get(f.getPath()); }
        if (made == null) {
            final List<Bitmap> now = new ArrayList<Bitmap>();
            int ms = Math.max(GAP, Math.min(2400, length(f)));
            int n = Math.max(1, ms / GAP);
            Frames.read(f, 0, n * GAP * 1000L, n, 180, new Frames.Sink() {
                public void frame(Bitmap b, int slots) {
                    Bitmap small = b.copy(Bitmap.Config.RGB_565, false);
                    b.recycle();
                    for (int i = 0; i < slots; i++) now.add(small);
                }
            });
            made = now;
            synchronized (CLIPS) {
                CLIPS.put(f.getPath(), made);
                if (CLIPS.size() > 40) CLIPS.remove(CLIPS.keySet().iterator().next());
            }
        }
        final List<Bitmap> pictures = made;
        if (pictures.size() < 2) return null;
        Reel r = new Reel() {
            private int at = -1;
            Bitmap next() { return pictures.get(at = (at + 1) % pictures.size()); }
            int hold() { return GAP; }
        };
        r.width = pictures.get(0).getWidth();
        r.height = pictures.get(0).getHeight();
        return r;
    }

    static void forgetClips() { synchronized (CLIPS) { CLIPS.clear(); } }

    private static int length(File f) throws IOException {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            return Integer.parseInt(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (RuntimeException e) {
            return 2400;
        } finally {
            r.release();
        }
    }
}
