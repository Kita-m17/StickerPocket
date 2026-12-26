package com.stickerpocket.app;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.media.*;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**reads in a stretch of video in one forward pass -->> quicker than seeking per frame. */
final class Frames {
    interface Sink { void frame(Bitmap b, int slots) throws IOException; }

    /**
     *splits [startUs, startUs + lenUs) into n equal slots and hands over one picture per slot.
     * A low frame rate video repeats pictures, so a picture may cover about several slots.
     */
    static void read(File file, long startUs, long lenUs, int n, int maxSide, Sink sink) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(file.getPath());
            MediaFormat format = null;
            for (int i = 0; i < ex.getTrackCount() && format == null; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                if (f.getString(MediaFormat.KEY_MIME).startsWith("video/")) {
                    ex.selectTrack(i);
                    format = f;
                }
            }
            if (format == null) throw new IOException("There is no video in that file");
            int rotation = format.containsKey("rotation-degrees") ? format.getInteger("rotation-degrees") : 0;
            int height = format.getInteger(MediaFormat.KEY_HEIGHT);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();

            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MediaFormat out = format;
            Bitmap held = null;
            int heldFrom = 0;
            boolean fed = false, ended = false;
            long lastProgress = System.currentTimeMillis();

            while (!ended) {

                if (System.currentTimeMillis() - lastProgress > 8000) {
                    throw new IOException("The video decoder stopped");
                }

                if (!fed) {
                    int in = codec.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        int size = ex.readSampleData(codec.getInputBuffer(in), 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            fed = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }

                int o = codec.dequeueOutputBuffer(info, 5000);

                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    out = codec.getOutputFormat();
                }

                if (o < 0) continue;
                
                lastProgress = System.currentTimeMillis();
                ended = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                
                if (info.size > 0) {
                    int slot = slot(info.presentationTimeUs, startUs, lenUs, n);
                    
                    if (slot >= n) {    
                        ended = true;
                    } else if (slot >= 0 && (held == null || slot > heldFrom)) {
                        Image img = codec.getOutputImage(o);
                        if (img == null) throw new IOException("The decoder gave no picture");
                        Bitmap b;
                        try { b = bitmap(img, out, height, rotation, maxSide); } finally { img.close(); }
                        if (held != null) {
                            sink.frame(held, slot - heldFrom);
                            heldFrom = slot;
                        }
                        held = b;
                    }
                }

                codec.releaseOutputBuffer(o, false);
            }

            if (held == null) {
                throw new IOException("No pictures came out of that video");
            }

            sink.frame(held, n - heldFrom);
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (RuntimeException ignored) { }
                codec.release();
            }
            ex.release();
        }
    }

    /** Which slot a frame time falls in; -1 when it is before the start. */
    static int slot(long us, long startUs, long lenUs, int n) {
        if (us < startUs){
            return -1;
        }
        return (int) Math.min(n, (us - startUs) * n / Math.max(1, lenUs));
    }

    private static Bitmap bitmap(Image img, MediaFormat out, int height, int rotation, int maxSide) throws IOException {
        if (img.getFormat() != 35) throw new IOException("Unusual video format"); // YUV_420_888
        int transfer = out.containsKey("color-transfer") ? out.getInteger("color-transfer") : 3;
        if (transfer == 6 || transfer == 7) throw new IOException("HDR video"); // Android tone-maps it for us instead
        int standard = out.containsKey("color-standard") ? out.getInteger("color-standard") : 0;
        boolean bt709 = standard == 1 || standard == 0 && height >= 720;
        boolean full = out.containsKey("color-range") && out.getInteger("color-range") == 1;
        Image.Plane[] p = img.getPlanes();
        Rect c = img.getCropRect();
        int[] size = new int[2];
        int[] px = rgb(p[0].getBuffer(), p[0].getRowStride(), p[0].getPixelStride(),
                p[1].getBuffer(), p[2].getBuffer(), p[1].getRowStride(), p[1].getPixelStride(),
                c.left, c.top, c.width(), c.height(), rotation, maxSide, bt709, full, size);
        return Bitmap.createBitmap(px, size[0], size[1], Bitmap.Config.ARGB_8888);
    }

    /** Scales, rotates and converts a YUV 4:2:0 picture. size receives the output width and height. */
    static int[] rgb(ByteBuffer y, int yRow, int yPix, ByteBuffer u, ByteBuffer v, int cRow, int cPix, int left, int top, int w, int h, int rotation, int maxSide, boolean bt709, boolean full, int[] size) {
        float k = Math.max(1f, Math.max(w, h) / (float) maxSide);
        int sw = Math.max(1, Math.round(w / k)), sh = Math.max(1, Math.round(h / k));
        boolean turn = rotation == 90 || rotation == 270;
        int ow = turn ? sh : sw, oh = turn ? sw : sh;
        size[0] = ow;
        size[1] = oh;
        int[] out = new int[ow * oh];
        float rv = bt709 ? 1.5748f : 1.402f, gu = bt709 ? 0.1873f : 0.3441f, gv = bt709 ? 0.4681f : 0.7141f, bu = bt709 ? 1.8556f : 1.772f;
        float ys = full ? 1f : 255f / 219f, cs = full ? 1f : 255f / 224f;
        
        int y0 = full ? 0 : 16;
        int half = (int) (k / 2);

        for (int j = 0; j < sh; j++) {
            int sy = Math.min(h - 1, (int) (j * k)), sy2 = Math.min(h - 1, sy + half);

            for (int i = 0; i < sw; i++) {
                int sx = Math.min(w - 1, (int) (i * k)), sx2 = Math.min(w - 1, sx + half);
                int a = (top + sy) * yRow, b = (top + sy2) * yRow;
                int lum = ((y.get(a + (left + sx) * yPix) & 255) + (y.get(a + (left + sx2) * yPix) & 255) + (y.get(b + (left + sx) * yPix) & 255) + (y.get(b + (left + sx2) * yPix) & 255) + 2) / 4;
                int ci = ((top + sy) / 2) * cRow + ((left + sx) / 2) * cPix;
                
                float cb = ((u.get(ci) & 255) - 128) * cs, cr = ((v.get(ci) & 255) - 128) * cs;
                float l = (lum - y0) * ys;
                
                int rgb = 0xFF000000 | clamp(l + rv * cr) << 16 | clamp(l - gu * cb - gv * cr) << 8 | clamp(l + bu * cb);
                int ox, oy;
                
                if (rotation == 90) { ox = sh - 1 - j; oy = i; }
                else if (rotation == 180) { ox = sw - 1 - i; oy = sh - 1 - j; }
                else if (rotation == 270) { ox = j; oy = sw - 1 - i; }
                else { ox = i; oy = j; }
                out[oy * ow + ox] = rgb;
            }
        }
        return out;
    }

    private static int clamp(float f) { return f <= 0 ? 0 : f >= 255 ? 255 : (int) (f + 0.5f); }
}
