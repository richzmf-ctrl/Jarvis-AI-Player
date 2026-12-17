package com.zmf.ai.livingplayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** An ordered set of objectives produced from a prompt, a hero preset, or autonomously. */
public final class Mission {
    public enum Status { QUEUED, ACTIVE, PAUSED, COMPLETED, FAILED, CANCELLED }

    public String id = UUID.randomUUID().toString().substring(0, 8);
    public String title;
    public String prompt = "";
    public String heroId;
    public String source = "user";
    public List<Objective> objectives = new ArrayList<>();
    public int current;
    public Status status = Status.QUEUED;
    public long createdAt = System.currentTimeMillis();
    public long updatedAt = createdAt;
    /** When true the mission never "finishes": the agent keeps generating evolution objectives. */
    public boolean openEnded;

    public Mission() {}
    public Mission(String title) { this.title = title; }

    public Objective currentObjective() {
        while (current < objectives.size() && objectives.get(current).status == Objective.Status.DONE) current++;
        return current < objectives.size() ? objectives.get(current) : null;
    }

    public double progress() {
        if (objectives.isEmpty()) return 0;
        long done = objectives.stream().filter(o -> o.status == Objective.Status.DONE).count();
        return done / (double) objectives.size();
    }

    public boolean finished() { return currentObjective() == null && !openEnded; }
}
