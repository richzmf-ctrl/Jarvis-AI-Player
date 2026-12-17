package com.zmf.ai.mod.task;

import com.zmf.ai.mod.Agent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Runs child tasks in order; fails as soon as one fails. */
public class Sequence extends Task {
    private final String label;
    protected final Deque<Task> queue = new ArrayDeque<>();
    protected Task current;

    public Sequence(String label, List<? extends Task> tasks) { this.label = label; queue.addAll(tasks); }

    @Override protected Status run(Agent a) {
        while (true) {
            if (current == null) {
                current = queue.poll();
                if (current == null) return Status.SUCCESS;
            }
            Status s = current.tick(a);
            if (s == Status.RUNNING) return s;
            current.stop(a);
            if (s == Status.FAILURE) { failure = current.describe() + ": " + current.failure(); current = null; return s; }
            current = null;
            return Status.RUNNING; // one child completion per tick
        }
    }

    @Override public String describe() { return current != null ? current.describe() : label; }
    @Override public void stop(Agent a) { if (current != null) current.stop(a); super.stop(a); }
}
