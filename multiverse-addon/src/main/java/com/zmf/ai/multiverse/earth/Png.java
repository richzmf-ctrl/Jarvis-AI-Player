package com.zmf.ai.multiverse.earth;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Minimal PNG decoder for 8-bit RGB/RGBA, non-interlaced images (the format of Terrarium
 * elevation tiles). Self-contained so it works on any Java runtime, including the iOS one,
 * without java.desktop/ImageIO.
 */
public final class Png {
    public final int width, height;
    /** Packed 0xRRGGBB per pixel, row-major. */
    public final int[] rgb;

    private Png(int w, int h, int[] rgb) { this.width = w; this.height = h; this.rgb = rgb; }

    public static Png decode(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data);
        if (b.getLong() != 0x89504E470D0A1A0AL) throw new IOException("not a PNG");
        int w = 0, h = 0, depth = 0, color = 0, interlace = 0;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (b.remaining() >= 12) {
            int len = b.getInt();
            int type = b.getInt();
            if (len < 0 || len > b.remaining() - 4) throw new IOException("truncated PNG chunk");
            int start = b.position();
            if (type == 0x49484452) { // IHDR
                w = b.getInt(); h = b.getInt(); depth = b.get() & 0xff; color = b.get() & 0xff; b.get(); b.get(); interlace = b.get() & 0xff;
            } else if (type == 0x49444154) { // IDAT
                idat.write(data, start, len);
            } else if (type == 0x49454E44) { // IEND
                break;
            }
            b.position(start + len + 4); // skip data and CRC
        }
        if (depth != 8 || (color != 2 && color != 6) || interlace != 0) throw new IOException("unsupported PNG (depth " + depth + ", color " + color + ", interlace " + interlace + ")");
        int bpp = color == 6 ? 4 : 3, stride = w * bpp;
        byte[] raw = new byte[(stride + 1) * h];
        Inflater inf = new Inflater();
        inf.setInput(idat.toByteArray());
        try {
            int n = 0;
            while (n < raw.length && !inf.finished()) {
                int r = inf.inflate(raw, n, raw.length - n);
                if (r == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                n += r;
            }
            if (n < raw.length) throw new IOException("PNG data too short");
        } catch (DataFormatException e) {
            throw new IOException("bad PNG data", e);
        } finally { inf.end(); }
        byte[] prev = new byte[stride], cur = new byte[stride];
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int filter = raw[y * (stride + 1)] & 0xff;
            System.arraycopy(raw, y * (stride + 1) + 1, cur, 0, stride);
            for (int i = 0; i < stride; i++) {
                int a = i >= bpp ? cur[i - bpp] & 0xff : 0, up = prev[i] & 0xff, c = i >= bpp ? prev[i - bpp] & 0xff : 0;
                int v = cur[i] & 0xff;
                switch (filter) {
                    case 0 -> {}
                    case 1 -> v += a;
                    case 2 -> v += up;
                    case 3 -> v += (a + up) >>> 1;
                    case 4 -> { int p = a + up - c, pa = Math.abs(p - a), pb = Math.abs(p - up), pc = Math.abs(p - c); v += pa <= pb && pa <= pc ? a : pb <= pc ? up : c; }
                    default -> throw new IOException("bad PNG filter " + filter);
                }
                cur[i] = (byte) v;
            }
            for (int x = 0; x < w; x++) { int o = x * bpp; out[y * w + x] = (cur[o] & 0xff) << 16 | (cur[o + 1] & 0xff) << 8 | cur[o + 2] & 0xff; }
            byte[] t = prev; prev = cur; cur = t;
        }
        return new Png(w, h, out);
    }
}
