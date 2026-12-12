package net.runelite.client.plugins.microbot.herbsweep;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.microbot.herbsweep.data.Grindable;
import net.runelite.client.plugins.microbot.herbsweep.data.Herb;
import net.runelite.client.plugins.microbot.herbsweep.data.Potion;
import net.runelite.client.plugins.microbot.herbsweep.data.SweepItems;
import net.runelite.client.plugins.microbot.herbsweep.data.Upgrade;
import net.runelite.client.plugins.microbot.herbsweep.plan.Planner;
import net.runelite.client.plugins.microbot.herbsweep.plan.SweepSettings;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.materialtabs.MaterialTab;
import net.runelite.client.ui.components.materialtabs.MaterialTabGroup;

/**
 * The sweep set-up: a status card with Start/Stop on top, then four tabs (Herbs, Upgrades, Grind,
 * Options). Every change is saved straight to the profile; Start hands the script a copy.
 */
public class HerbSweepPanel extends PluginPanel
{
	private static final Color HERB_GREEN = new Color(0x00, 0xC8, 0x53);
	private static final Color STOP_RED = new Color(0xC6, 0x28, 0x28);
	private static final Color MUTED = ColorScheme.LIGHT_GRAY_COLOR.darker();

	private final HerbSweepPlugin plugin;
	private final ItemManager itemManager;
	private final SweepStatus status;
	private final SweepSettings settings;

	private final JLabel stateLabel = new JLabel();
	private final JLabel jobLabel = new JLabel();
	private final JLabel statsLabel = new JLabel();
	private final JLabel xpLabel = new JLabel();
	private final JButton startButton = new JButton();
	private final JTextArea notes = new JTextArea();

	private final List<Runnable> countRefreshers = new ArrayList<>();
	private final List<Consumer<SweepSettings>> settingsRefreshers = new ArrayList<>();
	private final Timer timer;
	private Map<Integer, Integer> shownCounts;
	/** True while the cards are being set from the settings, so their listeners don't save. */
	private boolean syncing;

	public HerbSweepPanel(HerbSweepPlugin plugin, ItemManager itemManager, SweepStatus status, SweepSettings settings)
	{
		super(true);
		this.plugin = plugin;
		this.itemManager = itemManager;
		this.status = status;
		this.settings = settings;

		setBorder(new EmptyBorder(8, 8, 8, 8));
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		setLayout(new BorderLayout(0, 8));

		add(buildStatusCard(), BorderLayout.NORTH);

		JPanel display = new JPanel(new BorderLayout());
		display.setBackground(ColorScheme.DARK_GRAY_COLOR);
		MaterialTabGroup tabs = new MaterialTabGroup(display);
		tabs.setLayout(new GridLayout(2, 2, 4, 2));
		tabs.setBorder(new EmptyBorder(0, 0, 6, 0));
		MaterialTab herbsTab = new MaterialTab("Herbs", tabs, buildHerbsTab());
		tabs.addTab(herbsTab);
		tabs.addTab(new MaterialTab("Upgrades", tabs, buildUpgradesTab()));
		tabs.addTab(new MaterialTab("Grind", tabs, buildGrindTab()));
		tabs.addTab(new MaterialTab("Options", tabs, buildOptionsTab()));
		tabs.select(herbsTab);

		JPanel center = new JPanel(new BorderLayout());
		center.setBackground(ColorScheme.DARK_GRAY_COLOR);
		center.add(tabs, BorderLayout.NORTH);
		center.add(display, BorderLayout.CENTER);
		add(center, BorderLayout.CENTER);

		refreshStatus();
		timer = new Timer(1_000, e -> refreshStatus());
		timer.start();
	}

	public void shutdown()
	{
		timer.stop();
	}

	// ------------------------------------------------------------------ status card

	private JComponent buildStatusCard()
	{
		JPanel card = new JPanel();
		card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
		card.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		card.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 3, 0, 0, HERB_GREEN),
			new EmptyBorder(8, 8, 8, 8)));

		JPanel title = new JPanel(new BorderLayout());
		title.setOpaque(false);
		JLabel name = new JLabel("Herb Sweep");
		name.setFont(FontManager.getRunescapeBoldFont());
		name.setForeground(Color.WHITE);
		name.setIcon(null);
		title.add(name, BorderLayout.WEST);
		stateLabel.setFont(FontManager.getRunescapeSmallFont());
		stateLabel.setHorizontalAlignment(SwingConstants.RIGHT);
		title.add(stateLabel, BorderLayout.EAST);
		title.setAlignmentX(Component.LEFT_ALIGNMENT);
		card.add(title);

		for (JLabel l : new JLabel[]{jobLabel, statsLabel, xpLabel})
		{
			l.setFont(FontManager.getRunescapeSmallFont());
			l.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			l.setAlignmentX(Component.LEFT_ALIGNMENT);
			card.add(Box.createVerticalStrut(3));
			card.add(l);
		}

		card.add(Box.createVerticalStrut(8));
		startButton.setFocusPainted(false);
		startButton.setForeground(Color.WHITE);
		startButton.setFont(FontManager.getRunescapeBoldFont());
		startButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		startButton.setAlignmentX(Component.LEFT_ALIGNMENT);
		startButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
		startButton.addActionListener(e ->
		{
			if (status.running)
			{
				plugin.stopSweep();
			}
			else
			{
				plugin.startSweep(settings);
			}
			refreshStatus();
		});
		card.add(startButton);

		card.add(Box.createVerticalStrut(6));
		notes.setEditable(false);
		notes.setLineWrap(true);
		notes.setWrapStyleWord(true);
		notes.setRows(3);
		notes.setFont(FontManager.getRunescapeSmallFont());
		notes.setForeground(MUTED);
		notes.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		notes.setBorder(null);
		notes.setAlignmentX(Component.LEFT_ALIGNMENT);
		card.add(notes);
		return card;
	}

	private void refreshStatus()
	{
		boolean running = status.running;
		stateLabel.setText(status.state);
		stateLabel.setForeground(running ? HERB_GREEN : MUTED);
		String job = status.job;
		jobLabel.setText(job == null || job.isEmpty() ? status.message : job);
		statsLabel.setText(status.secondariesSaved > 0
			? String.format("Potions %,d · Unf %,d · Saved %,d", status.potionsMade, status.unfMade, status.secondariesSaved)
			: String.format("Potions %,d · Unf %,d · Clean %,d", status.potionsMade, status.unfMade, status.herbsCleaned));
		xpLabel.setText(String.format("%s xp · %s/h · %s", shortNumber(status.xpGained), shortNumber(status.xpPerHour()),
			formatDuration(status.elapsedMs())));
		xpLabel.setToolTipText(String.format("%,d xp, %,d trips, goggles saved %,d secondaries", status.xpGained, status.trips, status.secondariesSaved));
		startButton.setText(running ? "Stop sweep" : "Start sweep");
		startButton.setBackground(running ? STOP_RED : HERB_GREEN.darker());

		StringBuilder sb = new StringBuilder();
		for (String w : status.warnings)
		{
			sb.append("! ").append(w).append('\n');
		}
		for (String s : status.skipped)
		{
			sb.append("· ").append(s).append('\n');
		}
		String text = sb.length() == 0 ? "Bank counts show up on the cards after the first bank visit." : sb.toString().trim();
		if (!text.equals(notes.getText()))
		{
			notes.setText(text);
		}

		Map<Integer, Integer> counts = status.bankCounts;
		if (counts != shownCounts)
		{
			shownCounts = counts;
			countRefreshers.forEach(Runnable::run);
		}
	}

	// ------------------------------------------------------------------ herbs tab

	private JComponent buildHerbsTab()
	{
		JPanel list = column();
		JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
		buttons.setOpaque(false);
		buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
		buttons.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
		buttons.add(smallButton("All on", () -> setAllHerbs(true)));
		buttons.add(smallButton("All off", () -> setAllHerbs(false)));
		list.add(buttons);
		list.add(Box.createVerticalStrut(6));
		list.add(hint("Each herb: tick it, pick what to make. The sweep cleans, makes unf, then the potion, herb by herb. "
			+ "No secondaries? It still cleans and makes unf, then moves on."));
		list.add(Box.createVerticalStrut(6));
		for (Herb herb : Planner.herbOrder(SweepSettings.defaults()))
		{
			list.add(herbCard(herb));
			list.add(Box.createVerticalStrut(5));
		}
		return list;
	}

	private void setAllHerbs(boolean on)
	{
		for (Herb herb : Herb.values())
		{
			SweepSettings.HerbChoice c = settings.choice(herb);
			settings.herbs.put(herb.name(), new SweepSettings.HerbChoice(on, c.product));
		}
		save();
	}

	private JComponent herbCard(Herb herb)
	{
		JPanel card = cardPanel();
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(0, 0, 2, 4);
		c.anchor = GridBagConstraints.WEST;

		JCheckBox on = new JCheckBox();
		on.setOpaque(false);
		c.gridx = 0;
		c.gridy = 0;
		card.add(on, c);

		JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(36, 32));
		icon(icon, herb.cleanId);
		c.gridx = 1;
		card.add(icon, c);

		JLabel name = new JLabel(herb.displayName);
		name.setForeground(Color.WHITE);
		c.gridx = 2;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		card.add(name, c);

		JLabel level = new JLabel(herb.hasGrimy() ? herb.cleanLevel + "/" + herb.unfLevel : String.valueOf(herb.unfLevel));
		level.setFont(FontManager.getRunescapeSmallFont());
		level.setForeground(MUTED);
		level.setToolTipText(herb.hasGrimy() ? "Herblore to clean / to make unf" : "Herblore to make unf");
		c.gridx = 3;
		c.weightx = 0;
		c.fill = GridBagConstraints.NONE;
		card.add(level, c);

		JComboBox<Option> product = new JComboBox<>();
		if (herb.hasGrimy())
		{
			product.addItem(new Option(SweepSettings.CLEAN_ONLY, "Clean only"));
		}
		product.addItem(new Option(SweepSettings.UNF_ONLY, "Unfinished only"));
		for (Potion p : Potion.forHerb(herb))
		{
			product.addItem(new Option(p.name(), p.displayName + " (" + p.level + ")"));
		}
		product.setFont(FontManager.getRunescapeSmallFont());
		product.setFocusable(false);
		c.gridx = 0;
		c.gridy = 1;
		c.gridwidth = 4;
		c.fill = GridBagConstraints.HORIZONTAL;
		c.weightx = 1;
		card.add(product, c);

		JLabel counts = countLabel();
		c.gridy = 2;
		card.add(counts, c);

		Runnable syncFromSettings = () ->
		{
			SweepSettings.HerbChoice choice = settings.choice(herb);
			on.setSelected(choice.enabled);
			selectOption(product, choice.product);
			name.setForeground(choice.enabled ? Color.WHITE : MUTED);
			card.setBackground(choice.enabled ? ColorScheme.DARKER_GRAY_COLOR : ColorScheme.DARK_GRAY_COLOR.brighter());
		};
		settingsRefreshers.add(s -> syncFromSettings.run());
		syncFromSettings.run();

		on.addActionListener(e ->
		{
			if (syncing)
			{
				return;
			}
			settings.herbs.put(herb.name(), new SweepSettings.HerbChoice(on.isSelected(), selectedKey(product)));
			save();
		});
		product.addActionListener(e ->
		{
			if (!syncing)
			{
				settings.herbs.put(herb.name(), new SweepSettings.HerbChoice(on.isSelected(), selectedKey(product)));
				save();
			}
		});

		countRefreshers.add(() ->
		{
			Map<Integer, Integer> m = status.bankCounts;
			if (m.isEmpty())
			{
				counts.setText(" ");
				return;
			}
			Potion p = settings.potionFor(herb);
			int unf = p != null ? p.unfId : herb.unfId;
			StringBuilder sb = new StringBuilder();
			if (herb.hasGrimy())
			{
				sb.append("G ").append(fmt(m, herb.grimyId)).append(" · ");
			}
			sb.append("C ").append(fmt(m, herb.cleanId)).append(" · U ").append(fmt(m, unf));
			if (p != null)
			{
				sb.append(" · 2nd ").append(fmt(m, p.secondaryId));
			}
			counts.setText(sb.toString());
			counts.setToolTipText("In bank + bag: grimy · clean · unfinished · secondary");
		});
		return card;
	}

	// ------------------------------------------------------------------ upgrades tab

	private JComponent buildUpgradesTab()
	{
		JPanel list = column();
		list.add(hint("Run after the herbs, top to bottom. Per-dose upgrades take any dose; super antifire, "
			+ "anti-venom+ and super combat need 4-dose bases (fresh brews are 3-dose)."));
		list.add(Box.createVerticalStrut(6));
		for (Upgrade u : Upgrade.values())
		{
			JLabel counts = countLabel();
			list.add(toggleCard(u.iconId, u.displayName, String.valueOf(u.level), counts,
				() -> settings.upgradeOn(u),
				on -> setListed(settings.upgrades, u.name(), on)));
			countRefreshers.add(() ->
			{
				Map<Integer, Integer> m = status.bankCounts;
				if (m.isEmpty())
				{
					counts.setText(" ");
					return;
				}
				int bases = 0;
				for (int id : u.baseByDose)
				{
					if (id > 0)
					{
						bases += m.getOrDefault(id, 0);
					}
				}
				int secondaries = 0;
				for (int id : u.secondaryIds)
				{
					secondaries += m.getOrDefault(id, 0);
				}
				counts.setText("Base " + shortNumber(bases) + " · 2nd " + shortNumber(secondaries));
			});
			list.add(Box.createVerticalStrut(5));
		}
		return list;
	}

	// ------------------------------------------------------------------ grind tab

	private JComponent buildGrindTab()
	{
		JPanel list = column();
		list.add(hint("Ground first, before any herb, with a pestle and mortar from the bank. "
			+ "Pricey ones (lava scales, superior bones, crystal shards) start off."));
		list.add(Box.createVerticalStrut(6));
		for (Grindable g : Grindable.values())
		{
			JLabel counts = countLabel();
			list.add(toggleCard(g.rawId, g.displayName, "", counts,
				() -> settings.grindOn(g),
				on -> setListed(settings.grinds, g.name(), on)));
			countRefreshers.add(() ->
			{
				Map<Integer, Integer> m = status.bankCounts;
				counts.setText(m.isEmpty() ? " " : shortNumber(m.getOrDefault(g.rawId, 0)) + " to grind · " + shortNumber(m.getOrDefault(g.productId, 0)) + " ground");
			});
			list.add(Box.createVerticalStrut(5));
		}
		return list;
	}

	// ------------------------------------------------------------------ options tab

	private JComponent buildOptionsTab()
	{
		JPanel list = column();
		list.add(optionCard(SweepItems.NATURE_RUNE, "Degrime", "Clean with the Arceuus spell (70 Magic, A Kingdom Divided). "
			+ "Runes from your rune pouch, staff or bank; falls back to hand cleaning.",
			() -> settings.degrime, on -> settings.degrime = on));
		list.add(Box.createVerticalStrut(5));
		list.add(optionCard(SweepItems.GOGGLES[0], "Prescription goggles", "Wear them while brewing (10% chance to save a secondary).",
			() -> settings.goggles, on -> settings.goggles = on));
		list.add(Box.createVerticalStrut(5));
		list.add(optionCard(SweepItems.ALCHEMISTS_AMULET, "Brewing amulet", "Wears a charged alchemist's amulet (swapped in over a chemistry amulet), else an amulet of chemistry. "
			+ "A crumbled or emptied one is replaced at the next bank. Set the chemistry amulet to keep brewing when it breaks.",
			() -> settings.amulet, on -> settings.amulet = on));
		list.add(Box.createVerticalStrut(5));
		list.add(optionCard(SweepItems.REAGENT_POUCH_OPEN, "Reagent pouch", "26 potions a trip instead of 14: the pouch is filled at the bank, "
			+ "kept open, and emptied back to the bank at the start and end.",
			() -> settings.pouch, on -> settings.pouch = on));
		list.add(Box.createVerticalStrut(8));

		JPanel orderCard = cardPanel();
		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0;
		c.gridy = 0;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		c.insets = new Insets(0, 0, 4, 0);
		JLabel orderTitle = new JLabel("Herb order");
		orderTitle.setForeground(Color.WHITE);
		orderCard.add(orderTitle, c);
		JComboBox<Option> order = new JComboBox<>();
		order.addItem(new Option(SweepSettings.ORDER_LOW_FIRST, "Lowest level first"));
		order.addItem(new Option(SweepSettings.ORDER_HIGH_FIRST, "Highest level first"));
		order.setFocusable(false);
		order.setFont(FontManager.getRunescapeSmallFont());
		c.gridy = 1;
		orderCard.add(order, c);
		settingsRefreshers.add(s -> selectOption(order, s.order));
		selectOption(order, settings.order);
		order.addActionListener(e ->
		{
			if (!syncing)
			{
				settings.order = selectedKey(order);
				save();
			}
		});
		list.add(orderCard);
		list.add(Box.createVerticalStrut(5));

		list.add(optionCard(-1, "Quick bank sequences", "Bank trips as fast click runs, like a practised player: "
			+ "only waits where the next click needs the server. Off = one checked action per tick.",
			() -> settings.fastBanking, on -> settings.fastBanking = on));
		list.add(Box.createVerticalStrut(5));
				list.add(optionCard(-1, "Log out when done", "Otherwise it stops at the bank.",
			() -> settings.logoutWhenDone, on -> settings.logoutWhenDone = on));
		list.add(Box.createVerticalStrut(10));

		list.add(smallButton("Reset everything to defaults", () ->
		{
			SweepSettings d = SweepSettings.defaults();
			settings.herbs.clear();
			settings.upgrades.clear();
			settings.upgrades.addAll(d.upgrades);
			settings.grinds.clear();
			settings.grinds.addAll(d.grinds);
			settings.degrime = d.degrime;
			settings.goggles = d.goggles;
			settings.amulet = d.amulet;
			settings.pouch = d.pouch;
			settings.order = d.order;
			settings.logoutWhenDone = d.logoutWhenDone;
			settings.fastBanking = d.fastBanking;
			save();
		}));
		return list;
	}

	// ------------------------------------------------------------------ building blocks

	private JComponent toggleCard(int iconId, String title, String right, JLabel sub,
		java.util.function.BooleanSupplier get, Consumer<Boolean> set)
	{
		JPanel card = cardPanel();
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(0, 0, 0, 4);
		c.anchor = GridBagConstraints.WEST;

		JCheckBox box = new JCheckBox();
		box.setOpaque(false);
		c.gridx = 0;
		c.gridy = 0;
		c.gridheight = 2;
		card.add(box, c);

		JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(36, 32));
		icon(icon, iconId);
		c.gridx = 1;
		card.add(icon, c);

		JLabel name = new JLabel(title);
		c.gridx = 2;
		c.gridheight = 1;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		card.add(name, c);

		JLabel lvl = new JLabel(right);
		lvl.setFont(FontManager.getRunescapeSmallFont());
		lvl.setForeground(MUTED);
		c.gridx = 3;
		c.weightx = 0;
		c.fill = GridBagConstraints.NONE;
		card.add(lvl, c);

		c.gridx = 2;
		c.gridy = 1;
		c.gridwidth = 2;
		c.fill = GridBagConstraints.HORIZONTAL;
		card.add(sub, c);

		Runnable sync = () ->
		{
			boolean on = get.getAsBoolean();
			box.setSelected(on);
			name.setForeground(on ? Color.WHITE : MUTED);
		};
		settingsRefreshers.add(s -> sync.run());
		sync.run();
		box.addActionListener(e ->
		{
			if (!syncing)
			{
				set.accept(box.isSelected());
				save();
			}
		});
		return card;
	}

	private JComponent optionCard(int iconId, String title, String description,
		java.util.function.BooleanSupplier get, Consumer<Boolean> set)
	{
		JLabel sub = new JLabel("<html><body style='width:120px'>" + description + "</body></html>");
		sub.setFont(FontManager.getRunescapeSmallFont());
		sub.setForeground(MUTED);
		return toggleCard(iconId, title, "", sub, get, set);
	}

	private void icon(JLabel label, int itemId)
	{
		if (itemManager != null && itemId > 0)
		{
			itemManager.getImage(itemId).addTo(label);
		}
	}

	private static JPanel column()
	{
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBackground(ColorScheme.DARK_GRAY_COLOR);
		return p;
	}

	private static JPanel cardPanel()
	{
		JPanel p = new JPanel(new GridBagLayout());
		p.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		p.setBorder(new EmptyBorder(5, 4, 5, 6));
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		return p;
	}

	private static JLabel countLabel()
	{
		JLabel l = new JLabel(" ");
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(MUTED);
		return l;
	}

	private static JComponent hint(String text)
	{
		JLabel l = new JLabel("<html><body style='width:165px'>" + text + "</body></html>");
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(MUTED);
		l.setAlignmentX(Component.LEFT_ALIGNMENT);
		return l;
	}

	private static JButton smallButton(String text, Runnable action)
	{
		JButton b = new JButton(text);
		b.setFocusPainted(false);
		b.setFont(FontManager.getRunescapeSmallFont());
		b.setAlignmentX(Component.LEFT_ALIGNMENT);
		b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
		b.addActionListener(e -> action.run());
		return b;
	}

	private static String fmt(Map<Integer, Integer> m, int id)
	{
		return shortNumber(m.getOrDefault(id, 0));
	}

	static String shortNumber(int n)
	{
		if (n >= 1_000_000)
		{
			return String.format("%.1fm", n / 1_000_000.0);
		}
		if (n >= 10_000)
		{
			return (n / 1000) + "k";
		}
		return String.format("%,d", n);
	}

	private static void setListed(List<String> list, String name, boolean on)
	{
		list.remove(name);
		if (on)
		{
			list.add(name);
		}
	}

	private void save()
	{
		plugin.saveSettings(settings);
		syncing = true;
		try
		{
			settingsRefreshers.forEach(r -> r.accept(settings));
		}
		finally
		{
			syncing = false;
		}
		countRefreshers.forEach(Runnable::run);
	}

	private static void selectOption(JComboBox<Option> box, String key)
	{
		for (int i = 0; i < box.getItemCount(); i++)
		{
			if (box.getItemAt(i).key.equals(key))
			{
				if (box.getSelectedIndex() != i)
				{
					box.setSelectedIndex(i);
				}
				return;
			}
		}
	}

	private static String selectedKey(JComboBox<Option> box)
	{
		Option o = (Option) box.getSelectedItem();
		return o == null ? null : o.key;
	}

	static String formatDuration(long ms)
	{
		long s = ms / 1000;
		return String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
	}

	private static final class Option
	{
		final String key;
		final String label;

		Option(String key, String label)
		{
			this.key = key;
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}
}
