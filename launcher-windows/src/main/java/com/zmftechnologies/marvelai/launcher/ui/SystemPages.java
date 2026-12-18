package com.zmftechnologies.marvelai.launcher.ui;

import com.zmftechnologies.marvelai.engines.universe.RuntimeSettings;
import com.zmftechnologies.marvelai.launcher.core.*;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.zmftechnologies.marvelai.launcher.ui.CharacterPages.model;

/** Mod Manager, Shader Manager, Performance Center, Settings, Updates. */
final class SystemPages {
	private SystemPages() {}

	static JButton openButton(Ctx ctx, String label, Path dir) {
		JButton b = Theme.button(label);
		b.addActionListener(e -> { try { LaunchService.openFolder(dir); } catch (Exception ex) { ctx.error("Open folder", ex.getMessage()); } });
		return b;
	}

	static Path choose(Ctx ctx, String desc, String... ext) {
		JFileChooser fc = new JFileChooser();
		fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(desc, ext));
		return fc.showOpenDialog(ctx.frame) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile().toPath() : null;
	}

	// ------------------------------------------------------------------ 18. Mod Manager
	static final class Mods extends Page {
		Mods(Ctx c) { super(c, "Mod Manager", "Fabric mods in this instance. Disabling renames the file to .jar.disabled; nothing is deleted."); }

		@Override protected void build() {
			ModService ms = new ModService(ctx.gameDir());
			List<ModService.ModInfo> mods = ms.mods();
			DefaultTableModel m = model("Mod", "Id", "Version", "Minecraft " + ctx.settings.minecraftVersion, "Enabled", "File");
			for (var x : mods) m.addRow(new Object[]{x.name(), x.id(), x.version(), x.compatibility(ctx.settings.minecraftVersion), x.enabled() ? "yes" : "no", x.file().getFileName().toString()});
			JTable t = Theme.table(m);
			add(tableBox(t, 320));
			if (mods.isEmpty()) add(Theme.subtitle("No mods yet — press Play once to install the Marvel runtime and Fabric API."));
			JButton toggle = Theme.button("Enable / disable selected");
			toggle.addActionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) return;
				var x = mods.get(t.convertRowIndexToModel(r));
				try { ms.setEnabled(x, !x.enabled()); refresh(); } catch (Exception ex) { ctx.error("Mod Manager", ex.getMessage()); }
			});
			JButton addMod = Theme.button("Add mod (.jar)…");
			addMod.addActionListener(e -> {
				Path p = choose(ctx, "Fabric mod", "jar");
				if (p == null) return;
				try { ms.addFile(p, ms.modsDir()); refresh(); } catch (Exception ex) { ctx.error("Add mod", ex.getMessage()); }
			});
			JButton rp = Theme.button("Add resource pack (.zip)…");
			rp.addActionListener(e -> {
				Path p = choose(ctx, "Resource pack", "zip");
				if (p == null) return;
				try { ms.addFile(p, ms.resourcePackDir()); ctx.info("Resource pack added", "Enable it in Minecraft: Options → Resource Packs."); } catch (Exception ex) { ctx.error("Add pack", ex.getMessage()); }
			});
			add(row(toggle, addMod, rp, openButton(ctx, "Open mods folder", ms.modsDir()), openButton(ctx, "Open resource packs", ms.resourcePackDir())));
			add(Theme.subtitle("Only add mods from sources you trust. Mods that require another Minecraft version are flagged above and will stop the game from starting."));
		}
	}

	// ------------------------------------------------------------------ 19. Shader Manager
	static final class Shaders extends Page {
		Shaders(Ctx c) { super(c, "Shader Manager", "Shader packs for this instance. They need the Iris mod for Minecraft " + BuildInfo.MINECRAFT + ", which is not bundled."); }

		@Override protected void build() {
			ModService ms = new ModService(ctx.gameDir());
			add(Theme.subtitle("Iris: " + (ms.shaderLoaderInstalled() ? "installed" : "not installed — download Iris for " + ctx.settings.minecraftVersion + " from its official page and add it in Mod Manager.")
					+ " On a GT 1030 shaders cost a lot of performance; Performance or Potato presets are recommended without shaders."));
			DefaultTableModel m = model("Shader pack", "Size");
			for (Path p : ms.list(ms.shaderDir(), ".zip")) m.addRow(new Object[]{p.getFileName().toString(), SystemInfo.human(SystemInfo.folderSize(p))});
			add(tableBox(Theme.table(m), 240));
			JButton addS = Theme.button("Add shader pack (.zip)…");
			addS.addActionListener(e -> {
				Path p = choose(ctx, "Shader pack", "zip");
				if (p == null) return;
				try { ms.addFile(p, ms.shaderDir()); refresh(); } catch (Exception ex) { ctx.error("Add shader", ex.getMessage()); }
			});
			JButton iris = Theme.button("Iris website");
			iris.addActionListener(e -> { try { LaunchService.openUrl("https://irisshaders.dev/"); } catch (Exception ex) { ctx.error("Open", ex.getMessage()); } });
			add(row(addS, openButton(ctx, "Open shaderpacks folder", ms.shaderDir()), iris));
		}
	}

	// ------------------------------------------------------------------ 20. Performance Center
	static final class PerformanceCenter extends Page {
		PerformanceCenter(Ctx c) { super(c, "Performance Center", "Presets change real settings: Minecraft's memory, its video options and the Marvel runtime's AI and effect workload."); }

		@Override protected void build() {
			long ram = SystemInfo.totalRamBytes();
			JPanel card = Theme.card();
			card.setLayout(new GridLayout(0, 1, 0, 3));
			card.add(PlayPages.Home.line("Installed memory", SystemInfo.human(ram) + " (free now " + SystemInfo.human(SystemInfo.freeRamBytes()) + ")"));
			card.add(PlayPages.Home.line("CPU threads", String.valueOf(SystemInfo.cpuThreads())));
			double load = SystemInfo.cpuLoad();
			card.add(PlayPages.Home.line("CPU load now", load < 0 ? "unknown" : Math.round(load * 100) + "%"));
			card.add(PlayPages.Home.line("Free disk space", SystemInfo.human(SystemInfo.freeDiskBytes(ctx.paths.dataDir))));
			card.add(PlayPages.Home.line("Recommended preset", Performance.recommend(ram / (1L << 30)).label));
			card.setMaximumSize(new Dimension(900, 150));
			add(card);
			add(Theme.heading("Presets"));
			DefaultTableModel m = model("Preset", "Java memory", "Render / simulation distance", "Particles", "Shadows", "FPS cap", "AI population cap", "AI radius", "AI think every");
			for (Performance.Preset p : Performance.Preset.values())
				m.addRow(new Object[]{p.label, p.heapGb + " GB", p.renderDistance + " / " + p.simulationDistance + " chunks", new String[]{"all", "decreased", "minimal"}[p.particles],
						p.shadows ? "on" : "off", p.maxFps >= 260 ? "unlimited" : p.maxFps, p.maxPopulation, p.aiRadius + " blocks", p.aiThink * 4 + " ticks"});
			JTable t = Theme.table(m);
			add(tableBox(t, 190));
			JButton apply = Theme.primary("Apply selected preset");
			apply.addActionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) { ctx.error("Performance", "Select a preset first."); return; }
				Performance.Preset p = Performance.Preset.values()[t.convertRowIndexToModel(r)];
				ctx.settings.preset = p.name();
				ctx.saveSettings();
				ctx.async("Applying " + p.label, () -> {
					new UniverseFiles(ctx.gameDir()).writeRuntimeSettings(p);
					Performance.applyVideoOptions(ctx.gameDir(), p);
					if (Files.isDirectory(ctx.paths.minecraftDir)) ctx.installer().install(ctx.settings.instance, ctx.settings.minecraftVersion, BuildInfo.LOADER, BuildInfo.FABRIC_API, p);
					return p;
				}, x -> { ctx.info("Preset applied", x.label + " is active from the next game start."); refresh(); });
			});
			add(row(apply));
			add(Theme.subtitle("Current: " + ctx.settings.presetOrRecommended().label + ". In game, F3 shows FPS, memory, CPU and entity counts; /marvel status shows AI workload. "
					+ "No frame-rate figures are claimed: these presets have not been benchmarked on a GT 1030."));
			add(Theme.heading("Storage"));
			StorageService st = new StorageService(ctx.paths, ctx.gameDir());
			DefaultTableModel sm = model("What", "Size", "Folder");
			for (var l : st.report()) sm.addRow(new Object[]{l.label(), SystemInfo.human(l.bytes()), l.dir().toString()});
			add(tableBox(Theme.table(sm), 260));
			JButton clean = Theme.button("Delete logs & crash reports older than " + ctx.settings.logRetentionDays + " days");
			clean.addActionListener(e -> ctx.async("Cleaning up", () -> st.cleanup(ctx.settings.logRetentionDays), freed -> { ctx.info("Cleanup", "Freed " + SystemInfo.human(freed) + ". Worlds were not touched."); refresh(); }));
			add(row(clean));
		}
	}

	// ------------------------------------------------------------------ 21. Settings
	static final class Settings extends Page {
		Settings(Ctx c) { super(c, "Settings", "Instance, folders, free local AI, backups, logs and crash reports."); }

		@Override protected void build() {
			JTextField instance = new JTextField(ctx.settings.instance, 16);
			JSpinner keep = new JSpinner(new SpinnerNumberModel(ctx.settings.backupsToKeep, 1, 50, 1));
			JSpinner logs = new JSpinner(new SpinnerNumberModel(ctx.settings.logRetentionDays, 1, 365, 1));
			JCheckBox upd = new JCheckBox("Check for updates when the launcher starts", ctx.settings.checkUpdatesOnStart);
			RuntimeSettings rs = ctx.files().runtimeSettings();
			JCheckBox ai = new JCheckBox("Use a local llama.cpp model for AI dialogue (optional)", rs.localModelEnabled);
			JTextField url = new JTextField(rs.localModelUrl, 24);
			JLabel probe = new JLabel(" ");
			probe.setForeground(Theme.MUTED);
			add(form("Instance name", instance, "World backups to keep", keep, "Keep logs (days)", logs, "Updates", upd));
			add(Theme.heading("Free local AI"));
			add(Theme.subtitle("Optional. Start llama-server from llama.cpp with a small quantized model (1–3B parameters runs on CPU), e.g. "
					+ "llama-server -m model.gguf --port 8085 -c 2048 -t 4. All AI characters share one model with bounded context. Without it, AI uses deterministic dialogue and still plays fully."));
			add(ai);
			add(form("Server URL", url));
			JButton test = Theme.button("Test connection");
			test.addActionListener(e -> ctx.async("Testing local AI", () -> LocalAiService.probe(url.getText().trim()), probe::setText));
			add(row(test, probe));
			JButton save = Theme.primary("Save settings");
			save.addActionListener(e -> {
				String inst = instance.getText().trim();
				if (!inst.matches("[A-Za-z0-9 _-]{1,32}")) { ctx.error("Settings", "Instance names use letters, digits, spaces, - and _ (max 32)."); return; }
				ctx.settings.instance = inst;
				ctx.settings.backupsToKeep = (Integer) keep.getValue();
				ctx.settings.logRetentionDays = (Integer) logs.getValue();
				ctx.settings.checkUpdatesOnStart = upd.isSelected();
				ctx.saveSettings();
				RuntimeSettings r = ctx.files().runtimeSettings();
				r.localModelEnabled = ai.isSelected();
				r.localModelUrl = url.getText().trim();
				try { ctx.files().writeRuntimeSettings(r); } catch (Exception ex) { ctx.error("Settings", ex.getMessage()); return; }
				ctx.log.accept("Settings saved");
				refresh();
			});
			add(row(save));
			add(Theme.heading("Folders, logs and crash reports"));
			add(row(openButton(ctx, "Instance folder", ctx.gameDir()), openButton(ctx, "Game logs", ctx.gameDir().resolve("logs")),
					openButton(ctx, "Crash reports", ctx.gameDir().resolve("crash-reports")), openButton(ctx, "Launcher data", ctx.paths.dataDir),
					openButton(ctx, ".minecraft", ctx.paths.minecraftDir)));
			Path latest = ctx.gameDir().resolve("logs").resolve("latest.log");
			if (Files.exists(latest)) {
				try {
					List<String> lines = Files.readAllLines(latest);
					JTextArea a = Theme.text(String.join("\n", lines.subList(Math.max(0, lines.size() - 80), lines.size())));
					a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
					JScrollPane sp = Theme.scroll(a);
					sp.setPreferredSize(new Dimension(900, 260));
					add(Theme.heading("latest.log (last 80 lines)"));
					add(sp);
				} catch (Exception ignored) { }
			}
			add(Theme.subtitle("Data folder: " + ctx.paths.dataDir + (ctx.paths.portable ? " (portable mode)" : "")));
		}
	}

	// ------------------------------------------------------------------ 22. Updates
	static final class Updates extends Page {
		Updates(Ctx c) { super(c, "Updates", "Version " + BuildInfo.VERSION + " · Minecraft " + BuildInfo.MINECRAFT + " · Fabric Loader " + BuildInfo.LOADER + " · Fabric API " + BuildInfo.FABRIC_API); }

		@Override protected void build() {
			JLabel status = new JLabel("Not checked yet.");
			JButton check = Theme.primary("Check GitHub releases");
			JButton open = Theme.button("Open releases page");
			check.addActionListener(e -> ctx.async("Checking for updates", UpdateService::latest, r ->
					status.setText(r.newer() ? "Update available: " + r.name() + " (" + r.tag() + ")" : "You have the latest release (" + r.tag() + ").")));
			open.addActionListener(e -> { try { LaunchService.openUrl("https://github.com/" + BuildInfo.REPO + "/releases"); } catch (Exception ex) { ctx.error("Open", ex.getMessage()); } });
			add(row(check, open));
			add(status);
			add(Theme.subtitle("Updates are downloaded from the project's GitHub releases in your browser and installed with the new Setup.exe. Your worlds, characters and settings are kept."));
		}
	}
}
