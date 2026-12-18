package com.zmftechnologies.marvelai.util;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.IntPredicate;

/** Server-thread tick scheduler for multi-tick cinematic sequences and projectiles. */
public final class Scheduler {
	private static final List<Task> TASKS = new ArrayList<>();
	private static final List<Task> PENDING = new ArrayList<>();

	private static final class Task {
		int age; final int delay; final int maxTicks; final IntPredicate body;
		Task(int delay, int maxTicks, IntPredicate body) { this.delay = delay; this.maxTicks = maxTicks; this.body = body; }
	}

	/** Runs {@code body(tick)} every tick after {@code delay} until it returns false or maxTicks elapse. */
	public static void repeat(int delay, int maxTicks, IntPredicate body) { PENDING.add(new Task(delay, maxTicks, body)); }

	public static void later(int delay, Runnable r) { repeat(delay, 1, t -> { r.run(); return false; }); }

	public static void tick() {
		TASKS.addAll(PENDING);
		PENDING.clear();
		Iterator<Task> it = TASKS.iterator();
		while (it.hasNext()) {
			Task t = it.next();
			if (t.age++ < t.delay) continue;
			int step = t.age - t.delay - 1;
			boolean keep;
			try { keep = t.body.test(step); } catch (RuntimeException e) { keep = false; }
			if (!keep || step + 1 >= t.maxTicks) it.remove();
		}
	}

	public static void clear() { TASKS.clear(); PENDING.clear(); }
}
