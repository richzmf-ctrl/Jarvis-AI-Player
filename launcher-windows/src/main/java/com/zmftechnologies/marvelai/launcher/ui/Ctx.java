package com.zmftechnologies.marvelai.launcher.ui;

import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.launcher.core.*;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Shared state handed to every launcher section. */
public final class Ctx {
	public final AppPaths paths;
	public final LauncherSettings settings;
	public final Presets presets;
	public final Consumer<String> log;
	public JFrame frame;
	public Runnable onDataChanged = () -> {};

	public Ctx(AppPaths paths, LauncherSettings settings, Presets presets, Consumer<String> log) {
		this.paths = paths; this.settings = settings; this.presets = presets; this.log = log;
	}

	public Path gameDir() { return paths.instanceDir(settings.instance); }
	public UniverseFiles files() { return new UniverseFiles(gameDir()); }
	public GameInstaller installer() { return new GameInstaller(paths, log); }

	public void saveSettings() {
		try { settings.save(paths.settingsFile()); } catch (Exception e) { log.accept("Could not save settings: " + e.getMessage()); }
	}

	/** Runs work off the UI thread, then delivers the result (or an error dialog) back on it. */
	public <T> void async(String what, Callable<T> work, Consumer<T> done) {
		log.accept(what + "…");
		Cursor old = frame == null ? null : frame.getCursor();
		if (frame != null) frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		new SwingWorker<T, Void>() {
			@Override protected T doInBackground() throws Exception { return work.call(); }
			@Override protected void done() {
				if (frame != null) frame.setCursor(old);
				try { done.accept(get()); }
				catch (Exception e) {
					Throwable c = e.getCause() != null ? e.getCause() : e;
					log.accept("Failed: " + c.getMessage());
					error(what + " failed", c.getMessage());
				}
			}
		}.execute();
	}

	public void info(String title, String msg) { JOptionPane.showMessageDialog(frame, wrap(msg), title, JOptionPane.INFORMATION_MESSAGE); }
	public void error(String title, String msg) { JOptionPane.showMessageDialog(frame, wrap(msg), title, JOptionPane.ERROR_MESSAGE); }
	public boolean confirm(String title, String msg) {
		return JOptionPane.showConfirmDialog(frame, wrap(msg), title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
	}
	private static Object wrap(String s) { return "<html><div style='width:420px'>" + (s == null ? "" : s.replace("\n", "<br>")) + "</div></html>"; }

	/** Install or update the profile, then open the official Minecraft Launcher. */
	public void play(Runnable before) {
		async("Preparing Minecraft: Marvel AI", () -> {
			if (before != null) before.run();
			installer().install(settings.instance, settings.minecraftVersion, BuildInfo.LOADER, BuildInfo.FABRIC_API, settings.presetOrRecommended());
			return LaunchService.openOfficialLauncher();
		}, msg -> {
			log.accept(msg);
			info("Ready to play", "The official Minecraft Launcher is opening.\n\n1. Sign in with your Microsoft account if asked.\n2. Choose the profile \""
					+ GameInstaller.profileName(settings.instance) + "\" next to the Play button.\n3. Press Play.\n\nMinecraft " + settings.minecraftVersion
					+ " and Fabric are downloaded by the official launcher the first time.");
		});
	}
}
