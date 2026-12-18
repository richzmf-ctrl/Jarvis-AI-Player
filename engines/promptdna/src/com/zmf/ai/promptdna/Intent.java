package com.zmf.ai.promptdna;

import java.util.LinkedHashMap;
import java.util.Map;

/** A structured interpretation of (part of) a prompt. Only these types can ever be executed. */
public final class Intent {
    public enum Type {
        BECOME_HERO, BUILD, OBTAIN, OBTAIN_BEST, UPGRADE, ESTABLISH_BASE, FIND_STRUCTURE, GATHER_SUPPLIES,
        PREPARE_FOR, RESUME, SURPRISE, STOP, SET_MODE, STATUS, EXPLORE, ASCEND, UNKNOWN
    }

    public Type type;
    public Map<String, String> args = new LinkedHashMap<>();
    public double confidence = 1.0;
    public String matched = "";

    public Intent() {}
    public Intent(Type t) { type = t; }
    public Intent arg(String k, Object v) { args.put(k, String.valueOf(v)); return this; }
    public String arg(String k) { return args.get(k); }

    @Override public String toString() { return type + " " + args; }
}
