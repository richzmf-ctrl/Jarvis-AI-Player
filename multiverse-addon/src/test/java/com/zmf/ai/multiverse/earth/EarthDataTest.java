package com.zmf.ai.multiverse.earth;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.*;

class EarthDataTest {
    @Test void projectionIsOneToOneAlongTheStandardParallelAndFitsTheWorld() {
        GeoProjection p = new GeoProjection(40);
        // one degree of latitude is ~111.195 km everywhere
        assertEquals(111_195, p.toZ(-1) - p.toZ(0), 1);
        // one degree of longitude at 40N is ~85.18 km on the real Earth, and on the map
        assertEquals(85_180, p.toX(1) - p.toX(0), 20);
        assertEquals(1.0, p.eastWestScaleAt(40), 1e-9);
        assertTrue(p.widthBlocks() < 59_999_968 && p.heightBlocks() < 59_999_968, "the whole planet fits inside the world border");
        assertEquals(-73.9857, p.lon(p.toX(-73.9857)), 1e-9);
        assertEquals(40.7484, p.lat(p.toZ(40.7484)), 1e-9);
    }

    static byte[] png(int w, int h, int[] rgb, int filter) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        for (int y = 0; y < h; y++) {
            raw.write(filter);
            int prevR = 0, prevG = 0, prevB = 0;
            for (int x = 0; x < w; x++) {
                int c = rgb[y * w + x], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (filter == 1) { raw.write(r - prevR); raw.write(g - prevG); raw.write(b - prevB); } else { raw.write(r); raw.write(g); raw.write(b); }
                prevR = r; prevG = g; prevB = b;
            }
        }
        Deflater d = new Deflater(); d.setInput(raw.toByteArray()); d.finish();
        byte[] buf = new byte[1 << 20]; int n = d.deflate(buf); d.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(out);
        o.writeLong(0x89504E470D0A1A0AL);
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream(); DataOutputStream ih = new DataOutputStream(ihdr);
        ih.writeInt(w); ih.writeInt(h); ih.write(8); ih.write(2); ih.write(0); ih.write(0); ih.write(0);
        chunk(o, "IHDR", ihdr.toByteArray());
        byte[] idat = new byte[n]; System.arraycopy(buf, 0, idat, 0, n);
        chunk(o, "IDAT", idat); chunk(o, "IEND", new byte[0]);
        return out.toByteArray();
    }
    static void chunk(DataOutputStream o, String type, byte[] data) throws IOException {
        o.writeInt(data.length); o.writeBytes(type); o.write(data);
        CRC32 c = new CRC32(); c.update(type.getBytes()); c.update(data); o.writeInt((int) c.getValue());
    }

    @Test void pngDecoderHandlesFilters() throws IOException {
        int[] px = new int[16 * 4];
        for (int i = 0; i < px.length; i++) px[i] = (i * 2654435761L % 0xFFFFFF > 0 ? (int) (i * 2654435761L % 0xFFFFFF) : 0);
        for (int f : new int[]{0, 1}) {
            Png p = Png.decode(png(16, 4, px, f));
            assertArrayEquals(px, p.rgb, "filter " + f);
        }
    }

    @Test void terrariumDecodesElevationFromACachedTile(@org.junit.jupiter.api.io.TempDir Path dir) throws IOException {
        // Terrarium encoding: metres = R*256 + G + B/256 - 32768. 8848 m -> R=162 G=144 B=0
        int[] px = new int[256 * 256];
        java.util.Arrays.fill(px, 162 << 16 | 144 << 8);
        int tx = Osm.tileX(86.925), ty = Osm.tileY(27.9881);
        Path f = dir.resolve("terrarium/15/" + tx + "/" + ty + ".png");
        Files.createDirectories(f.getParent());
        Files.write(f, png(256, 256, px, 1));
        Terrarium t = new Terrarium(dir);
        t.offline = true; // never touch the network in unit tests
        assertEquals(8848.0, t.elevation(27.9881, 86.925), 1e-3);
        assertTrue(Double.isNaN(t.elevation(0.5, 0.5)), "an uncached tile is unavailable offline, never invented");
        assertEquals(1, t.cacheHits.get());
    }

    @Test void overpassBuildingsAndRoadsAreParsedIntoBlockSpace() {
        GeoProjection p = new GeoProjection(40);
        Osm o = new Osm(Path.of("unused"), p);
        String json = "{\"elements\":[{\"type\":\"way\",\"id\":7,\"tags\":{\"building\":\"yes\",\"building:levels\":\"10\"},\"geometry\":[{\"lat\":40,\"lon\":-100},{\"lat\":40,\"lon\":-99.999},{\"lat\":40.001,\"lon\":-99.999},{\"lat\":40.001,\"lon\":-100},{\"lat\":40,\"lon\":-100}]},"
                + "{\"type\":\"way\",\"id\":8,\"tags\":{\"highway\":\"primary\"},\"geometry\":[{\"lat\":40,\"lon\":-100},{\"lat\":40.01,\"lon\":-100}]},"
                + "{\"type\":\"way\",\"id\":9,\"tags\":{\"natural\":\"water\"},\"geometry\":[{\"lat\":41,\"lon\":-100},{\"lat\":41,\"lon\":-99.99},{\"lat\":41.01,\"lon\":-99.99},{\"lat\":41,\"lon\":-100}]}]}";
        Osm.Tile t = o.parse(json);
        assertEquals(1, t.buildings().size()); assertEquals(1, t.roads().size()); assertEquals(1, t.water().size());
        Osm.Building b = t.buildings().get(0);
        assertEquals(34, b.heightM); // 10 levels * 3.2 m + 1.5 m
        assertEquals(85.2, b.maxX - b.minX, 0.5); // 0.001 deg of longitude at 40N
        assertTrue(Osm.inside(b.xs, b.zs, b.cx(), b.cz()));
        assertFalse(Osm.inside(b.xs, b.zs, b.maxX + 5, b.cz()));
        assertEquals(11, t.roads().get(0).width());
        assertEquals(0, Osm.distToPolyline(t.roads().get(0).xs(), t.roads().get(0).zs(), p.toX(-100), p.toZ(40.005), false), 1e-6);
    }
}
