package com.zmftechnologies.marvelai.launcher.core;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.atomic.AtomicLong;

/** Host facts used by the Performance Center and Storage report (measured, never estimated). */
public final class SystemInfo {
	private SystemInfo() {}

	public static long totalRamBytes() {
		if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) return os.getTotalMemorySize();
		return -1;
	}

	public static long freeRamBytes() {
		if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) return os.getFreeMemorySize();
		return -1;
	}

	public static double cpuLoad() {
		if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) return os.getCpuLoad();
		return -1;
	}

	public static int cpuThreads() { return Runtime.getRuntime().availableProcessors(); }

	public static long freeDiskBytes(Path p) {
		try {
			Path existing = p;
			while (existing != null && !Files.exists(existing)) existing = existing.getParent();
			return existing == null ? -1 : Files.getFileStore(existing).getUsableSpace();
		} catch (IOException e) { return -1; }
	}

	public static long folderSize(Path dir) {
		if (!Files.exists(dir)) return 0;
		AtomicLong total = new AtomicLong();
		try {
			Files.walkFileTree(dir, new SimpleFileVisitor<>() {
				@Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) { total.addAndGet(a.size()); return FileVisitResult.CONTINUE; }
				@Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }
			});
		} catch (IOException ignored) { }
		return total.get();
	}

	public static String human(long bytes) {
		if (bytes < 0) return "unknown";
		String[] u = {"B", "KB", "MB", "GB", "TB"};
		double v = bytes; int i = 0;
		while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
		return String.format(java.util.Locale.ROOT, i == 0 ? "%.0f %s" : "%.1f %s", v, u[i]);
	}
}
