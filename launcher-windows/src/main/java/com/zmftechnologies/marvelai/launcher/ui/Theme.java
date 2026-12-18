package com.zmftechnologies.marvelai.launcher.ui;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.geom.Point2D;

/** ModuleDNA launcher look: black brushed metal, emerald energy, gold accents. */
public final class Theme {
	public static final Color BG = new Color(0x0A0C0D), PANEL = new Color(0x14181A), PANEL_2 = new Color(0x1B2124),
			LINE = new Color(0x2B3438), TEXT = new Color(0xE6EAEB), MUTED = new Color(0x8F9A9E),
			EMERALD = new Color(0x39FF6A), EMERALD_DARK = new Color(0x1F8F3A), GOLD = new Color(0xE7C66B), DANGER = new Color(0xFF5A5A);

	private Theme() {}

	static Font font(int style, float size) {
		String family = System.getProperty("os.name", "").toLowerCase().contains("win") ? "Segoe UI" : "Dialog";
		return new Font(family, style, Math.round(size));
	}

	public static void install() {
		try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); } catch (Exception ignored) { }
		Font base = font(Font.PLAIN, 13);
		for (String k : new String[]{"Label", "Button", "ToggleButton", "CheckBox", "RadioButton", "ComboBox", "TextField", "TextArea",
				"Spinner", "Table", "TableHeader", "List", "TabbedPane", "TitledBorder", "OptionPane", "Slider", "ToolTip", "FormattedTextField"})
			UIManager.put(k + ".font", base);
		Object[][] colors = {
				{"Panel.background", BG}, {"OptionPane.background", PANEL}, {"OptionPane.messageForeground", TEXT},
				{"Label.foreground", TEXT}, {"CheckBox.background", PANEL}, {"CheckBox.foreground", TEXT},
				{"RadioButton.background", PANEL}, {"RadioButton.foreground", TEXT},
				{"TextField.background", PANEL_2}, {"TextField.foreground", TEXT}, {"TextField.caretForeground", EMERALD},
				{"FormattedTextField.background", PANEL_2}, {"FormattedTextField.foreground", TEXT},
				{"TextArea.background", PANEL_2}, {"TextArea.foreground", TEXT}, {"TextArea.caretForeground", EMERALD},
				{"ComboBox.background", PANEL_2}, {"ComboBox.foreground", TEXT}, {"ComboBox.selectionBackground", EMERALD_DARK},
				{"ComboBox.selectionForeground", Color.WHITE}, {"List.background", PANEL_2}, {"List.foreground", TEXT},
				{"List.selectionBackground", EMERALD_DARK}, {"List.selectionForeground", Color.WHITE},
				{"Table.background", PANEL_2}, {"Table.foreground", TEXT}, {"Table.gridColor", LINE},
				{"Table.selectionBackground", EMERALD_DARK}, {"Table.selectionForeground", Color.WHITE},
				{"TableHeader.background", PANEL}, {"TableHeader.foreground", GOLD}, {"ScrollPane.background", BG},
				{"Viewport.background", PANEL_2}, {"Spinner.background", PANEL_2}, {"Slider.background", PANEL}, {"Slider.foreground", EMERALD},
				{"Button.background", PANEL_2}, {"Button.foreground", TEXT}, {"Button.select", EMERALD_DARK}, {"Button.focus", PANEL_2},
				{"ToolTip.background", PANEL}, {"ToolTip.foreground", TEXT}, {"TitledBorder.titleColor", GOLD},
				{"ProgressBar.foreground", EMERALD}, {"ProgressBar.background", PANEL_2}, {"SplitPane.background", BG},
				{"ScrollBar.background", BG}, {"ScrollBar.thumb", LINE}, {"ScrollBar.track", BG},
				{"TabbedPane.background", PANEL}, {"TabbedPane.foreground", TEXT}, {"TabbedPane.selected", PANEL_2},
		};
		for (Object[] c : colors) UIManager.put(c[0], c[1]);
		UIManager.put("Button.border", BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(6, 14, 6, 14)));
	}

	public static JLabel title(String text) {
		JLabel l = new JLabel(text);
		l.setFont(font(Font.BOLD, 24));
		l.setForeground(TEXT);
		return l;
	}

	public static JLabel subtitle(String text) {
		JLabel l = new JLabel("<html><div style='width:640px'>" + text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</div></html>");
		l.setForeground(MUTED);
		return l;
	}

	public static JLabel heading(String text) {
		JLabel l = new JLabel(text);
		l.setFont(font(Font.BOLD, 15));
		l.setForeground(GOLD);
		l.setBorder(new EmptyBorder(14, 0, 6, 0));
		return l;
	}

	public static JButton primary(String text) {
		JButton b = new JButton(text);
		b.setBackground(EMERALD_DARK);
		b.setForeground(Color.WHITE);
		b.setFont(font(Font.BOLD, 14));
		b.setFocusPainted(false);
		b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EMERALD), new EmptyBorder(8, 18, 8, 18)));
		return b;
	}

	public static JButton button(String text) {
		JButton b = new JButton(text);
		b.setFocusPainted(false);
		return b;
	}

	public static JButton gold(String text) {
		JButton b = new JButton(text);
		b.setBackground(new Color(0x3A2F10));
		b.setForeground(GOLD);
		b.setFont(font(Font.BOLD, 14));
		b.setFocusPainted(false);
		b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(GOLD), new EmptyBorder(10, 16, 10, 16)));
		return b;
	}

	/** A dark card with a subtle metallic gradient. */
	public static JPanel card() {
		JPanel p = new JPanel() {
			@Override protected void paintComponent(Graphics g) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setPaint(new GradientPaint(new Point2D.Float(0, 0), PANEL_2, new Point2D.Float(0, getHeight()), PANEL));
				g2.fillRect(0, 0, getWidth(), getHeight());
				g2.setColor(LINE);
				g2.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
				g2.dispose();
			}
		};
		p.setOpaque(false);
		p.setBorder(new EmptyBorder(14, 16, 14, 16));
		return p;
	}

	public static JScrollPane scroll(Component c) {
		JScrollPane s = new JScrollPane(c);
		s.setBorder(BorderFactory.createLineBorder(LINE));
		s.getViewport().setBackground(PANEL_2);
		s.getVerticalScrollBar().setUnitIncrement(16);
		return s;
	}

	public static JTable table(javax.swing.table.TableModel m) {
		JTable t = new JTable(m);
		t.setRowHeight(24);
		t.setFillsViewportHeight(true);
		t.setAutoCreateRowSorter(true);
		t.getTableHeader().setReorderingAllowed(false);
		DefaultTableCellRenderer r = new DefaultTableCellRenderer();
		r.setBorder(new EmptyBorder(0, 6, 0, 6));
		t.setDefaultRenderer(Object.class, r);
		return t;
	}

	public static JTextArea text(String s) {
		JTextArea a = new JTextArea(s);
		a.setEditable(false);
		a.setLineWrap(true);
		a.setWrapStyleWord(true);
		a.setBorder(new EmptyBorder(10, 12, 10, 12));
		return a;
	}
}
