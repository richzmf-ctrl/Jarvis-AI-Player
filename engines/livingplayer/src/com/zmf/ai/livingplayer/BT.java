package com.zmf.ai.livingplayer;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** Minimal behaviour-tree toolkit used by the survival reflex layer. */
public final class BT {
    private BT() {}

    public enum Status { SUCCESS, FAILURE, RUNNING }

    /** Shared memory between nodes for one agent. */
    public static final class Blackboard extends java.util.HashMap<String, Object> {
        @SuppressWarnings("unchecked") public <T> T get(String k, T def) { Object v = super.get(k); return v == null ? def : (T) v; }
        public long tick;
    }

    public interface Node { Status tick(Blackboard bb); default String name() { return getClass().getSimpleName(); } }

    public static Node sequence(String name, Node... kids) {
        return new Node() {
            public Status tick(Blackboard bb) {
                for (Node k : kids) { Status s = k.tick(bb); if (s != Status.SUCCESS) return s; }
                return Status.SUCCESS;
            }
            public String name() { return name; }
        };
    }

    public static Node selector(String name, Node... kids) {
        return new Node() {
            public Status tick(Blackboard bb) {
                for (Node k : kids) {
                    Status s = k.tick(bb);
                    if (s != Status.FAILURE) { bb.put("bt.active", k.name()); return s; }
                }
                return Status.FAILURE;
            }
            public String name() { return name; }
        };
    }

    public static Node condition(String name, Predicate<Blackboard> p) {
        return new Node() {
            public Status tick(Blackboard bb) { return p.test(bb) ? Status.SUCCESS : Status.FAILURE; }
            public String name() { return name; }
        };
    }

    public static Node action(String name, Function<Blackboard, Status> f) {
        return new Node() {
            public Status tick(Blackboard bb) { return f.apply(bb); }
            public String name() { return name; }
        };
    }

    public static Node inverter(Node n) {
        return new Node() {
            public Status tick(Blackboard bb) {
                Status s = n.tick(bb);
                return s == Status.RUNNING ? s : s == Status.SUCCESS ? Status.FAILURE : Status.SUCCESS;
            }
            public String name() { return "not " + n.name(); }
        };
    }

    /** Fails for `ticks` after the child last succeeded. */
    public static Node cooldown(Node n, long ticks) {
        long[] last = {Long.MIN_VALUE / 2};
        return new Node() {
            public Status tick(Blackboard bb) {
                if (bb.tick - last[0] < ticks) return Status.FAILURE;
                Status s = n.tick(bb);
                if (s == Status.SUCCESS) last[0] = bb.tick;
                return s;
            }
            public String name() { return n.name(); }
        };
    }

    public static Node guarded(String name, Predicate<Blackboard> guard, Node body) {
        return sequence(name, condition(name + "?", guard), body);
    }

    @SafeVarargs public static <T> List<T> list(T... t) { return List.of(t); }
    public static Map<String, Object> map() { return new java.util.HashMap<>(); }
}
