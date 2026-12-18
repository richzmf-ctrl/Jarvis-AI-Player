package com.zmftechnologies.marvelai.launcher.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Storage report, world backups with a retention limit, and cleanup of disposable files only (old logs, crash
 * reports, launcher caches). Worlds and universe saves are never deleted by cleanup.
 */
public final class StorageService {
	private final AppPaths paths;
	private final Path gameDir;

	public StorageService(AppPaths paths, Path gameDir) { this.paths = paths; this.gameDir = gameDir; }

	public Path backupsDir() { return paths.dataDir.resolve("backups"); }

	public record Line(String label, Path dir, long bytes) {}

	public List<Line> report() {
		List<Line> l = new ArrayList<>();
		for (String[] e : new String[][]{{"Worlds (saves)", "saves"}, {"Mods", "mods"}, {"Resource packs", "resourcepacks"},
				{"Shader packs", "shaderpacks"}, {"Logs", "logs"}, {"Crash reports", "crash-reports"}, {"Screenshots", "screenshots"},
				{"Marvel AI config", "zmf-marvel"}}) {
			Path d = gameDir.resolve(e[1]);
			l.add(new Line(e[0], d, SystemInfo.folderSize(d)));
		}
		l.add(new Line("World backups", backupsDir(), SystemInfo.folderSize(backupsDir())));
		l.add(new Line("Optional local AI models", paths.dataDir.resolve("models"), SystemInfo.folderSize(paths.dataDir.resolve("models"))));
		l.add(new Line("Shared Minecraft assets (official launcher)", paths.minecraftDir.resolve("assets"), SystemInfo.folderSize(paths.minecraftDir.resolve("assets"))));
		return l;
	}

	/** Zips a world folder into backups\, then deletes the oldest backups of that world beyond {@code keep}. */
	public Path backupWorld(Path worldDir, int keep) throws IOException {
		String world = worldDir.getFileName().toString();
		String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
		Path zip = backupsDir().resolve(world + "-" + stamp + ".zip");
		Files.createDirectories(zip.getParent());
		try (OutputStream os = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(os)) {
			Files.walkFileTree(worldDir, new SimpleFileVisitor<>() {
				@Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
					if (f.getFileName().toString().equals("session.lock")) return FileVisitResult.CONTINUE;  // held by a running game
					z.putNextEntry(new ZipEntry(world + "/" + worldDir.relativize(f).toString().replace('\\', '/')));
					Files.copy(f, z);
					z.closeEntry();
					return FileVisitResult.CONTINUE;
				}
			});
		}
		try (Stream<Path> s = Files.list(backupsDir())) {
			List<Path> mine = s.filter(p -> p.getFileName().toString().startsWith(world + "-") && p.toString().endsWith(".zip"))
					.sorted(Comparator.comparing(Path::getFileName).reversed()).toList();
			for (int i = Math.max(1, keep); i < mine.size(); i++) Files.deleteIfExists(mine.get(i));
		}
		return zip;
	}

	/** Deletes logs and crash reports older than {@code days}. Returns bytes freed. */
	public long cleanup(int days) throws IOException {
		long cutoff = System.currentTimeMillis() - days * 86_400_000L, freed = 0;
		for (String d : List.of("logs", "crash-reports")) {
			Path dir = gameDir.resolve(d);
			if (!Files.isDirectory(dir)) continue;
			try (Stream<Path> s = Files.list(dir)) {
				for (Path p : s.filter(Files::isRegularFile).toList()) {
					String n = p.getFileName().toString();
					if (n.equals("latest.log") || n.equals("debug.log")) continue;
					if (Files.getLastModifiedTime(p).toMillis() < cutoff) { freed += Files.size(p); Files.delete(p); }
				}
			}
		}
		return freed;
	}
}
