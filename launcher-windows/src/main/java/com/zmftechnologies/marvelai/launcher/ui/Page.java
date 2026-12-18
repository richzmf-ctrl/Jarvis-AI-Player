package com.zmftechnologies.marvelai.launcher.ui;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** A launcher section: title, description and stacked content, rebuilt by {@link #refresh()} when shown. */
public abstract class Page extends JPanel {
	protected final Ctx ctx;
	private final String title, description;
	protected final JPanel body = new JPanel();

	protected Page(Ctx ctx, String title, String description) {
		super(new BorderLayout());
		this.ctx = ctx; this.title = title; this.description = description;
		setBackground(Theme.BG);
		JPanel head = new JPanel();
		head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
		head.setOpaque(false);
		head.setBorder(new EmptyBorder(22, 28, 8, 28));
		head.add(Theme.title(title));
		head.add(Box.createVerticalStrut(4));
		head.add(Theme.subtitle(description));
		add(head, BorderLayout.NORTH);
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		body.setOpaque(false);
		body.setBorder(new EmptyBorder(6, 28, 24, 28));
		JScrollPane sp = new JScrollPane(body);
		sp.setBorder(null);
		sp.getViewport().setBackground(Theme.BG);
		sp.getVerticalScrollBar().setUnitIncrement(18);
		add(sp, BorderLayout.CENTER);
	}

	public String pageTitle() { return title; }

	/** Rebuild the body from current files (called every time the page is shown). */
	public final void refresh() {
		body.removeAll();
		try { build(); }
		catch (Exception e) { add(Theme.subtitle("Could not load this section: " + e.getMessage())); }
		body.revalidate();
		body.repaint();
	}

	protected abstract void build() throws Exception;

	/** Adds a full-width component to the body. */
	protected <T extends JComponent> T add(T c) {
		c.setAlignmentX(Component.LEFT_ALIGNMENT);
		if (c instanceof JScrollPane || c instanceof JTable) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
		body.add(c);
		return c;
	}

	protected void gap(int h) { body.add(Box.createVerticalStrut(h)); }

	protected static JPanel row(Component... cs) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
		p.setOpaque(false);
		for (Component c : cs) p.add(c);
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height + 8));
		return p;
	}

	protected static JScrollPane tableBox(JTable t, int height) {
		JScrollPane s = Theme.scroll(t);
		s.setPreferredSize(new Dimension(900, height));
		s.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
		s.setAlignmentX(Component.LEFT_ALIGNMENT);
		return s;
	}

	/** A label/field grid. */
	protected static JPanel form(Object... labelThenField) {
		JPanel p = new JPanel(new GridBagLayout());
		p.setOpaque(false);
		GridBagConstraints g = new GridBagConstraints();
		g.insets = new Insets(4, 0, 4, 12);
		g.anchor = GridBagConstraints.WEST;
		for (int i = 0; i < labelThenField.length; i += 2) {
			g.gridy = i / 2; g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
			JLabel l = new JLabel(String.valueOf(labelThenField[i]));
			l.setForeground(Theme.MUTED);
			p.add(l, g);
			g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
			p.add((Component) labelThenField[i + 1], g);
		}
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		p.setMaximumSize(new Dimension(760, p.getPreferredSize().height + 10));
		return p;
	}
}
