package com.zmftechnologies.marvelai.launcher;

import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.launcher.core.AppPaths;
import com.zmftechnologies.marvelai.launcher.core.BuildInfo;
import com.zmftechnologies.marvelai.launcher.core.LauncherSettings;
import com.zmftechnologies.marvelai.launcher.ui.Ctx;
import com.zmftechnologies.marvelai.launcher.ui.MainWindow;
import com.zmftechnologies.marvelai.launcher.ui.Theme;

import javax.swing.*;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;

/** Entry point of the Minecraft: Marvel AI Windows launcher. */
public final class LauncherApp {
	private LauncherApp() {}

	public static void main(String[] args) throws Exception {
		AppPaths paths = AppPaths.detect();
		Files.createDirectories(paths.logsDir());
		var logFile = paths.logsDir().resolve("launcher.log");
		Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
			StringWriter sw = new StringWriter();
			e.printStackTrace(new PrintWriter(sw));
			append(logFile, "CRASH " + LocalDateTime.now() + " on " + t.getName() + "\n" + sw);
			SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null,
					"Something went wrong: " + e + "\nDetails were written to " + logFile, BuildInfo.PRODUCT, JOptionPane.ERROR_MESSAGE));
		});
		if (args.length > 0 && args[0].equals("--self-test")) { selfTest(paths); return; }
		Presets presets = Presets.fromClasspath();
		LauncherSettings settings = LauncherSettings.load(paths.settingsFile());
		SwingUtilities.invokeLater(() -> {
			Theme.install();
			MainWindow[] win = new MainWindow[1];
			Ctx ctx = new Ctx(paths, settings, presets, line -> {
				append(logFile, LocalDateTime.now() + "  " + line + "\n");
				if (win[0] != null) win[0].log(line);
			});
			win[0] = new MainWindow(ctx);
			win[0].setVisible(true);
			ctx.log.accept(BuildInfo.PRODUCT + " " + BuildInfo.VERSION + " — data in " + paths.dataDir);
		});
	}

	/** Headless check used by CI: presets load and paths resolve. */
	static void selfTest(AppPaths paths) throws Exception {
		Presets p = Presets.fromClasspath();
		System.out.println("Minecraft: Marvel AI launcher " + BuildInfo.VERSION + " self-test");
		System.out.println("powers=" + p.powers().size() + " heroes=" + p.heroes().size() + " templates=" + p.templates().size());
		System.out.println("appDir=" + paths.appDir + " dataDir=" + paths.dataDir + " minecraftDir=" + paths.minecraftDir);
		if (p.powers().size() != 30 || p.heroes().size() != 11) throw new IllegalStateException("preset data incomplete");
		System.out.println("OK");
	}

	private static synchronized void append(java.nio.file.Path f, String s) {
		try { Files.writeString(f, s, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (Exception ignored) { }
	}
}
