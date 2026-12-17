package com.zmf.ai.mod.task;

import com.zmf.ai.mod.Agent;

/** A validated gameplay action executed one client tick at a time. */
public abstract class Task {
    public enum Status { RUNNING, SUCCESS, FAILURE }

    protected String failure = "";
    protected int ticks;

    public final Status tick(Agent a) {
        ticks++;
        try {
            return run(a);
        } catch (RuntimeException e) {
            failure = "error: " + e;
            return Status.FAILURE;
        }
    }

    protected abstract Status run(Agent a);
    public abstract String describe();
    public String failure() { return failure; }
    /** Called when the task is interrupted or finished; must release anything it holds. */
    public void stop(Agent a) { a.input.clearAll(); }

    protected Status fail(String why) { failure = why; return Status.FAILURE; }
}
