package com.stickerpocket.app;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Minimal animated WebP reader/writer. Plain Java so it can be tested off-device. */
final class WebpMux {
    static final class Frame {
        int x, y, w, h, duration;
        boolean blend, dispose;
        byte[] webp; // a standalone still WebP of this frame
    }
    static final class Anim {
        int width, height;
        final List<Frame> frames = new ArrayList<Frame>();
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 255) | (b[o + 1] & 255) << 8 | (b[o + 2] & 255) << 16 | (b[o + 3] & 255) << 24;
    }
    private static int le24(byte[] b, int o) {
        return (b[o] & 255) | (b[o + 1] & 255) << 8 | (b[o + 2] & 255) << 16;
    }
    private static void put(ByteArrayOutputStream o, int v, int bytes) {
        for (int i = 0; i < bytes; i++) o.write((v >>> (8 * i)) & 255);
    }
    private static String tag(byte[] b, int o) {
        return new String(new char[]{(char) b[o], (char) b[o + 1], (char) b[o + 2], (char) b[o + 3]});
    }
    private static void chunk(ByteArrayOutputStream o, String id, byte[] data) {
        for (int i = 0; i < 4; i++) o.write(id.charAt(i));
        put(o, data.length, 4);
        o.write(data, 0, data.length);
        if ((data.length & 1) == 1) o.write(0);
    }

    /** Copies the image chunks (ALPH, VP8, VP8L) found in [from, to). */
    private static byte[] imageChunks(byte[] b, int from, int to) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int p = from;
        while (p + 8 <= to) {
            String id = tag(b, p);
            int n = le32(b, p + 4);
            if (n < 0 || n > to - p - 8) break;
            if (id.equals("ALPH") || id.equals("VP8 ") || id.equals("VP8L")) {
                byte[] d = new byte[n];
                System.arraycopy(b, p + 8, d, 0, n);
                chunk(out, id, d);
            }
            p += 8 + n + (n & 1);
        }
        return out.toByteArray();
    }

    private static byte[] riff(byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write('R'); o.write('I'); o.write('F'); o.write('F');
        put(o, body.length + 4, 4);
        o.write('W'); o.write('E'); o.write('B'); o.write('P');
        o.write(body, 0, body.length);
        return o.toByteArray();
    }

    private static byte[] vp8x(int flags, int w, int h) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        put(o, flags, 4);
        put(o, w - 1, 3);
        put(o, h - 1, 3);
        return o.toByteArray();
    }

    /** stills[i] is a still WebP placed at (xs[i], ys[i]); offsets must be even. */
    static byte[] mux(int width, int height, List<byte[]> stills, List<int[]> rects, List<Integer> durations) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        chunk(body, "VP8X", vp8x(0x12, width, height)); // animation + alpha
        chunk(body, "ANIM", new byte[6]);               // transparent background, loop forever
        for (int i = 0; i < stills.size(); i++) {
            byte[] still = stills.get(i);
            int[] r = rects.get(i); // x, y, w, h
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            put(f, r[0] / 2, 3);
            put(f, r[1] / 2, 3);
            put(f, r[2] - 1, 3);
            put(f, r[3] - 1, 3);
            put(f, durations.get(i), 3);
            f.write(2); // overwrite the rectangle, do not dispose
            byte[] img = imageChunks(still, 12, still.length);
            f.write(img, 0, img.length);
            chunk(body, "ANMF", f.toByteArray());
        }
        return riff(body.toByteArray());
    }

    static boolean isAnimated(byte[] b) {
        return b.length > 30 && tag(b, 0).equals("RIFF") && tag(b, 8).equals("WEBP")
                && tag(b, 12).equals("VP8X") && (b[20] & 2) != 0;
    }

    static Anim parse(byte[] b) {
        Anim a = new Anim();
        a.width = le24(b, 24) + 1;
        a.height = le24(b, 27) + 1;
        int p = 12;
        while (p + 8 <= b.length) {
            String id = tag(b, p);
            int n = le32(b, p + 4);
            if (n < 0 || n > b.length - p - 8) break;
            if (id.equals("ANMF") && n > 16) {
                int d = p + 8;
                Frame f = new Frame();
                f.x = le24(b, d) * 2;
                f.y = le24(b, d + 3) * 2;
                f.w = le24(b, d + 6) + 1;
                f.h = le24(b, d + 9) + 1;
                f.duration = le24(b, d + 12);
                f.blend = (b[d + 15] & 2) == 0;
                f.dispose = (b[d + 15] & 1) != 0;
                byte[] img = imageChunks(b, d + 16, d + n);
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                if (img.length > 4 && tag(img, 0).equals("ALPH")) chunk(body, "VP8X", vp8x(0x10, f.w, f.h));
                body.write(img, 0, img.length);
                f.webp = riff(body.toByteArray());
                a.frames.add(f);
            }
            p += 8 + n + (n & 1);
        }
        return a;
    }
}
