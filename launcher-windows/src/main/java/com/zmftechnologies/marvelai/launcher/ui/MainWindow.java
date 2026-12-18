package com.zmftechnologies.marvelai.launcher.ui;

import com.zmftechnologies.marvelai.engines.universe.LauncherRequest;
import com.zmftechnologies.marvelai.launcher.core.BuildInfo;
import com.zmftechnologies.marvelai.launcher.core.UpdateService;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** The 22-section launcher window with the featured "Become God Emperor Doom" action. */
public final class MainWindow extends JFrame {
	private final Ctx ctx;
	private final List<Page> pages = new ArrayList<>();
	private final CardLayout cards = new CardLayout();
	private final JPanel content = new JPanel(cards);
	private final JTextArea console = new JTextArea(4, 80);

	public MainWindow(Ctx ctx) {
		super(BuildInfo.PRODUCT);
		this.ctx = ctx;
		ctx.frame = this;
		setDefaultCloseOperation(EXIT_ON_CLOSE);
		var icon = getClass().getResource("/launcher/branding/emblem-256.png");
		if (icon != null) setIconImage(new ImageIcon(icon).getImage());
		getContentPane().setBackground(Theme.BG);
		setLayout(new BorderLayout());

		pages.addAll(List.of(
				new PlayPages.Home(ctx), new PlayPages.Continue(ctx), new PlayPages.CreateSmp(ctx), new PlayPages.MyUniverses(ctx),
				new PlayPages.Versions(ctx), new PlayPages.Multiplayer(ctx), new CharacterPages.AiPlayers(ctx), new CharacterPages.Creator(ctx),
				new CharacterPages.Heroes(ctx), new PowerPages.Powers(ctx), new PowerPages.Sacrifice(ctx), new PowerPages.XpReactor(ctx),
				new PowerPages.RealitySkin(ctx), new CharacterPages.Collection(ctx), new CharacterPages.Controller(ctx), new CharacterPages.Observer(ctx),
				new PowerPages.History(ctx), new SystemPages.Mods(ctx), new SystemPages.Shaders(ctx), new SystemPages.PerformanceCenter(ctx),
				new SystemPages.Settings(ctx), new SystemPages.Updates(ctx)));
		for (Page p : pages) content.add(p, p.pageTitle());

		DefaultListModel<String> nav = new DefaultListModel<>();
		for (int i = 0; i < pages.size(); i++) nav.addElement(pages.get(i).pageTitle());
		JList<String> list = new JList<>(nav);
		list.setBackground(Theme.PANEL);
		list.setFixedCellHeight(27);
		list.setCellRenderer(new DefaultListCellRenderer() {
			@Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean f) {
				JLabel c = (JLabel) super.getListCellRendererComponent(l, String.format("%2d   %s", i + 1, v), i, sel, false);
				c.setBorder(new EmptyBorder(0, 14, 0, 8));
				c.setForeground(sel ? Color.WHITE : Theme.TEXT);
				c.setBackground(sel ? Theme.EMERALD_DARK : Theme.PANEL);
				return c;
			}
		});
		list.addListSelectionListener(e -> {
			if (e.getValueIsAdjusting() || list.getSelectedIndex() < 0) return;
			Page p = pages.get(list.getSelectedIndex());
			p.refresh();
			cards.show(content, p.pageTitle());
		});

		JPanel side = new JPanel(new BorderLayout());
		side.setBackground(Theme.PANEL);
		side.setPreferredSize(new Dimension(250, 0));
		JLabel brand = new JLabel();
		var emblem = getClass().getResource("/launcher/branding/emblem-128.png");
		if (emblem != null) brand.setIcon(new ImageIcon(new ImageIcon(emblem).getImage().getScaledInstance(44, 44, Image.SCALE_SMOOTH)));
		brand.setText("<html><b style='font-size:13px'>MARVEL AI</b><br><span style='color:#8F9A9E'>ZMF Technologies · v" + BuildInfo.VERSION + "</span></html>");
		brand.setForeground(Theme.TEXT);
		brand.setBorder(new EmptyBorder(14, 12, 10, 8));
		side.add(brand, BorderLayout.NORTH);
		JScrollPane navScroll = new JScrollPane(list);
		navScroll.setBorder(null);
		side.add(navScroll, BorderLayout.CENTER);
		JButton doom = Theme.gold("<html><center>BECOME<br>GOD EMPEROR DOOM</center></html>");
		doom.addActionListener(e -> becomeGodEmperor());
		JPanel doomBox = new JPanel(new BorderLayout());
		doomBox.setOpaque(false);
		doomBox.setBorder(new EmptyBorder(10, 10, 12, 10));
		doomBox.add(doom);
		side.add(doomBox, BorderLayout.SOUTH);
		add(side, BorderLayout.WEST);
		add(content, BorderLayout.CENTER);

		console.setEditable(false);
		console.setBackground(new Color(0x080A0B));
		console.setForeground(Theme.MUTED);
		console.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		JScrollPane cs = new JScrollPane(console);
		cs.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.LINE));
		add(cs, BorderLayout.SOUTH);

		setSize(1280, 860);
		setMinimumSize(new Dimension(1024, 680));
		setLocationRelativeTo(null);
		list.setSelectedIndex(0);
		if (ctx.settings.checkUpdatesOnStart) checkUpdatesQuietly();
	}

	public void log(String line) {
		SwingUtilities.invokeLater(() -> {
			console.append(line + "\n");
			console.setCaretPosition(console.getDocument().getLength());
		});
	}

	/** Featured action: confirmation first, then a one-shot request the runtime applies on your next join. */
	private void becomeGodEmperor() {
		String msg = """
				This changes your progression in the next world you join in this instance:

				• Your identity becomes God Emperor Doom (appearance and suit names).
				• Every implemented power is unlocked (sandbox / God Emperor mode).
				• The universe switches to God Emperor mode: configurable unlimited energy, no cooldowns, invulnerability, flight and maximum strength.
				• The combined God Emperor loadout is placed on your power wheel and the transformation cinematic plays (skippable).

				Worlds are backed up automatically by the runtime before saving. You can turn individual rules off later with /marvel rule.
				Continue?""";
		if (!ctx.confirm("Become God Emperor Doom", msg)) return;
		LauncherRequest r = new LauncherRequest();
		r.becomeGodEmperor = true;
		r.switchHero = "god_emperor_doom";
		try {
			ctx.files().writeRequest(r);
			log("God Emperor transformation queued for your next join.");
			if (JOptionPane.showConfirmDialog(this, "Queued. Open Minecraft now?", "Become God Emperor Doom", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) ctx.play(null);
		} catch (Exception ex) { ctx.error("Could not queue", ex.getMessage()); }
	}

	private void checkUpdatesQuietly() {
		new SwingWorker<UpdateService.Release, Void>() {
			@Override protected UpdateService.Release doInBackground() throws Exception { return UpdateService.latest(); }
			@Override protected void done() {
				try { var r = get(); if (r.newer()) log("Update available: " + r.name() + " — see Updates."); }
				catch (Exception ignored) { log("Update check skipped (offline or no releases yet)."); }
			}
		}.execute();
	}
}
