package com.zmf.ai.livingplayer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Ring buffer of "what the AI is doing and why", shown on the dashboard and HUD. */
public final class ActivityFeed {
    public record Entry(long time, String category, String message) {}

    private final Deque<Entry> entries = new ArrayDeque<>();
    private final int capacity;
    private String lastMessage = "";

    public ActivityFeed(int capacity) { this.capacity = capacity; }

    public synchronized void log(String category, String message) {
        if (message.equals(lastMessage)) return;
        lastMessage = message;
        entries.addFirst(new Entry(System.currentTimeMillis(), category, message));
        while (entries.size() > capacity) entries.removeLast();
    }

    public synchronized List<Entry> recent(int n) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) { if (out.size() >= n) break; out.add(e); }
        return out;
    }
}
