package com.zmf.ai.livingplayer;

public enum ControlMode {
    /** User controls everything; AI only observes and remembers. */
    MANUAL(false, false),
    /** User controls; AI recommends actions, equipment and strategies. */
    ASSISTANT(false, true),
    /** AI performs selected tasks; user keeps movement and other controls between tasks. */
    SHARED(true, true),
    /** AI controls the whole character and generates its own objectives. */
    AUTONOMOUS(true, true),
    /** Autonomous play with a cinematic camera for observing. */
    CINEMATIC(true, true);

    public final boolean aiControlsInput;
    public final boolean aiAdvises;
    ControlMode(boolean c, boolean a) { aiControlsInput = c; aiAdvises = a; }

    public static ControlMode parse(String s) {
        for (ControlMode m : values()) if (m.name().equalsIgnoreCase(s.trim())) return m;
        String t = s.toLowerCase();
        if (t.startsWith("auto")) return AUTONOMOUS;
        if (t.startsWith("assist")) return ASSISTANT;
        if (t.startsWith("cine") || t.startsWith("observ") || t.startsWith("watch")) return CINEMATIC;
        if (t.startsWith("share")) return SHARED;
        return MANUAL;
    }
}
