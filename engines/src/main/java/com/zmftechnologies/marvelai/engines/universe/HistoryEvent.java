package com.zmftechnologies.marvelai.engines.universe;

/** ZMF UniverseDNA — one recorded, real event in a universe's history. */
public record HistoryEvent(long epochMillis, long gameTime, String type, String actor, String text) {}
