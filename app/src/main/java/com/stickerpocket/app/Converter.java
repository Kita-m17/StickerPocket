package com.stickerpocket.app;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Turns an image, GIF, animated WebP or video into a WhatsApp-compliant sticker. */
final class Converter {
    static final int SIZE = 512, MARGIN = 16;
    static final int MAX_STATIC = 100 * 1000, MAX_ANIM = 500 * 1000;
    static final int MAX_FRAMES = 80;

    /** Reports progress from 0 to 100, and lets the user stop a long conversion. */
    interface Progress { void at(int percent); boolean cancelled(); }

    static final class Options {
        RectF crop;              // fractions of the source, null = whole picture
        int startMs = 0;
        int lengthMs = 6000;     // videos only
        boolean removeBackground;
    }

    static final class Source {
        final boolean video;
        File file;               // videos: a private copy, because some galleries hand out streams that cannot seek
        private boolean temporary;
        byte[] bytes;            // everything else
        boolean animated;
        int durationMs;

        Source(Context c, Uri u) throws IOException {
            String type = c.getContentResolver().getType(u);
            byte[] head = new byte[12];
            InputStream in = open(c, u);
            try {
                int n = 0, k;
                while (n < 12 && (k = in.read(head, n, 12 - n)) > 0) n += k;
            } finally {
                in.close();
            }
            // Go by the contents first: galleries sometimes give the wrong type, or none.
            video = isVideo(head) || type != null && type.startsWith("video/");
            if (video) {
                animated = true;
                if ("file".equals(u.getScheme())) file = new File(u.getPath());
                else {
                    file = File.createTempFile("video", ".tmp", c.getCacheDir());
                    temporary = true;
                    try {
                        copy(c, u, file);
                    } catch (IOException e) {
                        close();
                        throw e;
                    }
                }
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(file.getPath());
                    String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    durationMs = d == null ? 0 : (int) Long.parseLong(d);
                } catch (RuntimeException e) {
                    close();
                    throw new IOException("This phone can't open that video");
                } finally {
                    r.release();
                }
            } else {
                bytes = read(c, u);
                if (WebpMux.isAnimated(bytes)) animated = true;
                else if (isGif(bytes)) {
                    Movie m = Movie.decodeByteArray(bytes, 0, bytes.length);
                    animated = m != null && m.duration() > 0;
                    if (animated) durationMs = m.duration();
                }
            }
        }

        void close() {
            if (temporary && file != null) file.delete();
        }

        Bitmap preview() throws IOException {
            Options o = new Options();
            o.lengthMs = 1;
            List<Bitmap> frames = new ArrayList<Bitmap>();
            if (video) {
                Bitmap b = null;
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(file.getPath());
                    b = r.getFrameAtTime(0);
                } catch (RuntimeException ignored) {
                } finally {
                    r.release();
                }
                if (b != null) return shrink(soft(b), 960);
            }
            decode(this, o, frames, new ArrayList<Integer>(), 1, false, null);
            return frames.get(0);
        }
    }

    private static InputStream open(Context c, Uri u) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("Could not open the file");
        return in;
    }

    private static void copy(Context c, Uri u, File to) throws IOException {
        InputStream in = open(c, u);
        try {
            FileOutputStream out = new FileOutputStream(to);
            try {
                byte[] buf = new byte[1 << 16];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > 500L * 1024 * 1024) throw new IOException("That video is over 500 MB");
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    /** A plain bitmap whose pixels can be read. */
    private static Bitmap soft(Bitmap b) {
        return b.getConfig() == Bitmap.Config.ARGB_8888 ? b : b.copy(Bitmap.Config.ARGB_8888, false);
    }

    /** MP4 or WebM by content; AVIF and HEIC pictures share MP4's "ftyp" box, so skip those. */
    static boolean isVideo(byte[] b) {
        if (b.length < 12) return false;
        if (b[0] == 0x1A && b[1] == 0x45 && b[2] == (byte) 0xDF && b[3] == (byte) 0xA3) return true;
        String box = new String(b, 4, 8);
        return box.startsWith("ftyp") && !box.matches("ftyp(avif|avis|heic|heix|mif1|msf1)");
    }

    /** Turns a finished still sticker into a two-frame animation that looks the same. */
    static byte[] animate(byte[] still) throws IOException {
        if (WebpMux.isAnimated(still)) return still;
        Bitmap b = BitmapFactory.decodeByteArray(still, 0, still.length);
        if (b == null) throw new IOException("Could not convert an existing sticker");
        return WebpMux.mux(SIZE, SIZE,
                Arrays.asList(still, webp(Bitmap.createBitmap(b, 0, 0, 2, 2), 100)),
                Arrays.asList(new int[]{0, 0, SIZE, SIZE}, new int[]{0, 0, 2, 2}),
                Arrays.asList(250, 250));
    }

    private static boolean isGif(byte[] b) {
        return b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F';
    }

    private static byte[] read(Context c, Uri u) throws IOException {
        InputStream in = open(c, u);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 40 * 1024 * 1024) throw new IOException("File is too large (over 40 MB)");
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static Bitmap shrink(Bitmap b, int max) {
        int m = Math.max(b.getWidth(), b.getHeight());
        if (m <= max) return b;
        return Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * max / m),
                Math.max(1, b.getHeight() * max / m), true);
    }

    private static Bitmap ready(Bitmap b, Options o, boolean finish) {
        Bitmap small = shrink(b, 960);
        return finish ? render(small, o) : small;
    }

    static final class Cancelled extends IOException {
        Cancelled() { super("Cancelled"); }
    }

    private static void report(Progress p, int percent) throws Cancelled {
        if (p == null) return;
        if (p.cancelled()) throw new Cancelled();
        p.at(percent);
    }

    private static void fast(Source s, final Options o, final List<Bitmap> frames, final List<Integer> durations,
                             int start, final int len, final int n, final boolean finish, final Progress progress)
            throws IOException {
        // Decode no larger than the sticker needs, allowing for a tight crop.
        float part = o.crop == null ? 1 : Math.max(0.3f, Math.max(o.crop.width(), o.crop.height()));
        Frames.read(s.file, start * 1000L, len * 1000L, n, Math.round(SIZE / part), new Frames.Sink() {
            int done;
            public void frame(Bitmap b, int slots) throws IOException {
                frames.add(ready(b, o, finish));
                durations.add(Math.max(8, len * slots / n));
                done += slots;
                report(progress, 60 * done / n);
            }
        });
    }

    /** Works on nearly any video, but seeks for every picture. */
    private static void slow(Source s, Options o, List<Bitmap> frames, List<Integer> durations, int start, int len,
                             int n, boolean finish, Progress progress) throws IOException {
        n = Math.min(n, 30);
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(s.file.getPath());
            for (int i = 0; i < n; i++) {
                long us = (start + (long) len * i / n) * 1000L;
                Bitmap b = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST);
                if (b == null) b = r.getFrameAtTime(us);
                if (b != null) {
                    frames.add(ready(soft(b), o, finish));
                    durations.add(Math.max(8, len / n));
                }
                report(progress, 60 * (i + 1) / n);
            }
        } catch (RuntimeException e) {
            throw new IOException("This phone can't read that video");
        } finally {
            r.release();
        }
    }

    /** Fills frames/durations with source-shaped bitmaps, longest side at most 960. */
    private static void decode(Source s, Options o, List<Bitmap> frames, List<Integer> durations, int limit, boolean finish,
                               Progress progress) throws IOException {
        if (s.video) {
            int total = s.durationMs > 0 ? s.durationMs : 1;
            int start = Math.max(0, Math.min(o.startMs, total - 1));
            int len = Math.max(1, Math.min(Math.min(o.lengthMs, 10000), total - start));
            int n = Math.max(1, Math.min(limit, len / 100)); // about 10 pictures a second, like a GIF
            try {
                fast(s, o, frames, durations, start, len, n, finish, progress);
            } catch (Cancelled e) {
                throw e;
            } catch (Exception e) {
                android.util.Log.w("StickerPocket", "quick decode failed, trying the slow way", e);
                frames.clear();
                durations.clear();
                slow(s, o, frames, durations, start, len, n, finish, progress);
            }
        } else if (WebpMux.isAnimated(s.bytes)) {
            WebpMux.Anim a = WebpMux.parse(s.bytes);
            if (a.width > 2048 || a.height > 2048) throw new IOException("Animation is too large");
            Bitmap canvas = Bitmap.createBitmap(a.width, a.height, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(canvas);
            int time = 0, step = Math.max(1, a.frames.size() / MAX_FRAMES), held = 0;
            for (int i = 0; i < a.frames.size() && time < 10000 && frames.size() < limit; i++) {
                WebpMux.Frame f = a.frames.get(i);
                Bitmap part = BitmapFactory.decodeByteArray(f.webp, 0, f.webp.length);
                if (part == null) continue;
                Paint p = new Paint();
                if (!f.blend) p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
                c.drawBitmap(part, f.x, f.y, p);
                int d = Math.max(8, f.duration);
                time += d;
                held += d;
                if (i % step == 0) {
                    frames.add(ready(canvas.copy(Bitmap.Config.ARGB_8888, false), o, finish));
                    durations.add(held);
                    held = 0;
                }
                if (f.dispose) {
                    c.save();
                    c.clipRect(f.x, f.y, f.x + f.w, f.y + f.h);
                    c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                    c.restore();
                }
            }
        } else if (s.animated) {
            Movie m = Movie.decodeByteArray(s.bytes, 0, s.bytes.length);
            if (m.width() > 2048 || m.height() > 2048) throw new IOException("GIF is too large");
            int len = Math.min(m.duration(), 10000);
            int n = Math.max(2, Math.min(MAX_FRAMES, len / 80));
            for (int i = 0; i < n && frames.size() < limit; i++) {
                Bitmap b = Bitmap.createBitmap(m.width(), m.height(), Bitmap.Config.ARGB_8888);
                m.setTime((int) ((long) len * i / n));
                m.draw(new Canvas(b), 0, 0);
                frames.add(ready(b, o, finish));
                durations.add(Math.max(8, len / n));
            }
        } else {
            BitmapFactory.Options bo = new BitmapFactory.Options();
            bo.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(s.bytes, 0, s.bytes.length, bo);
            bo.inSampleSize = 1;
            while (Math.max(bo.outWidth, bo.outHeight) / bo.inSampleSize > 2048) bo.inSampleSize *= 2;
            bo.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeByteArray(s.bytes, 0, s.bytes.length, bo);
            if (b == null) throw new IOException("This file is not a picture I can read");
            frames.add(ready(b, o, finish));
            durations.add(500);
        }
        if (frames.isEmpty()) throw new IOException("No frames could be read");
    }

    /** Crops, removes a plain background if asked, and centres on a 512x512 transparent canvas. */
    private static Bitmap render(Bitmap src, Options o) {
        int w = src.getWidth(), h = src.getHeight();
        Rect r = new Rect(0, 0, w, h);
        if (o.crop != null) {
            r.set((int) (o.crop.left * w), (int) (o.crop.top * h),
                    (int) (o.crop.right * w), (int) (o.crop.bottom * h));
            if (!r.intersect(0, 0, w, h) || r.width() < 2 || r.height() < 2) r.set(0, 0, w, h);
        }
        Bitmap cut = Bitmap.createBitmap(src, r.left, r.top, r.width(), r.height());
        if (o.removeBackground) cut = removeBackground(cut);
        float scale = (SIZE - 2f * MARGIN) / Math.max(cut.getWidth(), cut.getHeight());
        float dw = cut.getWidth() * scale, dh = cut.getHeight() * scale;
        Bitmap out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(cut, null,
                new RectF((SIZE - dw) / 2, (SIZE - dh) / 2, (SIZE + dw) / 2, (SIZE + dh) / 2),
                new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        return out;
    }

    /** Flood-fills from the edges, clearing pixels close to the top-left colour. */
    private static Bitmap removeBackground(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int key = px[0];
        if (Color.alpha(key) < 20) return b;
        boolean[] seen = new boolean[w * h];
        int[] stack = new int[w * h];
        int top = 0;
        for (int x = 0; x < w; x++) {
            top = push(px, seen, stack, top, x, key);
            top = push(px, seen, stack, top, (h - 1) * w + x, key);
        }
        for (int y = 0; y < h; y++) {
            top = push(px, seen, stack, top, y * w, key);
            top = push(px, seen, stack, top, y * w + w - 1, key);
        }
        while (top > 0) {
            int i = stack[--top];
            px[i] = 0;
            int x = i % w;
            if (x > 0) top = push(px, seen, stack, top, i - 1, key);
            if (x < w - 1) top = push(px, seen, stack, top, i + 1, key);
            if (i >= w) top = push(px, seen, stack, top, i - w, key);
            if (i < w * (h - 1)) top = push(px, seen, stack, top, i + w, key);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    private static int push(int[] px, boolean[] seen, int[] stack, int top, int i, int key) {
        if (seen[i]) return top;
        int c = px[i];
        int d = Math.abs(Color.red(c) - Color.red(key)) + Math.abs(Color.green(c) - Color.green(key))
                + Math.abs(Color.blue(c) - Color.blue(key));
        if (d > 48) return top;
        seen[i] = true;
        stack[top] = i;
        return top + 1;
    }

    private static byte[] webp(Bitmap b, int quality) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.WEBP, quality, o);
        return o.toByteArray();
    }

    /** Smallest even-aligned rectangle covering every changed pixel, or null if identical. */
    private static int[] changed(int[] a, int[] b) {
        int x0 = SIZE, y0 = SIZE, x1 = -1, y1 = -1;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (a[y * SIZE + x] != b[y * SIZE + x]) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
            }
        }
        if (x1 < 0) return null;
        x0 &= ~1;
        y0 &= ~1;
        return new int[]{x0, y0, x1 - x0 + 1, y1 - y0 + 1};
    }

    /** Sharpest and smoothest first: {quality, keep every n-th picture}. */
    private static final int[][] PLANS = {{75, 1}, {55, 1}, {35, 1}, {35, 2}, {20, 2}, {20, 3}, {8, 3}, {5, 5}};

    /** Encodes a few pictures to predict which plan fits, instead of encoding everything over and over. */
    private static int choosePlan(List<Bitmap> frames) {
        int n = frames.size(), samples = Math.min(4, n);
        for (int p = 0; p < PLANS.length; p++) {
            long sum = 0;
            for (int i = 0; i < samples; i++)
                sum += webp(frames.get(i * (n - 1) / Math.max(1, samples - 1)), PLANS[p][0]).length;
            long kept = (n + PLANS[p][1] - 1) / PLANS[p][1];
            if (sum / samples * kept <= MAX_ANIM * 95L / 100) return p;
        }
        return PLANS.length - 1;
    }

    private static byte[] encodeAnimation(List<Bitmap> frames, List<Integer> durations, final int quality, int step,
                                          Progress progress) throws IOException {
        List<int[]> rects = new ArrayList<int[]>();
        List<Integer> times = new ArrayList<Integer>();
        List<Future<byte[]>> jobs = new ArrayList<Future<byte[]>>();
        List<byte[]> stills = new ArrayList<byte[]>();
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors())));
        try {
            int[] prev = null;
            int total = 0;
            for (int i = 0; i < frames.size() && total <= 9992; i += step) {
                int d = 0;
                for (int j = i; j < Math.min(i + step, frames.size()); j++) d += durations.get(j);
                d = Math.min(d, 10000 - total);
                total += d;
                final Bitmap frame = frames.get(i);
                int[] cur = new int[SIZE * SIZE];
                frame.getPixels(cur, 0, SIZE, 0, 0, SIZE, SIZE);
                final int[] r = prev == null ? new int[]{0, 0, SIZE, SIZE} : changed(prev, cur);
                prev = cur;
                if (r == null) {
                    times.set(times.size() - 1, times.get(times.size() - 1) + d);
                    continue;
                }
                rects.add(r);
                times.add(d);
                jobs.add(pool.submit(new Callable<byte[]>() {
                    public byte[] call() { return webp(Bitmap.createBitmap(frame, r[0], r[1], r[2], r[3]), quality); }
                }));
            }
            for (int i = 0; i < jobs.size(); i++) {
                stills.add(jobs.get(i).get());
                report(progress, 60 + 39 * (i + 1) / jobs.size());
            }
        } catch (InterruptedException e) {
            throw new Cancelled();
        } catch (ExecutionException e) {
            throw new IOException("Could not compress the sticker: " + e.getCause());
        } finally {
            pool.shutdownNow();
        }
        // A one-frame "animation" is not animated: split it so WhatsApp accepts it.
        if (stills.size() == 1) {
            int d = Math.max(16, times.get(0));
            times.set(0, d / 2);
            stills.add(webp(Bitmap.createBitmap(frames.get(0), 0, 0, 2, 2), 100));
            rects.add(new int[]{0, 0, 2, 2});
            times.add(d - d / 2);
        }
        return WebpMux.mux(SIZE, SIZE, stills, rects, times);
    }

    /** animatedPack forces an animated result, so stills can join an animated pack. */
    static byte[] convert(Source s, Options o, boolean animatedPack, Progress progress) throws IOException {
        List<Bitmap> frames = new ArrayList<Bitmap>();
        List<Integer> durations = new ArrayList<Integer>();
        decode(s, o, frames, durations, MAX_FRAMES, true, progress);
        if (!animatedPack) {
            for (int q = 95; q >= 5; q -= 10) {
                byte[] out = webp(frames.get(0), q);
                if (out.length <= MAX_STATIC) return out;
            }
            throw new IOException("Could not get this picture under 100 KB");
        }
        for (int p = choosePlan(frames); p < PLANS.length; p++) {
            byte[] out = encodeAnimation(frames, durations, PLANS[p][0], PLANS[p][1], progress);
            if (out.length <= MAX_ANIM) return out;
        }
        // Very busy clips: soften the pictures, which compresses far better, rather than give up.
        for (int side = 192; side >= 48; side /= 2) {
            List<Bitmap> softer = new ArrayList<Bitmap>();
            for (Bitmap b : frames)
                softer.add(Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(b, side, side, true), SIZE, SIZE, true));
            byte[] out = encodeAnimation(softer, durations, 10, 3, progress);
            if (out.length <= MAX_ANIM) return out;
        }
        throw new IOException("Too detailed to fit WhatsApp's 500 KB. Pick a shorter clip.");
    }

    static byte[] trayIcon(byte[] sticker) throws IOException {
        Reel r = Reel.of(sticker, SIZE);
        byte[] still = WebpMux.isAnimated(sticker) ? WebpMux.parse(sticker).frames.get(0).webp : sticker;
        Bitmap b = r != null ? r.opening() : BitmapFactory.decodeByteArray(still, 0, still.length);
        if (b == null) throw new IOException("Could not make the pack icon");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Bitmap.createScaledBitmap(b, 96, 96, true).compress(Bitmap.CompressFormat.PNG, 100, o);
        return o.toByteArray();
    }
}
