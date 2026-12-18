package com.zmftechnologies.marvelai.launcher.ui;

import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.engines.economy.Economy;
import com.zmftechnologies.marvelai.engines.universe.*;
import com.zmftechnologies.marvelai.launcher.core.*;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/** Home, Continue Universe, Create AI SMP, My Universes, Minecraft Versions, Multiplayer. */
final class PlayPages {
	private PlayPages() {}

	static String date(long ms) { return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(ms)); }

	// ------------------------------------------------------------------ 1. Home
	static final class Home extends Page {
		Home(Ctx c) { super(c, "Home", "Your cinematic AI SMP universe, running inside real Minecraft Java Edition " + BuildInfo.MINECRAFT + "."); }

		@Override protected void build() {
			JLabel logo = new JLabel();
			var url = getClass().getResource("/launcher/branding/logo-800.png");
			if (url != null) logo.setIcon(new ImageIcon(new ImageIcon(url).getImage().getScaledInstance(640, 224, Image.SCALE_SMOOTH)));
			add(logo);
			GameInstaller inst = ctx.installer();
			boolean installed = inst.isInstalled(ctx.settings.instance, ctx.settings.minecraftVersion, BuildInfo.LOADER);
			boolean mcDir = java.nio.file.Files.isDirectory(ctx.paths.minecraftDir);
			Optional<java.nio.file.Path> official = LaunchService.findOfficialLauncher();
			JPanel status = Theme.card();
			status.setLayout(new GridLayout(0, 1, 0, 4));
			status.add(line("Minecraft Java", ctx.settings.minecraftVersion + " · Fabric Loader " + BuildInfo.LOADER + " · Fabric API " + BuildInfo.FABRIC_API));
			status.add(line("Official Minecraft Launcher", official.map(p -> "found").orElse(AppPaths.isWindows() ? "desktop install not found — the Microsoft Store app will be tried" : "Windows only")));
			status.add(line(".minecraft folder", mcDir ? ctx.paths.minecraftDir.toString() : "not found — open the official launcher once and sign in"));
			status.add(line("Marvel AI profile", installed ? "installed" : "will be installed when you press Play"));
			status.add(line("Performance preset", ctx.settings.presetOrRecommended().label));
			status.setMaximumSize(new Dimension(900, 160));
			add(status);
			gap(14);
			JButton play = Theme.primary("▶  PLAY  —  Install / update and open Minecraft Launcher");
			play.addActionListener(e -> ctx.play(null));
			add(row(play));
			ctx.files().latestUniverse().ifPresent(w -> {
				UniverseState u = w.universe().get();
				add(Theme.heading("Latest universe"));
				JPanel card = Theme.card();
				card.setLayout(new GridLayout(0, 1, 0, 2));
				card.add(line(u.name, u.template + " · mode " + u.mode + " · " + u.characters.size() + " AI characters · " + u.history.size() + " history events"));
				u.history.stream().skip(Math.max(0, u.history.size() - 5)).forEach(h -> card.add(line(h.type(), h.text())));
				card.setMaximumSize(new Dimension(900, 200));
				add(card);
			});
			add(Theme.heading("How it works"));
			add(Theme.subtitle("Minecraft: Marvel AI installs a Fabric profile into the official Minecraft Launcher and adds the ZMF Marvel Runtime mod to a separate game folder. "
					+ "You sign in with your own Microsoft account in the official launcher, which verifies ownership and downloads Minecraft from Mojang. "
					+ "No Minecraft files are included in this application."));
		}

		static JComponent line(String k, String v) {
			JLabel l = new JLabel("<html><span style='color:#8F9A9E'>" + esc(k) + ":</span> &nbsp;" + esc(v) + "</html>");
			l.setForeground(Theme.TEXT);
			return l;
		}
	}

	static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

	// ------------------------------------------------------------------ 2. Continue Universe
	static final class Continue extends Page {
		Continue(Ctx c) { super(c, "Continue Universe", "Pick a world. Minecraft opens it directly from the title screen after you press Play in the official launcher."); }

		@Override protected void build() {
			List<UniverseFiles.WorldInfo> worlds = ctx.files().worlds();
			if (worlds.isEmpty()) { add(Theme.subtitle("No worlds yet in this instance. Use Create AI SMP to start your first universe.")); return; }
			DefaultTableModel m = new DefaultTableModel(new Object[]{"World", "Universe", "Mode", "AI", "Last played"}, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } };
			for (var w : worlds) m.addRow(new Object[]{w.folder(), w.displayName(), w.universe().map(u -> u.mode).orElse("—"),
					w.universe().map(u -> u.characters.size()).orElse(0), date(w.lastModified())});
			JTable t = Theme.table(m);
			t.setRowSelectionInterval(0, 0);
			add(tableBox(t, 300));
			gap(10);
			JButton go = Theme.primary("▶  Continue selected universe");
			go.addActionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) return;
				String folder = (String) t.getValueAt(r, 0);
				ctx.play(() -> { try { ctx.files().writeQuickPlay("open", folder); } catch (Exception ex) { throw new RuntimeException(ex); } });
			});
			add(row(go));
		}
	}

	// ------------------------------------------------------------------ 3. Create AI SMP
	static final class CreateSmp extends Page {
		CreateSmp(Ctx c) { super(c, "Create AI SMP", "Design a new universe. It is applied to the next NEW world you create in this instance; existing worlds are never changed."); }

		@Override protected void build() {
			Presets p = ctx.presets;
			JTextField name = new JTextField("My Universe", 24);
			JComboBox<Presets.SmpTemplate> template = new JComboBox<>(p.templates().toArray(new Presets.SmpTemplate[0]));
			template.setRenderer(new DefaultListCellRenderer() {
				@Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
					return super.getListCellRendererComponent(l, v instanceof Presets.SmpTemplate t ? t.name() + "  (" + t.population() + " AI)" : v, i, s, f);
				}
			});
			int max = ctx.files().runtimeSettings().maxPopulation;
			JSpinner population = new JSpinner(new SpinnerNumberModel(5, 0, Math.max(5, max), 1));
			template.addActionListener(e -> population.setValue(Math.min(((Presets.SmpTemplate) template.getSelectedItem()).population(), Math.max(5, max))));
			JComboBox<String> mode = new JComboBox<>(Arrays.stream(Economy.Mode.values()).map(Enum::name).toArray(String[]::new));
			List<String> heroIds = new ArrayList<>(p.heroes().keySet());
			heroIds.addFirst("");
			JComboBox<String> hero = new JComboBox<>(heroIds.toArray(String[]::new));
			hero.setRenderer(heroRenderer(p));
			UniverseState.Rules rules = new UniverseState.Rules();
			JCheckBox destructive = new JCheckBox("Destructive powers may break blocks", rules.destructivePowers);
			JCheckBox aiPowers = new JCheckBox("AI characters can unlock and use powers", rules.aiPowers);
			JCheckBox cinematics = new JCheckBox("Full cinematics (skippable)", rules.cinematics);
			JCheckBox instant = new JCheckBox("Creative instant building of headquarters", rules.creativeInstantBuild);
			add(form("Universe name", name, "SMP template", template, "AI population", population, "Ascension mode", mode, "Your hero identity", hero));
			add(Theme.heading("Rules"));
			for (JCheckBox b : List.of(destructive, aiPowers, cinematics, instant)) add(b);
			add(Theme.heading("Friends & family from your Character Creator library"));
			List<CharacterProfile> lib = ctx.files().characters();
			List<JCheckBox> picks = new ArrayList<>();
			if (lib.isEmpty()) add(Theme.subtitle("Your library is empty — the template's cast and generated AI players will be used."));
			for (CharacterProfile cp : lib) { JCheckBox b = new JCheckBox(cp.displayLabel() + "  @" + cp.username, true); picks.add(b); add(b); }
			gap(12);
			JButton create = Theme.primary("Create universe and open Minecraft");
			create.addActionListener(e -> {
				PendingUniverse u = new PendingUniverse();
				u.name = name.getText().isBlank() ? "My Universe" : name.getText().trim();
				u.template = ((Presets.SmpTemplate) template.getSelectedItem()).id();
				u.population = (Integer) population.getValue();
				u.mode = (String) mode.getSelectedItem();
				u.userHero = (String) hero.getSelectedItem();
				u.godEmperorAtStart = "GOD_EMPEROR".equals(u.mode);
				u.performancePreset = ctx.settings.presetOrRecommended().name();
				rules.destructivePowers = destructive.isSelected(); rules.aiPowers = aiPowers.isSelected();
				rules.cinematics = cinematics.isSelected(); rules.creativeInstantBuild = instant.isSelected();
				u.rules = rules;
				for (int i = 0; i < lib.size(); i++) if (picks.get(i).isSelected()) u.characters.add(lib.get(i));
				ctx.play(() -> {
					try { ctx.files().writePendingUniverse(u); ctx.files().writeQuickPlay("create", null); }
					catch (Exception ex) { throw new RuntimeException(ex); }
				});
			});
			add(row(create));
			add(Theme.subtitle("In Minecraft the Create World screen opens: choose Survival/Creative and world options as usual. Your AI SMP settings apply to that new world."));
		}
	}

	static ListCellRenderer<Object> heroRenderer(Presets p) {
		return new DefaultListCellRenderer() {
			@Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
				String id = String.valueOf(v);
				HeroPreset h = p.heroes().get(id);
				return super.getListCellRendererComponent(l, id.isEmpty() ? "(choose in game)" : h != null ? h.name() : id, i, s, f);
			}
		};
	}

	// ------------------------------------------------------------------ 4. My Universes
	static final class MyUniverses extends Page {
		MyUniverses(Ctx c) { super(c, "My Universes", "Every world in this instance with its UniverseDNA summary. Backups are zipped copies; worlds are never deleted here."); }

		@Override protected void build() {
			List<UniverseFiles.WorldInfo> worlds = ctx.files().worlds();
			DefaultTableModel m = new DefaultTableModel(new Object[]{"World folder", "Universe", "Template", "Mode", "AI characters", "History", "Size", "Last played"}, 0) {
				@Override public boolean isCellEditable(int r, int c) { return false; }
			};
			for (var w : worlds) m.addRow(new Object[]{w.folder(), w.displayName(), w.universe().map(u -> u.template).orElse("vanilla"),
					w.universe().map(u -> u.mode).orElse("—"), w.universe().map(u -> u.characters.size()).orElse(0),
					w.universe().map(u -> u.history.size()).orElse(0), SystemInfo.human(SystemInfo.folderSize(w.dir())), date(w.lastModified())});
			JTable t = Theme.table(m);
			add(tableBox(t, 320));
			StorageService storage = new StorageService(ctx.paths, ctx.gameDir());
			JButton backup = Theme.button("Back up selected world");
			backup.addActionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) return;
				var w = worlds.get(t.convertRowIndexToModel(r));
				ctx.async("Backing up " + w.folder(), () -> storage.backupWorld(w.dir(), ctx.settings.backupsToKeep),
						zip -> ctx.info("Backup created", zip.toString() + "\nKeeping the newest " + ctx.settings.backupsToKeep + " backups of this world."));
			});
			JButton open = Theme.button("Open saves folder");
			open.addActionListener(e -> { try { LaunchService.openFolder(ctx.files().savesDir()); } catch (Exception ex) { ctx.error("Open folder", ex.getMessage()); } });
			JButton backups = Theme.button("Open backups folder");
			backups.addActionListener(e -> { try { LaunchService.openFolder(storage.backupsDir()); } catch (Exception ex) { ctx.error("Open folder", ex.getMessage()); } });
			add(row(backup, open, backups));
			ctx.files().pendingUniverse().ifPresent(pu -> {
				add(Theme.heading("Waiting to be created"));
				add(Theme.subtitle("\"" + pu.name + "\" (" + pu.template + ", " + pu.population + " AI, " + pu.mode + ") will be applied to the next new world."));
			});
		}
	}

	// ------------------------------------------------------------------ 5. Minecraft Versions
	static final class Versions extends Page {
		Versions(Ctx c) { super(c, "Minecraft Versions", "Live compatibility check against Mojang's version list and Fabric's metadata. Only versions with a Marvel runtime can be selected."); }

		@Override protected void build() {
			add(Theme.subtitle("Selected: Minecraft " + ctx.settings.minecraftVersion + " · runtime target " + BuildInfo.MINECRAFT + " · Java 25 is provided by the official launcher."));
			DefaultTableModel m = new DefaultTableModel(new Object[]{"Minecraft", "Released", "Java", "Fabric Loader", "Fabric API", "Marvel runtime"}, 0) {
				@Override public boolean isCellEditable(int r, int c) { return false; }
			};
			JTable t = Theme.table(m);
			add(tableBox(t, 300));
			JButton check = Theme.primary("Check versions online");
			JButton use = Theme.button("Use selected version");
			check.addActionListener(e -> ctx.async("Checking Minecraft and Fabric versions", () -> {
				VersionService vs = new VersionService();
				List<VersionService.Compatibility> out = new ArrayList<>();
				List<VersionService.McVersion> rel = vs.releases26x();
				for (var v : rel.subList(0, Math.min(8, rel.size()))) out.add(vs.check(v, BuildInfo.MINECRAFT));
				return out;
			}, list -> {
				m.setRowCount(0);
				for (var c : list) m.addRow(new Object[]{c.minecraft(), "", c.javaMajor() == null ? "?" : "Java " + c.javaMajor(),
						c.fabricLoaderAvailable() ? "available" : "not yet", c.fabricApi() == null ? "none" : c.fabricApi(), c.support().label});
				ctx.log.accept("Version check complete: " + list.size() + " releases");
			}));
			use.addActionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) return;
				String v = (String) t.getValueAt(r, 0);
				VersionService.Support s = VersionService.evaluate(v, BuildInfo.MINECRAFT);
				if (s == VersionService.Support.UNSUPPORTED) { ctx.error("Unsupported version", v + ": " + s.label + "."); return; }
				if (s == VersionService.Support.UNTESTED_PATCH && !ctx.confirm("Untested version", v + " has not been tested with this runtime. Use it anyway?")) return;
				ctx.settings.minecraftVersion = v;
				ctx.saveSettings();
				refresh();
			});
			add(row(check, use));
		}
	}

	// ------------------------------------------------------------------ 6. Multiplayer
	static final class Multiplayer extends Page {
		Multiplayer(Ctx c) { super(c, "Multiplayer", "Ordinary Minecraft multiplayer keeps working with the Marvel AI profile."); }

		@Override protected void build() {
			add(Theme.text("""
					• Join any server from Minecraft's Multiplayer menu as usual. Your Microsoft account signs you in; nothing is changed about authentication.
					• Marvel AI powers, AI players and commands run in your own integrated (singleplayer) universes. On an external server they are only available if that server installs the same ZMF Marvel Runtime and its operators allow /marvel.
					• The runtime does not bypass anti-cheat, fake permissions or evade bans. On servers without the runtime, the client features stay idle.
					• Server rules always win. If a server forbids client mods, use the vanilla profile in the official launcher for that server.
					• Hosting friends: run a Fabric 26.4 dedicated server with ZMF-Marvel-Runtime and Fabric API in its mods folder (see INSTALLATION.md). Each player needs their own Minecraft account; AI players never need accounts."""));
			JButton open = Theme.button("Open Minecraft Launcher");
			open.addActionListener(e -> ctx.play(null));
			add(row(open));
		}
	}
}
