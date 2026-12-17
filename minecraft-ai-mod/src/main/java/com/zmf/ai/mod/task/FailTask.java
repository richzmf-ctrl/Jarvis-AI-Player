package com.zmf.ai.mod.task;

import com.zmf.ai.mod.Agent;

/** Reports an honest limitation instead of pretending a capability exists. */
public final class FailTask extends Task {
    private final String label;
    public FailTask(String label, String why) { this.label = label; this.failure = why; }
    @Override public String describe() { return label; }
    @Override protected Status run(Agent a) { return Status.FAILURE; }
}
