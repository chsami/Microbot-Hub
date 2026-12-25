package net.runelite.client.plugins.microbot.shootingstar;

import com.google.inject.Provides;
import java.awt.AWTException;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.GameState;
import net.runelite.api.WorldType;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerPlugin;
import net.runelite.client.plugins.microbot.shootingstar.model.Star;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathPlugin;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.Pathfinder;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.task.Schedule;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;

@PluginDescriptor(
	name = PluginConstants.SHOOTING_STAR_PREFIX + "ShootingStar",
	description = "Finds & Travels to shooting stars",
	authors = { "g-mason0" },
	version = ShootingStarPlugin.version,
	minClientVersion = "2.1.8",
	tags = {"mining",  "skilling", "star", "shooting"},
	iconUrl = "https://chsami.github.io/Microbot-Hub/ShootingStarPlugin/assets/icon.png",
	cardUrl = "https://chsami.github.io/Microbot-Hub/ShootingStarPlugin/assets/card.png",
	enabledByDefault = PluginConstants.DEFAULT_ENABLED,
	isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class ShootingStarPlugin extends Plugin
{

	static final String version = "1.4.15";
	static final String MEMBERS_WORLD_REFUSAL = "You'd have to be a member to log into that world.";
	static final String MEMBERS_STAR_CLEARED_STATUS = "Free-to-play account: members star cleared, select a free-to-play star in the panel";
	static final String MEMBERS_STAR_SKIPPED_STATUS = "Free-to-play account: skipped members-world star, finding a free-to-play star";

	@Getter
	private final CopyOnWriteArrayList<Star> starList = new CopyOnWriteArrayList<>();

	@Inject
	private ShootingStarScript shootingStarScript;

	@Inject
	private ShootingStarApiClient shootingStarApiClient;

	@Inject
	private ShootingStarConfig config;

	@Provides
	ShootingStarConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ShootingStarConfig.class);
	}

	@Inject
	private OverlayManager overlayManager;
	@Inject
	private ShootingStarOverlay shootingStarOverlay;

	@Inject
	private ClientToolbar clientToolbar;

	private NavigationButton navButton;
	private ShootingStarPanel panel;

	@Getter
	@Setter
	public int totalStarsMined = 0;
	private final AtomicInteger apiTickCounter = new AtomicInteger(0);
	private int lastWorld = -1;
	private final int UPDATE_INTERVAL = 3;
	private final ZoneId utcZoneId = ZoneId.of("UTC");
	@Getter
	private boolean displayAsMinutes;
	@Getter
	private volatile boolean hideMembersWorlds;
	@Getter
	private volatile boolean hideF2PWorlds;
	private volatile boolean worldFilterResolved;
	@Getter
	private volatile boolean membersWorldRefused;
	private int refusedAccountCredit;

	private Set<String> blacklistedLocations = new HashSet<>();

	@Override
	protected void startUp() throws AWTException
	{
		displayAsMinutes = config.isDisplayAsMinutes();
		Optional<Boolean> membersAccount = Microbot.getClientThread().runOnClientThreadOptional(
			() -> Microbot.isLoggedIn() ? isMembersAccount() : null);
		worldFilterResolved = membersAccount.isPresent();
		applyWorldFilter(membersAccount.orElse(false));

		loadBlacklistedLocations();
		fetchStars();
		createPanel();
		updatePanelList(true);

		toggleOverlay(config.isHideOverlay());
		shootingStarScript.run();
	}

	protected void shutDown()
	{
		shootingStarScript.shutdown();
		removePanel();
		starList.clear();
		lastWorld = -1;
		worldFilterResolved = false;
		membersWorldRefused = false;
		apiTickCounter.set(0);
		overlayManager.remove(shootingStarOverlay);
	}

	@Subscribe
	public void onConfigChanged(final ConfigChanged event)
	{
		if (!event.getGroup().equals(ShootingStarConfig.configGroup))
		{
			return;
		}

		if (event.getKey().equals(ShootingStarConfig.blacklistedLocations))
		{
			loadBlacklistedLocations();
			updateHiddenStars();
			updatePanelList(true);
		}

		if (event.getKey().equals(ShootingStarConfig.displayAsMinutes))
		{
			displayAsMinutes = config.isDisplayAsMinutes();
			updatePanelList(false);
		}

		if (event.getKey().equals(ShootingStarConfig.hideWildernessLocations))
		{
			updateHiddenStars();
			updatePanelList(true);
		}

		if (event.getKey().equals(ShootingStarConfig.providerName)) {
			log.info("Provider changed to: {}", config.getProvider());
			final int beforeSize = starList.size();
			starList.clear();
			fetchStars();
			log.info("Stars fetched: {} (before: {})", starList.size(), beforeSize);
		}

		if (event.getKey().equals(ShootingStarConfig.hideOverlay))
		{
			toggleOverlay(config.isHideOverlay());
		}
	}

	@Schedule(
		period = 1,
		unit = ChronoUnit.MINUTES,
		asynchronous = true
	)
	public void tick() {
		checkDepletedStars();

		if (apiTickCounter.get() >= UPDATE_INTERVAL)
		{
			fetchStars();
			apiTickCounter.set(0);
		}

		apiTickCounter.incrementAndGet();

		if (config.useBreakAtBank() && !isBreakHandlerEnabled())
		{
			log.warn("Break Handler is not enabled to utilize the useBreakAtBank feature, enabling now..");
			enableBreakHandler();
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			worldFilterResolved = false;
			membersWorldRefused = false;
			return;
		}

		if (event.getGameState() == GameState.LOGGED_IN)
		{
			if (!worldFilterResolved)
			{
				worldFilterResolved = true;
				applyWorldFilter(isMembersAccount());
				updateHiddenStars();
				updatePanelList(true);
			}

			if (lastWorld == -1)
			{
				lastWorld = Microbot.getClient().getWorld();
				fetchStars();
			}
			else
			{
				int currentWorld = Microbot.getClient().getWorld();

				if (currentWorld != lastWorld)
				{
					lastWorld = currentWorld;
					updatePanelList(true);
				}
			}
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (event.getVarpId() != VarPlayerID.ACCOUNT_CREDIT || event.getValue() <= 0)
		{
			return;
		}

		if (!worldFilterResolved || !hideMembersWorlds)
		{
			return;
		}

		if (membersWorldRefused && event.getValue() <= refusedAccountCredit)
		{
			return;
		}

		log.info("Shooting Star: membership confirmed after login, showing members-world stars");
		log.debug("Shooting Star: account credit {} arrived after login", event.getValue());
		membersWorldRefused = false;
		applyWorldFilter(true);
		updateHiddenStars();
		updatePanelList(true);
	}

	@Subscribe
	public void onChatMessage(ChatMessage event) {
		if (event.getType() != ChatMessageType.GAMEMESSAGE) return;

		if (event.getMessage().equalsIgnoreCase(MEMBERS_WORLD_REFUSAL)) {
			onMembersWorldRefused();
			return;
		}

		if (event.getMessage().equalsIgnoreCase("oh dear, you are dead!") && config.shutdownOnDeath()) {
			Rs2Walker.setTarget(null);
			Microbot.stopPlugin(this);
		}
	}

	private void onMembersWorldRefused()
	{
		if (!membersWorldRefused)
		{
			log.info("Shooting Star: the game refused a members world, so this account is treated as free-to-play and members-world stars are hidden");
		}
		refusedAccountCredit = Microbot.getClient().getVarpValue(VarPlayerID.ACCOUNT_CREDIT);
		membersWorldRefused = true;
		worldFilterResolved = true;
		applyWorldFilter(false);
		updateHiddenStars();

		Star selectedStar = getSelectedStar();
		if (selectedStar != null && selectedStar.isMemberWorld())
		{
			selectedStar.setSelected(false);
			Microbot.status = membersStarClearedStatus(config.useNearestHighTierStar());
		}
		updatePanelList(true);
	}

	static String membersStarClearedStatus(boolean autoSelectStar)
	{
		return autoSelectStar ? MEMBERS_STAR_SKIPPED_STATUS : MEMBERS_STAR_CLEARED_STATUS;
	}

	private void applyWorldFilter(boolean membersAccount)
	{
		hideMembersWorlds = !membersAccount;
		hideF2PWorlds = membersAccount;
	}

	private static boolean isMembersAccount()
	{
		int accountCredit = Microbot.getClient().getVarpValue(VarPlayerID.ACCOUNT_CREDIT);
		Set<WorldType> worldTypes = Microbot.getClient().getWorldType();
		boolean membersAccount = accountCredit > 0 || worldTypes.contains(WorldType.MEMBERS);
		log.info("Shooting Star: {} (account credit {}, world {}, world types {})",
			membersAccount ? "members account detected, free-to-play stars hidden" : "free-to-play account detected, members-world stars hidden",
			accountCredit, Microbot.getClient().getWorld(), worldTypes);
		return membersAccount;
	}

	static boolean isOnMembersWorld()
	{
		return Microbot.getClient().getWorldType().contains(WorldType.MEMBERS);
	}

	public void fetchStars()
	{
		List<Star> latestStars = shootingStarApiClient.getStarData(config.getProvider());
		boolean fullUpdate = false;

		for (Star star : latestStars) {
			// Find oldStar inside starList
			Star oldStar = starList.stream()
				.filter(star::equals)
				.findFirst()
				.orElse(null);

			// If there is an oldStar in the same world & location
			if (oldStar != null)
			{
				oldStar.setEndsAt(star.getEndsAt());
				oldStar.setTier(star.getTier());
				continue;
			}

			// If oldStar not found, add new star into the list
			if (starList.addIfAbsent(star))
			{
				fullUpdate = true;
			}
		}

		if (fullUpdate) {
			updateHiddenStars();
		}

		updatePanelList(fullUpdate);
	}

	private void checkDepletedStars()
	{
		ZonedDateTime now = ZonedDateTime.now(utcZoneId);
		long threshold = now.minusMinutes(UPDATE_INTERVAL).toInstant().toEpochMilli();

		List<Star> depletedStars = starList.stream()
			.filter(star -> star.getEndsAt() < threshold)
			.collect(Collectors.toList());

		depletedStars.forEach(this::removeStar);

		boolean fullUpdate = !depletedStars.isEmpty();
		updatePanelList(fullUpdate);
	}

	public void removeStar(Star star)
	{
		if (star.equals(getSelectedStar()))
		{
			star.setSelected(false);
		}
		starList.remove(star);
	}

	public void updateSelectedStar(Star star)
	{
		Star oldStar = getSelectedStar();
		if (oldStar == null)
		{
			star.setSelected(!star.isSelected());
		}
		else if (!oldStar.equals(star))
		{
			oldStar.setSelected(false);
			star.setSelected(!star.isSelected());
		}
	}

	public void updateHiddenStars()
	{
		starList.forEach(star -> {
			boolean hide = hideMembersWorlds && star.isMemberWorld()
				|| (hideF2PWorlds && !star.isMemberWorld())
				|| (config.isHideWildernessLocations() && star.isInWilderness())
				|| blacklistedLocations.contains(star.getShootingStarLocation().getLocationName());
			star.setHidden(hide);
		});
	}

	public Star getSelectedStar()
	{
		return starList.stream().filter(Star::isSelected).findFirst().orElse(null);
	}

	private void createPanel()
	{
		if (panel == null)
		{
			panel = new ShootingStarPanel(this);
			final BufferedImage icon = ImageUtil.loadImageResource(ShootingStarPlugin.class, "icon.png");

			navButton = NavigationButton.builder()
				.tooltip("Shooting Stars")
				.icon(icon)
				.priority(7)
				.panel(panel)
				.build();
			clientToolbar.addNavigation(navButton);
		}
	}

	private void removePanel()
	{
		clientToolbar.removeNavigation(navButton);
		navButton = null;
		panel = null;
	}

	public void updatePanelList(boolean fullUpdate)
	{
		if (panel == null)
		{
			return;
		}

		List<Star> stars = new ArrayList<>(starList);

		SwingUtilities.invokeLater(() -> {
			ShootingStarPanel currentPanel = panel;
			if (currentPanel == null)
			{
				return;
			}

			if (fullUpdate)
			{
				currentPanel.updateList(stars);
			}
			else
			{
				currentPanel.refreshList(stars);
			}
		});
	}

	private void toggleOverlay(boolean hideOverlay)
	{
		if (overlayManager != null)
		{
			boolean hasOverlay = overlayManager.anyMatch(ov -> ov.getName().equalsIgnoreCase(ShootingStarOverlay.class.getSimpleName()));

			if (hideOverlay)
			{
				if (!hasOverlay)
				{
					return;
				}

				overlayManager.remove(shootingStarOverlay);
			}
			else
			{
				if (hasOverlay)
				{
					return;
				}

				overlayManager.add(shootingStarOverlay);
			}
		}
	}

	public Star getClosestHighestTierStar()
	{
		// Get the highest tier available
		int highestTier = starList.stream()
			.filter(Objects::nonNull)
			.filter(s -> s.getShootingStarLocation() != null)
			.filter(s -> !s.isHidden() && s.hasRequirements())
			.mapToInt(Star::getTier)
			.max()
			.orElse(-1);  // Return -1 if no star meets the requirements

		// If no star meets the requirements, return null
		if (highestTier == -1)
		{
			return null;
		}

		int minTier = Math.max(1, highestTier - 2); // The lowest tier to consider (at least 1)
		int maxTier = Math.min(9, highestTier + 1); // The highest tier to consider (up to 9)

		List<Star> accessibleStars = starList.stream()
			.filter(Objects::nonNull)
			.filter(s -> s.getShootingStarLocation() != null)
			.filter(s -> !s.isHidden() && s.hasRequirements())
			.filter(s -> s.getTier() >= minTier && s.getTier() <= maxTier)
			.sorted(Comparator.comparingInt(Star::getTier).reversed())
			.distinct()
			.collect(Collectors.toList());

		Set<WorldPoint> accessibleStarPoints = accessibleStars.stream()
			.map(s -> s.getShootingStarLocation().getWorldPoint())
			.filter(Objects::nonNull)
			.collect(Collectors.toSet());

		if (accessibleStarPoints.isEmpty())
		{
			return null; // No accessible stars found
		}

		if (ShortestPathPlugin.getPathfinderConfig().getTransports().isEmpty())
		{
			ShortestPathPlugin.getPathfinderConfig().refresh();
		}

		WorldPoint playerLocation = Microbot.getClientThread().runOnClientThreadOptional(() -> {
			if (Microbot.getClient().getLocalPlayer() == null)
			{
				return null;
			}
			return Microbot.getClient().getLocalPlayer().getWorldLocation();
		}).orElse(null);

		if (playerLocation == null)
		{
			return null;
		}

		Pathfinder pathfinder = new Pathfinder(ShortestPathPlugin.getPathfinderConfig(), playerLocation, accessibleStarPoints);
		pathfinder.run();
		List<WorldPoint> path = pathfinder.getPath();

		if (path.isEmpty())
		{
			return null; // No path found to any accessible star
		}

		WorldPoint finalTile = path.get(path.size() - 1);
		WorldArea finalTileArea = new WorldArea(finalTile, 3, 3);

		Map<Star, WorldArea> starAreas = accessibleStars.stream()
			.collect(Collectors.toMap(
				star -> star,
				star -> {
					WorldPoint wp = star.getShootingStarLocation().getWorldPoint();
					return new WorldArea(wp, 3, 3);
				}
			));

		Optional<Star> intersectingStar = starAreas.entrySet().stream()
			.filter(entry -> entry.getValue().intersectsWith2D(finalTileArea))
			.map(Map.Entry::getKey)
			.findFirst();

		if (intersectingStar.isEmpty())
		{
			return null;
		}
		else
		{
			Star closestStar = intersectingStar.get();
			closestStar.setSelected(true);
			return closestStar;
		}
	}

	private void enableBreakHandler()
	{
		Plugin breakHandlerPlugin = Microbot.getPlugin(BreakHandlerPlugin.class);

		Microbot.startPlugin(breakHandlerPlugin);
	}

	public boolean isBreakHandlerEnabled()
	{
		return Microbot.isPluginEnabled(BreakHandlerPlugin.class);
	}

	public Duration getScriptRuntime()
	{
		return shootingStarScript.getRunTime();
	}

	private void loadBlacklistedLocations()
	{
		String raw = Microbot.getConfigManager().getConfiguration(ShootingStarConfig.configGroup, ShootingStarConfig.blacklistedLocations);
		if (raw == null || raw.isEmpty())
		{
			blacklistedLocations.clear();
			return;
		}
		blacklistedLocations = Arrays.stream(raw.split(","))
			.map(String::trim)
			.filter(s -> !s.isEmpty())
			.collect(Collectors.toSet());
	}

	public void addLocationToBlacklist(String locationName)
	{
		blacklistedLocations.add(locationName);
		String joined = String.join(",", blacklistedLocations);
		Microbot.getConfigManager().setConfiguration(ShootingStarConfig.configGroup, ShootingStarConfig.blacklistedLocations, joined);
		updateHiddenStars();
		updatePanelList(true);
	}

	public void clearBlacklistedLocations()
	{
		blacklistedLocations.clear();
		Microbot.getConfigManager().setConfiguration(ShootingStarConfig.configGroup, ShootingStarConfig.blacklistedLocations, "");
		updateHiddenStars();
		updatePanelList(true);
	}

	public void exportBlacklistedLocations()
	{
		StringBuilder sb = new StringBuilder();
		blacklistedLocations.forEach(location -> sb.append(location).append(System.lineSeparator()));

		try {
			File file = chooseFileToSave("Export Blacklisted Locations", "txt");
			if (file != null) {
				try (BufferedWriter writer = new BufferedWriter(new FileWriter(file))) {
					writer.write(sb.toString());
					JOptionPane.showMessageDialog(null, "Blacklisted locations exported successfully: " + file.getAbsolutePath());
				}
			}
		} catch (IOException e) {
			JOptionPane.showMessageDialog(null, "Error exporting blacklisted locations: " + e.getMessage());
			log.error("Error exporting blacklisted locations", e);
		}
	}

	public void importBlacklistedLocations()
	{
		try {
			File file = chooseFileToOpen("Import Blacklisted Locations", "txt");
			if (file != null) {
				try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
					Set<String> importedLocations = new HashSet<>();
					String line;
					while ((line = reader.readLine()) != null) {
						String location = line.trim();
						if (!location.isEmpty()) {
							importedLocations.add(location);
						}
					}

					blacklistedLocations = importedLocations;
					String joined = String.join(",", blacklistedLocations);
					Microbot.getConfigManager().setConfiguration(ShootingStarConfig.configGroup, ShootingStarConfig.blacklistedLocations, joined);

					updateHiddenStars();
					updatePanelList(true);

					JOptionPane.showMessageDialog(null, "Blacklisted locations imported successfully: " + file.getAbsolutePath());
				}
			}
		} catch (IOException e) {
			JOptionPane.showMessageDialog(null, "Error importing blacklisted locations: " + e.getMessage());
			log.error("Error importing blacklisted locations", e);
		}
	}

	private File chooseFileToSave(String dialogTitle, String fileExtension) {
		JFileChooser fileChooser = new JFileChooser();
		fileChooser.setDialogTitle(dialogTitle);
		fileChooser.setFileFilter(new FileNameExtensionFilter("*." + fileExtension, fileExtension));

		int userSelection = fileChooser.showSaveDialog(null);
		if (userSelection == JFileChooser.APPROVE_OPTION) {
			File fileToSave = fileChooser.getSelectedFile();
			// Add file extension if not already present
			if (!fileToSave.getName().toLowerCase().endsWith("." + fileExtension)) {
				fileToSave = new File(fileToSave.getAbsolutePath() + "." + fileExtension);
			}
			return fileToSave;
		}
		return null;
	}

	private File chooseFileToOpen(String dialogTitle, String fileExtension) {
		JFileChooser fileChooser = new JFileChooser();
		fileChooser.setDialogTitle(dialogTitle);
		fileChooser.setFileFilter(new FileNameExtensionFilter("*." + fileExtension, fileExtension));

		int userSelection = fileChooser.showOpenDialog(null);
		if (userSelection == JFileChooser.APPROVE_OPTION) {
			return fileChooser.getSelectedFile();
		}
		return null;
	}
}
