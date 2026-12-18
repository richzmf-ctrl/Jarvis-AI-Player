package com.zmf.ai.multiverse.earth;

/**
 * Earth-Prime's map projection: equirectangular, 1 block = 1 metre along the standard parallel.
 * With the default standard parallel of 40 degrees, distances are true 1:1 at mid latitudes
 * (New York, Madrid, Beijing); the whole planet spans about 30.7 million blocks east-west and
 * 20 million north-south, which fits inside Minecraft's 60-million-block world.
 * East-west distances are stretched toward the poles and shrunk toward the equator (a property
 * of every flat map); north-south distances are exact everywhere.
 */
public record GeoProjection(double standardParallel) {
    public static final double EARTH_RADIUS_M = 6_371_008.8;
    public static final double METRES_PER_DEGREE = Math.PI * EARTH_RADIUS_M / 180.0;

    double xScale() { return METRES_PER_DEGREE * Math.cos(Math.toRadians(standardParallel)); }

    public double toX(double lon) { return lon * xScale(); }
    public double toZ(double lat) { return -lat * METRES_PER_DEGREE; }
    public double lon(double x) { return x / xScale(); }
    public double lat(double z) { return -z / METRES_PER_DEGREE; }

    /** Block span of the whole planet, east-west and north-south. */
    public double widthBlocks() { return 360 * xScale(); }
    public double heightBlocks() { return 180 * METRES_PER_DEGREE; }

    /** True scale factor east-west at a latitude (1.0 means exactly 1 block per metre). */
    public double eastWestScaleAt(double lat) { return Math.cos(Math.toRadians(standardParallel)) / Math.cos(Math.toRadians(lat)); }
}
