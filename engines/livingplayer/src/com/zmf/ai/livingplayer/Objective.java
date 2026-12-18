package com.zmf.ai.livingplayer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A validated, executable gameplay objective. Language-model output and user prompts are
 * only ever turned into these - never into code.
 */
public final class Objective {
    public enum Type {
        OBTAIN, EQUIP_BEST, BECOME_HERO, BUILD, ESTABLISH_BASE, EXPLORE, FIND_STRUCTURE, GATHER_SUPPLIES,
        PREPARE_FOR, ASCEND, SURVIVE_NIGHT, FARM, UPGRADE, RETURN_TO_BASE, FOLLOW_PLAYER, STOP, WAIT
    }
    public enum Status { PENDING, ACTIVE, DONE, FAILED, BLOCKED }

    public Type type;
    public String title;
    public Map<String, String> args = new LinkedHashMap<>();
    public Status status = Status.PENDING;
    public String requirements = "";
    public String completion = "";
    public String onFailure = "";
    public String recovery = "";
    public int attempts;
    public int maxAttempts = 3;
    public String lastError = "";

    public Objective() {}
    public Objective(Type type, String title) { this.type = type; this.title = title; }
    public Objective arg(String k, Object v) { args.put(k, String.valueOf(v)); return this; }
    public String arg(String k) { return args.get(k); }
    public Objective spec(String req, String done, String fail, String recover) {
        requirements = req; completion = done; onFailure = fail; recovery = recover; return this;
    }

    @Override public String toString() { return type + " " + title + " " + args; }
}
