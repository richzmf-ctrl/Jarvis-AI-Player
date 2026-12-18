package com.zmftechnologies.marvelai.launcher.ui;

import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.data.PowerDef;
import com.zmftechnologies.marvelai.engines.economy.Economy;
import com.zmftechnologies.marvelai.engines.universe.*;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.*;
import java.util.List;

import static com.zmftechnologies.marvelai.launcher.ui.CharacterPages.model;

/** Power Command Center, Sacrifice Chamber, XP Reactor, RealitySKIN, Universe History. */
final class PowerPages {
	private PowerPages() {}

	static Optional<PlayerRecord> you(Optional<UniverseState> u) {
		return u.flatMap(s -> s.players.values().stream().findFirst());
	}

	static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v); }

	// ------------------------------------------------------------------ 10. Power Command Center
	static final class Powers extends Page {
		Powers(Ctx c) { super(c, "Power Command Center", "Thirty permanent, item-independent powers. Unlock them in game with Power Cores (K → Powers, or /marvel power unlock <id>)."); }

		@Override protected void build() {
			Optional<UniverseState> u = CharacterPages.latest(ctx);
			Optional<PlayerRecord> me = you(u);
			me.ifPresent(p -> add(Theme.subtitle("You in \"" + u.get().name + "\": " + fmt(p.cores()) + " Power Cores · " + p.unlockedPowers.size() + "/" + ctx.presets.powers().size()
					+ " powers unlocked · hero " + (p.heroId.isBlank() ? "none" : p.heroId) + " · mode " + u.get().mode)));
			DefaultTableModel m = model("#", "Power", "Category", "Cost (cores)", "Energy", "Cooldown", "Type", "Requires", "Unlocked");
			for (PowerDef d : ctx.presets.powers().values())
				m.addRow(new Object[]{d.number(), d.name(), d.category(), fmt(d.cost()), fmt(d.energyCost()), d.cooldownTicks() / 20.0 + " s", d.mode(),
						String.join(", ", d.unlockRequires()), me.map(p -> p.hasPower(d.id()) ? "✔" : "").orElse("")});
			JTable t = Theme.table(m);
			add(tableBox(t, 420));
			JTextArea desc = Theme.text("Select a power to read what it does.");
			List<PowerDef> defs = new ArrayList<>(ctx.presets.powers().values());
			t.getSelectionModel().addListSelectionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) return;
				PowerDef d = defs.get(t.convertRowIndexToModel(r));
				desc.setText(d.name() + " (" + d.id() + ") — " + d.description() + "\nHeroes: " + String.join(", ", d.heroes())
						+ (d.destructive() ? "\nDestructive: only breaks blocks when the universe rule destructivePowers is on." : ""));
			});
			gap(8);
			add(desc);
			add(Theme.heading("Controls"));
			add(Theme.text("V — radial power wheel · R — use the selected power · K — Power Command Center · /marvel power fuse <a> <b> — Power Fusion (validated: both unlocked and compatible)."));
		}
	}

	// ------------------------------------------------------------------ 11. Sacrifice Chamber
	static final class Sacrifice extends Page {
		Sacrifice(Ctx c) { super(c, "Sacrifice Chamber", "Turn real items into Power Cores. Items are removed from your inventory first; cores are credited only for what was actually removed."); }

		@Override protected void build() {
			Economy eco = new Economy(ctx.presets);
			Optional<UniverseState> u = CharacterPages.latest(ctx);
			Economy.Mode mode = Economy.Mode.parse(u.map(s -> s.mode).orElse("SURVIVAL"));
			add(Theme.subtitle("Ascension multiplier in your latest universe: x" + mode.multiplier + " (" + mode + ")."));
			DefaultTableModel m = model("Item", "Cores per item", "Example", "Example with x" + mode.multiplier);
			eco.table().entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(e -> {
				int ex = e.getValue() < 0.01 ? 64 : e.getValue() < 0.1 ? 32 : e.getValue() < 1 ? 16 : 1;
				m.addRow(new Object[]{e.getKey().replace("minecraft:", ""), String.format(Locale.ROOT, "%.6f", e.getValue()),
						ex + " → " + fmt(eco.sacrificeValue(e.getKey(), ex, Economy.Mode.SURVIVAL)), fmt(eco.sacrificeValue(e.getKey(), ex, mode))});
			});
			add(tableBox(Theme.table(m), 360));
			add(Theme.heading("In game"));
			add(Theme.text("/marvel sacrifice — the stack in your hand · /marvel sacrifice all — every sacrificable item · /marvel sacrifice item \"minecraft:diamond\" 3\nK → Cores tab has the same buttons. The cinematic can be shortened with /marvel rule cinematics false."));
			you(u).ifPresent(p -> {
				add(Theme.heading("Your recent conversions"));
				add(Theme.text(String.join("\n", p.conversionLog.subList(Math.max(0, p.conversionLog.size() - 15), p.conversionLog.size()))));
			});
		}
	}

	// ------------------------------------------------------------------ 12. XP Reactor
	static final class XpReactor extends Page {
		XpReactor(Ctx c) { super(c, "XP Reactor", "Convert real Minecraft experience points into Power Cores. Your XP bar goes down by exactly the points converted."); }

		@Override protected void build() {
			Economy eco = new Economy(ctx.presets);
			add(Theme.subtitle(eco.xpPointsPerUnit() + " XP points = " + fmt(eco.coresPerXpUnit()) + " Power Cores (before the ascension multiplier). Partial units stay in your XP bar."));
			JSpinner points = new JSpinner(new SpinnerNumberModel(1000, 0, 10_000_000, 100));
			JSpinner reserve = new JSpinner(new SpinnerNumberModel(0, 0, 10_000_000, 100));
			JSpinner percent = new JSpinner(new SpinnerNumberModel(100, 1, 100, 5));
			JComboBox<Economy.Mode> mode = new JComboBox<>(Economy.Mode.values());
			JLabel result = new JLabel();
			result.setForeground(Theme.EMERALD);
			Runnable calc = () -> {
				var plan = eco.planXp(((Number) points.getValue()).longValue(), ((Number) reserve.getValue()).longValue(), (Integer) percent.getValue(), (Economy.Mode) mode.getSelectedItem());
				result.setText("Converts " + plan.pointsUsed() + " XP points → " + fmt(plan.cores()) + " Power Cores; keeps " + (((Number) points.getValue()).longValue() - plan.pointsUsed()) + " points.");
			};
			for (JSpinner s : List.of(points, reserve, percent)) s.addChangeListener(e -> calc.run());
			mode.addActionListener(e -> calc.run());
			calc.run();
			add(form("XP points you hold", points, "Keep in reserve", reserve, "Convert percent", percent, "Ascension mode", mode));
			add(result);
			add(Theme.heading("In game"));
			add(Theme.text("/marvel xp convert [reserve] [percent] · /marvel xp auto true|false [reserve] [percent] · /marvel xp history"));
			you(CharacterPages.latest(ctx)).ifPresent(p -> add(Theme.subtitle("Your auto-conversion: " + (p.autoXp ? "on" : "off") + ", reserve " + p.xpReservePoints + " points, " + p.xpPercent + "%.")));
		}
	}

	// ------------------------------------------------------------------ 13. RealitySKIN
	static final class RealitySkin extends Page {
		RealitySkin(Ctx c) { super(c, "RealitySKIN", "Your armor becomes a hero suit. The runtime detects the armor material you actually wear and names and lights the suit to match."); }

		@Override protected void build() {
			DefaultTableModel m = model("Hero", "Leather", "Copper", "Chainmail", "Iron", "Gold", "Diamond", "Netherite");
			for (HeroPreset h : ctx.presets.heroes().values()) {
				Object[] row = new Object[8];
				row[0] = h.name();
				String[] mats = {"leather", "copper", "chainmail", "iron", "gold", "diamond", "netherite"};
				for (int i = 0; i < mats.length; i++) row[i + 1] = h.suitFor(mats[i]);
				m.addRow(row);
			}
			add(tableBox(Theme.table(m), 330));
			add(Theme.heading("What V0.1.1 renders"));
			add(Theme.text("Implemented: armor detection from real equipment, suit naming, hero-coloured emissive particles (eyes, arc reactor, energy aura) on you and AI characters.\n"
					+ "Not yet implemented: custom animated 3D armor meshes. Vanilla armor models are shown with the RealitySKIN effects on top."));
		}
	}

	// ------------------------------------------------------------------ 17. Universe History
	static final class History extends Page {
		History(Ctx c) { super(c, "Universe History", "Every real event the runtime recorded: arrivals, deaths, builds, sacrifices, power unlocks, transformations."); }

		@Override protected void build() {
			var worlds = ctx.files().worlds().stream().filter(w -> w.universe().isPresent()).toList();
			if (worlds.isEmpty()) { add(Theme.subtitle("No universe history yet.")); return; }
			JComboBox<String> pick = new JComboBox<>(worlds.stream().map(w -> w.displayName() + "  [" + w.folder() + "]").toArray(String[]::new));
			JTextField filter = new JTextField(20);
			DefaultTableModel m = model("When", "Game time", "Type", "Who", "What");
			JTable t = Theme.table(m);
			Runnable load = () -> {
				m.setRowCount(0);
				UniverseState u = worlds.get(pick.getSelectedIndex()).universe().get();
				String f = filter.getText().trim().toLowerCase(Locale.ROOT);
				List<HistoryEvent> h = new ArrayList<>(u.history);
				Collections.reverse(h);
				for (HistoryEvent e : h) {
					if (!f.isEmpty() && !(e.text() + e.type() + e.actor()).toLowerCase(Locale.ROOT).contains(f)) continue;
					m.addRow(new Object[]{PlayPages.date(e.epochMillis()), e.gameTime(), e.type(), e.actor(), e.text()});
				}
			};
			pick.addActionListener(e -> load.run());
			filter.addActionListener(e -> load.run());
			add(form("Universe", pick, "Search", filter));
			load.run();
			t.getColumnModel().getColumn(4).setPreferredWidth(480);
			add(tableBox(t, 460));
		}
	}
}
