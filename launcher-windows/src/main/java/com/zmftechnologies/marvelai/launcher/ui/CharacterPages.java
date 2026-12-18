package com.zmftechnologies.marvelai.launcher.ui;

import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.universe.*;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/** AI Players, Character Creator, Hero Presets, Character Collection, AI Controller, Cinematic Observer. */
final class CharacterPages {
	private CharacterPages() {}

	static DefaultTableModel model(String... cols) {
		return new DefaultTableModel(cols, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } };
	}

	static Optional<UniverseState> latest(Ctx ctx) { return ctx.files().latestUniverse().flatMap(UniverseFiles_universe()); }
	private static java.util.function.Function<com.zmftechnologies.marvelai.launcher.core.UniverseFiles.WorldInfo, Optional<UniverseState>> UniverseFiles_universe() {
		return com.zmftechnologies.marvelai.launcher.core.UniverseFiles.WorldInfo::universe;
	}

	// ------------------------------------------------------------------ 7. AI Players
	static final class AiPlayers extends Page {
		AiPlayers(Ctx c) { super(c, "AI Players", "Autonomous player-like inhabitants of your latest universe: their own inventory, hunger, XP, objectives, memories and relationships."); }

		@Override protected void build() {
			Optional<UniverseState> u = latest(ctx);
			if (u.isEmpty()) { add(Theme.subtitle("No universe has been played yet. AI players appear when you start an AI SMP world.")); return; }
			add(Theme.subtitle("Universe: " + u.get().name + " — population target " + u.get().populationTarget + "."));
			DefaultTableModel m = model("Name", "Username", "Hero", "Alive", "Objective", "Deaths", "Memories", "Relationships", "Unfinished project");
			for (AiCharacterState s : u.get().characters.values())
				m.addRow(new Object[]{s.profile.displayLabel(), s.profile.username, s.profile.heroId, s.alive ? "yes" : "respawning", s.currentObjective,
						s.deaths, s.memories.size(), s.relationships.size(), s.unfinishedProject});
			JTable t = Theme.table(m);
			add(tableBox(t, 260));
			JTextArea detail = Theme.text("Select a character to read their recent memories and relationships.");
			t.getSelectionModel().addListSelectionListener(e -> {
				int r = t.getSelectedRow();
				if (r < 0) return;
				AiCharacterState s = new ArrayList<>(u.get().characters.values()).get(t.convertRowIndexToModel(r));
				StringBuilder b = new StringBuilder(s.profile.displayLabel()).append(" — stats ").append(s.lifetimeStats).append("\n\nRelationships:\n");
				s.relationships.forEach((id, rel) -> {
					AiCharacterState o = u.get().characters.get(id);
					b.append("  • ").append(o != null ? o.profile.name : id).append(": ").append(rel.type).append(String.format(" (affinity %.2f)", rel.affinity)).append('\n');
				});
				b.append("\nRecent memories:\n");
				s.memories.stream().skip(Math.max(0, s.memories.size() - 12)).forEach(x -> b.append("  • ").append(x).append('\n'));
				detail.setText(b.toString());
				detail.setCaretPosition(0);
			});
			gap(8);
			JScrollPane ds = Theme.scroll(detail);
			ds.setPreferredSize(new Dimension(900, 220));
			add(ds);
			add(Theme.heading("In-game commands"));
			add(Theme.text("/marvel ai list · /marvel ai info <name> · /marvel ai add · /marvel ai addprofile <username> · /marvel ai order <name> <instruction, e.g. follow me> · /marvel ai hero <name> <hero>\nTalk to them in chat (\"Steve, follow me\", \"everyone build Stark Tower\")."));
		}
	}

	// ------------------------------------------------------------------ 8. Character Creator
	static final class Creator extends Page {
		private CharacterProfile editing = new CharacterProfile();

		Creator(Ctx c) { super(c, "Character Creator", "Create fictional friends and family for your AI SMPs. Characters inspired by real people are always presented as fictional AI simulations."); }

		@Override protected void build() {
			CharacterProfile p = editing;
			JTextField name = new JTextField(p.name, 20), username = new JTextField(p.username, 16), appearance = new JTextField(p.appearance, 30);
			JTextField relation = new JTextField(p.relationToUser, 16);
			JSpinner age = new JSpinner(new SpinnerNumberModel(p.age, 1, 120, 1));
			JComboBox<String> hero = new JComboBox<>(heroIds(ctx));
			hero.setRenderer(PlayPages.heroRenderer(ctx.presets));
			hero.setSelectedItem(p.heroId == null ? "" : p.heroId);
			JCheckBox slim = new JCheckBox("Slim (Alex) model", p.slimModel);
			JCheckBox real = new JCheckBox("Inspired by a real person — shown as \"(fictional AI simulation)\"", p.inspiredByRealPerson);
			JTextField interests = new JTextField(String.join(", ", p.interests), 30), hobbies = new JTextField(String.join(", ", p.hobbies), 30),
					ambitions = new JTextField(String.join(", ", p.ambitions), 30);
			JComboBox<String> voice = new JComboBox<>(new String[]{"default", "warm", "bright", "deep", "calm", "energetic"});
			voice.setSelectedItem(p.voice);
			add(form("Name", name, "Minecraft-style username", username, "Age", age, "Relationship to you", relation, "Appearance", appearance,
					"Hero identity", hero, "Model", slim, "Interests", interests, "Hobbies", hobbies, "Ambitions", ambitions, "Voice style", voice));
			add(real);
			add(Theme.subtitle("VoiceDNA: only built-in voice styles are offered. Voice cloning is not included; it would require the recorded person's explicit consent."));
			add(Theme.heading("Personality"));
			Map<String, JSlider> traitSliders = new LinkedHashMap<>();
			JPanel grid = new JPanel(new GridLayout(0, 4, 12, 4));
			grid.setOpaque(false);
			for (String t : CharacterProfile.TRAITS) {
				JSlider s = new JSlider(0, 100, (int) Math.round(p.trait(t) * 100));
				s.setOpaque(false);
				traitSliders.put(t, s);
				JLabel l = new JLabel(t); l.setForeground(Theme.MUTED);
				grid.add(l); grid.add(s);
			}
			grid.setMaximumSize(new Dimension(900, grid.getPreferredSize().height));
			add(grid);
			add(Theme.heading("Skills"));
			Map<String, JSlider> skillSliders = new LinkedHashMap<>();
			JPanel sg = new JPanel(new GridLayout(0, 4, 12, 4));
			sg.setOpaque(false);
			for (String k : p.skills.keySet()) {
				JSlider s = new JSlider(0, 100, (int) Math.round(p.skill(k) * 100));
				s.setOpaque(false);
				skillSliders.put(k, s);
				JLabel l = new JLabel(k); l.setForeground(Theme.MUTED);
				sg.add(l); sg.add(s);
			}
			sg.setMaximumSize(new Dimension(900, sg.getPreferredSize().height));
			add(sg);
			gap(10);
			JButton save = Theme.primary("Save character");
			JButton skin = Theme.button("Import skin PNG…");
			JButton fresh = Theme.button("New character");
			save.addActionListener(e -> {
				p.name = name.getText().trim(); p.username = username.getText().trim(); p.age = (Integer) age.getValue();
				p.relationToUser = relation.getText().trim(); p.appearance = appearance.getText().trim();
				p.heroId = (String) hero.getSelectedItem(); p.slimModel = slim.isSelected(); p.inspiredByRealPerson = real.isSelected();
				p.voice = (String) voice.getSelectedItem();
				p.interests = split(interests.getText()); p.hobbies = split(hobbies.getText()); p.ambitions = split(ambitions.getText());
				traitSliders.forEach((k, s) -> p.traits.put(k, s.getValue() / 100.0));
				skillSliders.forEach((k, s) -> p.skills.put(k, s.getValue() / 100.0));
				try { ctx.files().saveCharacter(p); ctx.log.accept("Saved character " + p.displayLabel()); refresh(); }
				catch (Exception ex) { ctx.error("Cannot save character", ex.getMessage()); }
			});
			skin.addActionListener(e -> {
				JFileChooser fc = new JFileChooser();
				fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Minecraft skin (64x64 PNG)", "png"));
				if (fc.showOpenDialog(ctx.frame) != JFileChooser.APPROVE_OPTION) return;
				try {
					Path f = fc.getSelectedFile().toPath();
					ctx.files().importSkin(username.getText().trim(), f);
					p.skinFile = f.getFileName().toString();
					ctx.info("Skin imported", "The skin is used for @" + username.getText().trim() + " through the \"zmf-marvel-skins\" resource pack (enabled automatically).");
				} catch (Exception ex) { ctx.error("Skin import failed", ex.getMessage()); }
			});
			fresh.addActionListener(e -> { editing = new CharacterProfile(); refresh(); });
			add(row(save, skin, fresh));
			add(Theme.heading("Library (" + ctx.files().characters().size() + ")"));
			for (CharacterProfile c : ctx.files().characters()) {
				JButton edit = Theme.button("Edit");
				edit.addActionListener(e -> { editing = c; refresh(); });
				JButton del = Theme.button("Remove");
				del.addActionListener(e -> {
					if (!ctx.confirm("Remove character", "Remove " + c.displayLabel() + " from the library? Universes they already joined keep them.")) return;
					try { ctx.files().deleteCharacter(c); refresh(); } catch (Exception ex) { ctx.error("Remove failed", ex.getMessage()); }
				});
				JLabel l = new JLabel(c.displayLabel() + "  @" + c.username + (c.relationToUser.isBlank() ? "" : "  · " + c.relationToUser) + (c.heroId.isBlank() ? "" : "  · " + c.heroId));
				add(row(l, edit, del));
			}
		}

		static List<String> split(String s) {
			List<String> out = new ArrayList<>();
			for (String x : s.split(",")) if (!x.isBlank()) out.add(x.trim());
			return out;
		}
	}

	static String[] heroIds(Ctx ctx) {
		List<String> ids = new ArrayList<>(ctx.presets.heroes().keySet());
		ids.addFirst("");
		return ids.toArray(String[]::new);
	}

	// ------------------------------------------------------------------ 9. Hero Presets
	static final class Heroes extends Page {
		Heroes(Ctx c) { super(c, "Hero Presets", "Eleven identities. Switching keeps your Power Cores, unlocked powers and universe history."); }

		@Override protected void build() {
			for (HeroPreset h : ctx.presets.heroes().values()) {
				JPanel card = Theme.card();
				card.setLayout(new BorderLayout(12, 4));
				JPanel swatch = new JPanel();
				swatch.setBackground(new Color(h.primaryColorRgb()));
				swatch.setBorder(BorderFactory.createLineBorder(new Color(h.energyColorRgb()), 3));
				swatch.setPreferredSize(new Dimension(46, 46));
				card.add(swatch, BorderLayout.WEST);
				JLabel info = new JLabel("<html><b style='font-size:13px'>" + PlayPages.esc(h.name()) + "</b> &nbsp;<span style='color:#8F9A9E'>" + PlayPages.esc(h.group()) + " · " + PlayPages.esc(h.combatStyle())
						+ "</span><br>Signature: " + PlayPages.esc(String.join(", ", h.signaturePowers())) + "<br><span style='color:#8F9A9E'>HQ: " + PlayPages.esc(h.headquarters()) + "</span></html>");
				info.setForeground(Theme.TEXT);
				card.add(info, BorderLayout.CENTER);
				JButton become = Theme.button("Become on next join");
				become.addActionListener(e -> {
					LauncherRequest r = new LauncherRequest();
					r.switchHero = h.id();
					try { ctx.files().writeRequest(r); ctx.info("Hero selected", "You become " + h.name() + " the next time you join one of your worlds. In game you can also press K → Heroes."); }
					catch (Exception ex) { ctx.error("Could not save", ex.getMessage()); }
				});
				card.add(become, BorderLayout.EAST);
				card.setMaximumSize(new Dimension(980, 90));
				add(card);
				gap(6);
			}
		}
	}

	// ------------------------------------------------------------------ 14. Character Collection
	static final class Collection extends Page {
		Collection(Ctx c) { super(c, "Character Collection", "Characters you preserved with /marvel collect, from every universe in this instance."); }

		@Override protected void build() {
			DefaultTableModel m = model("Character", "Origin universe", "Powers", "Memories", "Significance", "Saved");
			int n = 0;
			for (var w : ctx.files().worlds()) {
				if (w.universe().isEmpty()) continue;
				for (CollectionRecord r : w.universe().get().collection) {
					m.addRow(new Object[]{r.profile.displayLabel(), r.originUniverseName, r.powers.size(), r.memories.size(), r.historicalSignificance, PlayPages.date(r.savedAt)});
					n++;
				}
			}
			if (n == 0) add(Theme.subtitle("Nothing collected yet. In game: /marvel collect <name> saves a character's profile, powers, memories and relationships."));
			add(tableBox(Theme.table(m), 320));
		}
	}

	// ------------------------------------------------------------------ 15. AI Controller
	static final class Controller extends Page {
		Controller(Ctx c) { super(c, "AI Controller", "Let AI play your own character. Any movement key instantly hands control back to you."); }

		@Override protected void build() {
			String[][] modes = {
					{"MANUAL", "Manual", "You play normally."},
					{"ASSISTANT", "AI Assistant", "AI eats when hungry and defends you; you keep full control."},
					{"SHARED", "Shared Control", "AI handles survival and combat while you move and build."},
					{"AUTONOMOUS", "Autonomous", "AI plays your character: gathers wood, stone and coal, eats, fights."},
					{"OBSERVER", "Cinematic Observer", "Watch AI characters from their perspective (/marvel observe)."},
					{"ASCENSION", "Autonomous Ascension", "AI pursues God Emperor Doom: XP → Power Cores, power unlocks, survival."}};
			ButtonGroup g = new ButtonGroup();
			Map<String, JRadioButton> radios = new LinkedHashMap<>();
			for (String[] m : modes) {
				JRadioButton r = new JRadioButton("<html><b>" + m[1] + "</b> — <span style='color:#8F9A9E'>" + m[2] + "</span></html>");
				r.setOpaque(false);
				g.add(r);
				radios.put(m[0], r);
				add(r);
			}
			radios.get("MANUAL").setSelected(true);
			JButton apply = Theme.primary("Start in this mode on next join");
			apply.addActionListener(e -> radios.forEach((k, r) -> {
				if (!r.isSelected()) return;
				LauncherRequest req = new LauncherRequest();
				req.controlMode = k;
				try { ctx.files().writeRequest(req); ctx.log.accept("Control mode on next join: " + k); }
				catch (Exception ex) { ctx.error("Could not save", ex.getMessage()); }
			}));
			add(row(apply));
			add(Theme.heading("In game"));
			add(Theme.text("J — AI Controller (modes and natural-language commands)\nG — toggle Autonomous / emergency manual takeover (also: just press any movement key)\n"
					+ "Examples: \"Become God Emperor Doom\", \"Unlock every available superpower\", \"Build Castle Doom\", \"Gather Power Cores for me\", \"Become Iron Man\", "
					+ "\"Build Stark Tower\", \"Protect my family\", \"Help my friends establish a village\", \"Find the strongest available equipment\", \"Research every available power\".\n"
					+ "Commands are understood by a deterministic parser; an optional local llama.cpp model only adds dialogue and is never allowed to run code."));
		}
	}

	// ------------------------------------------------------------------ 16. Cinematic Observer
	static final class Observer extends Page {
		Observer(Ctx c) { super(c, "Cinematic Observer", "Follow your AI characters like a film crew."); }

		@Override protected void build() {
			add(Theme.text("""
					/marvel observe <name> — your camera follows that AI character (spectator view). Your own player is restored exactly where you were with /marvel observe stop.
					/marvel rule cinematics true|false — full or short cinematic effects for powers, sacrifices and transformations (all are skippable).
					K → Command Center → AI lists every AI character with its current objective.
					Recording: use Windows Game Bar (Win + G) or OBS. Studio recording tools are planned for the studio update and are not part of V0.1.1."""));
			latest(ctx).ifPresent(u -> {
				add(Theme.heading("Who to watch in " + u.name));
				for (AiCharacterState s : u.characters.values())
					add(new JLabel(s.profile.displayLabel() + " — " + (s.currentObjective.isBlank() ? "idle" : s.currentObjective)));
			});
		}
	}
}
