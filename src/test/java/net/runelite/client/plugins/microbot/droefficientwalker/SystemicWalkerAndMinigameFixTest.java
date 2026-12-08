package net.runelite.client.plugins.microbot.droefficientwalker;

import java.awt.Rectangle;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.Predicate;
import net.runelite.api.*;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.droefficientwalker.support.*;
import net.runelite.client.plugins.microbot.droefficientwalker.support.pathfinder.*;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.TransportType;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.walker.Rs2RouteRequest;
import net.runelite.client.plugins.microbot.util.walker.Rs2RouteTermination;
import net.runelite.client.plugins.microbot.util.walker.Rs2TerminalTravelMode;
import net.runelite.client.plugins.microbot.util.walker.Rs2TransportExecutor;
import net.runelite.client.plugins.microbot.util.walker.Rs2TransportLoadout;
import net.runelite.client.plugins.microbot.util.walker.Rs2TransportType;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Systemic regression tests for non-overworld teleport ranking, runtime blacklist propagation,
 * post-failure bank-aware replans, and Grouping minigame dropdown/suggested-world handling.
 */
class SystemicWalkerAndMinigameFixTest
{
    private static final WorldPoint TZHAAR_BANK = new WorldPoint(2444, 5179, 0);
    private static final WorldPoint MOR_UL_REK_INFERNO = new WorldPoint(2543, 5141, 0);
    private static final WorldPoint GWD_ENTRANCE = new WorldPoint(2880, 5310, 2);
    private static final WorldPoint ZANARIS_MARKET = new WorldPoint(2412, 4434, 0);
    private static final WorldPoint KELDAGRIM_CENTER = new WorldPoint(2890, 10200, 0);

    private static final WorldPoint KARAMJA_GLORY = new WorldPoint(2918, 3176, 0);
    private static final WorldPoint WINTERTODT = new WorldPoint(1630, 3944, 0);
    private static final WorldPoint EDGEVILLE = new WorldPoint(3087, 3496, 0);
    private static final WorldPoint GRAND_EXCHANGE = new WorldPoint(3164, 3478, 0);
    private static final WorldPoint TROLLHEIM = new WorldPoint(2888, 3674, 0);
    private static final WorldPoint LUMBRIDGE = new WorldPoint(3222, 3218, 0);

    @Test void reverseAnchorPriorityRanksSurfaceEntranceTeleportsFirstAcrossNonOverworldRegions()
    {
        Map<WorldPoint, Set<Transport>> transports = TransportResources.loadAllFromResources();

        TeleportSearchPriority tzhaar = TeleportSearchPriority.forTarget(TZHAAR_BANK, transports);
        assertTrue(tzhaar.score(KARAMJA_GLORY) < tzhaar.score(WINTERTODT),
            "Karamja Glory must outrank Wintertodt for TzHaar Bank");
        assertTrue(tzhaar.score(KARAMJA_GLORY) < tzhaar.score(EDGEVILLE),
            "Karamja Glory must outrank Edgeville for TzHaar Bank");
        assertTrue(tzhaar.score(KARAMJA_GLORY) < tzhaar.score(TROLLHEIM),
            "Karamja Glory must outrank Trollheim for TzHaar Bank");

        TeleportSearchPriority inferno = TeleportSearchPriority.forTarget(MOR_UL_REK_INFERNO, transports);
        assertTrue(inferno.score(KARAMJA_GLORY) < inferno.score(WINTERTODT),
            "Karamja Glory must outrank Wintertodt for inner Mor Ul Rek");
        assertTrue(inferno.score(KARAMJA_GLORY) < inferno.score(GRAND_EXCHANGE),
            "Karamja Glory must outrank GE for inner Mor Ul Rek");

        TeleportSearchPriority gwd = TeleportSearchPriority.forTarget(GWD_ENTRANCE, transports);
        assertTrue(gwd.score(TROLLHEIM) < gwd.score(KARAMJA_GLORY),
            "Trollheim must outrank Karamja for God Wars Dungeon");
        assertTrue(gwd.score(TROLLHEIM) < gwd.score(LUMBRIDGE),
            "Trollheim must outrank Lumbridge for God Wars Dungeon");

        TeleportSearchPriority zanaris = TeleportSearchPriority.forTarget(ZANARIS_MARKET, transports);
        assertTrue(zanaris.score(LUMBRIDGE) < 150,
            "Lumbridge must project through the Lumbridge Swamp shed anchor to Zanaris");
        assertTrue(zanaris.score(LUMBRIDGE) < zanaris.score(TROLLHEIM),
            "Lumbridge (swamp shed) must outrank Trollheim for Zanaris");

        TeleportSearchPriority keldagrim = TeleportSearchPriority.forTarget(KELDAGRIM_CENTER, transports);
        assertTrue(keldagrim.score(GRAND_EXCHANGE) < keldagrim.score(LUMBRIDGE),
            "GE minecart hub must outrank Lumbridge for Keldagrim");
    }

    @Test void completeRouteDiscoveryEvaluatesKaramjaGloryWithinBudgetDespiteManyNorthernTeleports()
    {
        Map<WorldPoint, Set<Transport>> transports = TransportResources.loadAllFromResources();
        TeleportSearchPriority priority = TeleportSearchPriority.forTarget(MOR_UL_REK_INFERNO, transports);

        List<WeightedRouteAdvisor.BankedTeleportOption> options = new ArrayList<>();
        // Add 18 northern overworld teleports that previously starved Karamja Glory past the 12-search budget.
        for (int i = 0; i < 18; i++)
        {
            options.add(new WeightedRouteAdvisor.BankedTeleportOption(
                "Northern teleport " + i, new WorldPoint(1600 + i * 25, 3900, 0), Map.of(8007 + i, 1), 1));
        }
        options.add(new WeightedRouteAdvisor.BankedTeleportOption(
            "Amulet of glory: Karamja", KARAMJA_GLORY, Map.of(1712, 1), 1));

        AtomicBoolean gloryEvaluated = new AtomicBoolean();
        CompleteRouteDiscovery discovery = new CompleteRouteDiscovery(
            request -> {
                if (request.getStart().equals(KARAMJA_GLORY))
                {
                    gloryEvaluated.set(true);
                    return syntheticRoute(KARAMJA_GLORY, MOR_UL_REK_INFERNO, 90);
                }
                return syntheticRoute(request.getStart(), MOR_UL_REK_INFERNO, 450);
            },
            (edges, prefix) -> new Rs2TransportLoadout(prefix, List.of(), true),
            msg -> { }, () -> 0L);

        CompleteRouteDiscovery.Choice winner = discovery.compare(
            GRAND_EXCHANGE, MOR_UL_REK_INFERNO, true, options, (landing, target) -> priority.score(landing));
        assertTrue(gloryEvaluated.get(), "Karamja Glory must be evaluated within the bounded search budget");
        assertNotNull(winner);
        assertEquals("Amulet of glory: Karamja", winner.name);
    }

    @Test void completeRouteDiscoverySkipsUnexecutableCandidateAndSelectsNextValidBankedTeleport()
    {
        Rs2TransportEdge blockedMinigame = new Rs2TransportEdge(
            null, new WorldPoint(2399, 5177, 0), Rs2TransportType.TELEPORTATION_MINIGAME,
            Rs2TransportExecutor.MINIGAME_TELEPORT, Rs2TerminalTravelMode.UNSUPPORTED,
            "TzHaar Fight Pit", null, null, -1, 23, true, false, true, 0, "", 0, List.of());

        Rs2RouteResult minigameRoute = mock(Rs2RouteResult.class);
        when(minigameRoute.isTargetReached(0)).thenReturn(true);
        when(minigameRoute.getPath()).thenReturn(List.of(GRAND_EXCHANGE, new WorldPoint(2399, 5177, 0), TZHAAR_BANK));
        when(minigameRoute.getSteps()).thenReturn(List.of(
            Rs2RouteStep.transport(GRAND_EXCHANGE, new WorldPoint(2399, 5177, 0), blockedMinigame),
            Rs2RouteStep.walk(new WorldPoint(2399, 5177, 0), TZHAAR_BANK)));

        WeightedRouteAdvisor.BankedTeleportOption glory = new WeightedRouteAdvisor.BankedTeleportOption(
            "Amulet of glory: Karamja", KARAMJA_GLORY, Map.of(1712, 1), 1);

        CompleteRouteDiscovery discovery = new CompleteRouteDiscovery(
            request -> request.getStart().equals(KARAMJA_GLORY)
                ? syntheticRoute(KARAMJA_GLORY, TZHAAR_BANK, 95)
                : minigameRoute,
            (edges, prefix) -> new Rs2TransportLoadout(prefix, List.of(), true),
            msg -> { }, () -> 0L)
            .withAdmissibility(choice -> TransportSupplyPlanner.edges(choice.route).stream()
                .noneMatch(e -> e.getType() == Rs2TransportType.TELEPORTATION_MINIGAME));

        CompleteRouteDiscovery.Choice winner = discovery.compare(
            GRAND_EXCHANGE, TZHAAR_BANK, true, List.of(glory), WeightedRouteAdvisor::teleportSearchDistance);
        assertNotNull(winner);
        assertEquals("Amulet of glory: Karamja", winner.name);
    }

    @Test void rs2PathApiExcludedTransportFiltersBlacklistedMinigameAndRestoresConfigCleanly() throws Exception
    {
        WorldPoint start = new WorldPoint(3222, 3218, 0);
        WorldPoint target = new WorldPoint(3225, 3218, 0);
        Transport blockedMini = new Transport(null, target, "TzHaar Fight Pit",
            TransportType.TELEPORTATION_MINIGAME, true, null, null, -1, 1);

        PathfinderConfig config = new PathfinderConfig(SplitFlagMap.fromResources(), Map.of(), List.of(), null, null);
        Field mapField = WalkerTestReflection.declaredField(PathfinderConfig.class, "map");
        mapField.setAccessible(true);
        ThreadLocal<?> collisionMap = (ThreadLocal<?>) mapField.get(config);
        try
        {
            Field cutoff = WalkerTestReflection.declaredField(PathfinderConfig.class, "calculationCutoffMillis");
            cutoff.setAccessible(true);
            cutoff.setLong(config, 2000);
            Set<Transport> usable = java.util.concurrent.ConcurrentHashMap.newKeySet();
            usable.add(blockedMini);
            config.setUsableTeleports(usable);

            Method plan = WalkerTestReflection.declaredMethod(
                Rs2PathApi.class, "planWithConfig", Rs2RouteRequest.class, PathfinderConfig.class, Predicate.class);
            plan.setAccessible(true);

            Predicate<Transport> excluded = t -> t.getType() == TransportType.TELEPORTATION_MINIGAME;
            Rs2RouteResult result = (Rs2RouteResult) plan.invoke(null, Rs2RouteRequest.to(start, target), config, excluded);
            assertTrue(result.isTargetReached(0));
            assertTrue(result.getSteps().stream().noneMatch(Rs2RouteStep::isTransport),
                "Excluded minigame transport must not be used in the planned route");
            assertTrue(config.getUsableTeleportsSnapshot().contains(blockedMini),
                "Shared PathfinderConfig usableTeleports must be restored after request-scoped exclusion");
        }
        finally
        {
            collisionMap.remove();
        }
    }

    @Test void blacklistedOrSuppressedMinigameIsRejectedByCapabilityCheckAndExcluder() throws Exception
    {
        try (var f = new CrashIslandTransportTest.Fixture())
        {
            EfficientWalkerConfig cfg = (EfficientWalkerConfig) get(f.bridge, "config");
            when(cfg.useMinigameTeleports()).thenReturn(true);
            Transport fightPit = new Transport(null, new WorldPoint(2399, 5177, 0), "TzHaar Fight Pit",
                TransportType.TELEPORTATION_MINIGAME, true, null, null, -1, 23);
            Rs2TransportEdge edge = new Rs2TransportEdge(null, new WorldPoint(2399, 5177, 0),
                Rs2TransportType.TELEPORTATION_MINIGAME, Rs2TransportExecutor.MINIGAME_TELEPORT,
                Rs2TerminalTravelMode.UNSUPPORTED, "TzHaar Fight Pit", null, null, -1, 23,
                true, false, true, 0, "", 0, List.of());

            set(f.bridge, "capabilityGroups", List.of(Set.of(fightPit)));
            Class<?> rowClass = Class.forName(NetworkTransportSupport.class.getName() + "$MinigameRow");
            Constructor<?> rowCtor = rowClass.getDeclaredConstructors()[0];
            rowCtor.setAccessible(true);
            Object row = rowCtor.newInstance(new WorldPoint(2399, 5177, 0),
                List.of(), List.of(), true, List.of(), List.of(), List.of(), 0, 23, "TzHaar Fight Pit");
            set(f.bridge, "minigameRows", List.of(row));

            // Before blacklisting: admitted and not excluded.
            assertTrue(f.bridge.canExecuteSelectedEdges(List.of(edge), TZHAAR_BANK));
            var excluderBefore = f.bridge.runtimeTransportExcluder(TZHAAR_BANK);
            assertTrue(excluderBefore == null || !excluderBefore.test(fightPit));

            // Suppress for target: rejected for TZHAAR_BANK, excluded by runtimeTransportExcluder.
            f.bridge.suppressMinigamesForTarget(TZHAAR_BANK, "test");
            assertFalse(f.bridge.canExecuteSelectedEdges(List.of(edge), TZHAAR_BANK));
            var excluderSuppressed = f.bridge.runtimeTransportExcluder(TZHAAR_BANK);
            assertNotNull(excluderSuppressed);
            assertTrue(excluderSuppressed.test(fightPit));

            // Session blacklist: rejected even for a different target.
            @SuppressWarnings("unchecked")
            Set<String> blacklist = (Set<String>) get(f.bridge, "sessionMinigameBlacklist");
            blacklist.add("tzhaar fight pit");
            assertFalse(f.bridge.canExecuteSelectedEdges(List.of(edge), MOR_UL_REK_INFERNO));
            assertTrue(f.bridge.runtimeTransportExcluder(MOR_UL_REK_INFERNO).test(fightPit));
        }
    }

    @Test void groupingDropdownSelectionClicksVisibleRowBoundsInsteadOfPlaceholderRectangle() throws Exception
    {
        try (var f = new CrashIslandTransportTest.Fixture();
             var bank = mockStatic(net.runelite.client.plugins.microbot.util.bank.Rs2Bank.class);
             var tabs = mockStatic(Rs2Tab.class);
             var widgets = mockStatic(Rs2Widget.class);
             var dialogue = mockStatic(Rs2Dialogue.class))
        {
            f.here.set(GRAND_EXCHANGE);
            tabs.when(Rs2Tab::getCurrentTab).thenReturn(InterfaceTab.CHAT);

            Widget grouping = f.mockOwned(Widget.class);
            Widget selected = f.mockOwned(Widget.class);
            Widget dropdown = f.mockOwned(Widget.class);
            Widget list = f.mockOwned(Widget.class);
            Widget row = f.mockOwned(Widget.class);
            Widget teleport = f.mockOwned(Widget.class);

            AtomicBoolean dropdownOpen = new AtomicBoolean(false);
            AtomicReference<String> selectedText = new AtomicReference<>("Barbarian Assault");
            AtomicReference<Rectangle> invokedBounds = new AtomicReference<>();

            when(selected.getText()).thenAnswer(i -> selectedText.get());
            when(dropdown.getSpriteId()).thenAnswer(i -> dropdownOpen.get() ? 773 : 772);
            when(dropdown.getBounds()).thenReturn(new Rectangle(710, 256, 20, 18));
            when(list.getBounds()).thenReturn(new Rectangle(560, 275, 160, 120));
            when(list.getDynamicChildren()).thenReturn(new Widget[]{row});
            when(row.getText()).thenReturn("TzHaar Fight Pit");
            when(row.getIndex()).thenReturn(29);
            when(row.getBounds()).thenReturn(new Rectangle(565, 310, 140, 16));

            widgets.when(() -> Rs2Widget.getWidget(46333957)).thenReturn(grouping);
            widgets.when(() -> Rs2Widget.getWidget(4980747)).thenReturn(selected);
            widgets.when(() -> Rs2Widget.getWidget(4980760)).thenReturn(dropdown);
            widgets.when(() -> Rs2Widget.getWidget(4980758)).thenReturn(list);
            widgets.when(() -> Rs2Widget.getWidget(4980768)).thenReturn(teleport);
            widgets.when(() -> Rs2Widget.findWidget(eq("tzhaar fight pit"), anyList())).thenReturn(row);
            widgets.when(() -> Rs2Widget.clickWidget(dropdown)).thenAnswer(i -> { dropdownOpen.set(true); return true; });
            widgets.when(() -> Rs2Widget.clickWidget(teleport)).thenAnswer(i -> {
                f.here.set(new WorldPoint(2399, 5177, 0));
                return true;
            });

            f.micro.when(() -> Microbot.doInvoke(any(NewMenuEntry.class), any(Rectangle.class))).thenAnswer(i -> {
                NewMenuEntry entry = i.getArgument(0);
                Rectangle bounds = i.getArgument(1);
                if (entry.getParam1() == 4980758 && entry.getParam0() == 29)
                {
                    invokedBounds.set(bounds);
                    selectedText.set("TzHaar Fight Pit");
                }
                return null;
            });

            Object edge = minigameEdge(GRAND_EXCHANGE, new WorldPoint(2399, 5177, 0), "TzHaar Fight Pit");
            assertEquals("SUCCESS",
                CrashIslandTransportTest.call(f.bridge, "executeMinigame", edge.getClass(), edge).toString());
            assertNotNull(invokedBounds.get(), "Selection must invoke CC_OP Select on 76.22");
            assertEquals(new Rectangle(565, 310, 140, 16), invokedBounds.get(),
                "Selection must target the visible row bounds, never a 1x1 placeholder rectangle");
        }
    }

    @Test void groupingTeleportHandlesSuggestedWorldNoticeAndDeclinesWithoutHopping() throws Exception
    {
        try (var f = new CrashIslandTransportTest.Fixture();
             var bank = mockStatic(net.runelite.client.plugins.microbot.util.bank.Rs2Bank.class);
             var tabs = mockStatic(Rs2Tab.class);
             var widgets = mockStatic(Rs2Widget.class);
             var dialogue = mockStatic(Rs2Dialogue.class))
        {
            f.here.set(GRAND_EXCHANGE);
            tabs.when(Rs2Tab::getCurrentTab).thenReturn(InterfaceTab.CHAT);

            Widget grouping = f.mockOwned(Widget.class);
            Widget selected = f.mockOwned(Widget.class);
            Widget teleport = f.mockOwned(Widget.class);
            Widget noNever = f.mockOwned(Widget.class);
            Widget yesHop = f.mockOwned(Widget.class);
            when(selected.getText()).thenReturn("TzHaar Fight Pit");
            when(noNever.getText()).thenReturn("No, and don't ask again.");
            when(yesHop.getText()).thenReturn("Yes.");
            widgets.when(() -> Rs2Widget.getWidget(46333957)).thenReturn(grouping);
            widgets.when(() -> Rs2Widget.getWidget(4980747)).thenReturn(selected);
            widgets.when(() -> Rs2Widget.getWidget(4980768)).thenReturn(teleport);

            // Stage 0: pre-click -> 1: suggested-world Continue -> 2: option prompt -> 3: landed.
            AtomicInteger stage = new AtomicInteger(0);
            widgets.when(() -> Rs2Widget.clickWidget(teleport)).thenAnswer(i -> { stage.set(1); return true; });
            dialogue.when(Rs2Dialogue::isInDialogue).thenAnswer(i -> stage.get() == 1 || stage.get() == 2);
            dialogue.when(Rs2Dialogue::hasContinue).thenAnswer(i -> stage.get() == 1);
            dialogue.when(Rs2Dialogue::getDialogueText).thenAnswer(i ->
                stage.get() == 1 ? "There may be more players participating in the Fight Pits on World 362." : null);
            dialogue.when(Rs2Dialogue::clickContinue).thenAnswer(i -> { stage.set(2); return null; });
            dialogue.when(Rs2Dialogue::hasSelectAnOption).thenAnswer(i -> stage.get() == 2);
            dialogue.when(Rs2Dialogue::getQuestion).thenReturn("Would you like to hop to World 362?");
            dialogue.when(Rs2Dialogue::getDialogueOptions).thenReturn(List.of(yesHop, noNever));
            dialogue.when(() -> Rs2Dialogue.clickOption("No, and don't ask again.", true)).thenAnswer(i -> {
                stage.set(3);
                f.here.set(new WorldPoint(2399, 5177, 0));
                return true;
            });

            Object edge = minigameEdge(GRAND_EXCHANGE, new WorldPoint(2399, 5177, 0), "TzHaar Fight Pit");
            assertEquals("SUCCESS",
                CrashIslandTransportTest.call(f.bridge, "executeMinigame", edge.getClass(), edge).toString());
            dialogue.verify(Rs2Dialogue::clickContinue, times(1));
            dialogue.verify(() -> Rs2Dialogue.clickOption("No, and don't ask again.", true), times(1));
            dialogue.verify(() -> Rs2Dialogue.clickOption("Yes.", true), never());
            dialogue.verify(() -> Rs2Dialogue.clickOption("Yes."), never());
        }
    }

    @Test void groupingTeleportWaitsForStationaryPlayerAndNormalizesApostropheLabels() throws Exception
    {
        assertTrue(NetworkTransportSupport.minigameNameMatches("Giants' Foundry", "giant's foundry"));
        assertTrue(NetworkTransportSupport.minigameNameMatches("<col=ff8040>TzHaar Fight Pit</col>", "tzhaar fight pit"));
        assertTrue(NetworkTransportSupport.isSuggestedWorldNotice(
            "there may be more players participating in pest control on world 344."));

        try (var f = new CrashIslandTransportTest.Fixture();
             var bank = mockStatic(net.runelite.client.plugins.microbot.util.bank.Rs2Bank.class);
             var tabs = mockStatic(Rs2Tab.class);
             var widgets = mockStatic(Rs2Widget.class);
             var dialogue = mockStatic(Rs2Dialogue.class))
        {
            f.here.set(GRAND_EXCHANGE);
            Player player = f.client.getLocalPlayer();
            AtomicInteger poseCalls = new AtomicInteger(0);
            when(player.getIdlePoseAnimation()).thenReturn(808);
            when(player.getPoseAnimation()).thenAnswer(i -> poseCalls.incrementAndGet() <= 2 ? 824 : 808);

            tabs.when(Rs2Tab::getCurrentTab).thenReturn(InterfaceTab.CHAT);
            Widget grouping = f.mockOwned(Widget.class);
            Widget selected = f.mockOwned(Widget.class);
            Widget teleport = f.mockOwned(Widget.class);
            when(selected.getText()).thenReturn("Pest Control");
            widgets.when(() -> Rs2Widget.getWidget(46333957)).thenReturn(grouping);
            widgets.when(() -> Rs2Widget.getWidget(4980747)).thenReturn(selected);
            widgets.when(() -> Rs2Widget.getWidget(4980768)).thenReturn(teleport);
            AtomicBoolean clickedWhileMoving = new AtomicBoolean();
            widgets.when(() -> Rs2Widget.clickWidget(teleport)).thenAnswer(i -> {
                if (poseCalls.get() <= 2) clickedWhileMoving.set(true);
                f.here.set(new WorldPoint(2658, 2663, 0));
                return true;
            });

            Object edge = minigameEdge(GRAND_EXCHANGE, new WorldPoint(2658, 2663, 0), "Pest Control");
            assertEquals("SUCCESS",
                CrashIslandTransportTest.call(f.bridge, "executeMinigame", edge.getClass(), edge).toString());
            assertFalse(clickedWhileMoving.get(), "Grouping Teleport must not be clicked while player is still moving");
        }
    }

    @Test void preActivationUiFailureRetriesOnceWithoutPermanentSessionBlacklist() throws Exception
    {
        try (var f = new CrashIslandTransportTest.Fixture();
             var bank = mockStatic(net.runelite.client.plugins.microbot.util.bank.Rs2Bank.class);
             var tabs = mockStatic(Rs2Tab.class);
             var widgets = mockStatic(Rs2Widget.class);
             var dialogue = mockStatic(Rs2Dialogue.class))
        {
            f.here.set(GRAND_EXCHANGE);
            tabs.when(Rs2Tab::getCurrentTab).thenReturn(InterfaceTab.CHAT);
            Widget grouping = f.mockOwned(Widget.class);
            Widget selected = f.mockOwned(Widget.class);
            Widget teleport = f.mockOwned(Widget.class);
            when(selected.getText()).thenReturn("TzHaar Fight Pit");
            widgets.when(() -> Rs2Widget.getWidget(46333957)).thenReturn(grouping);
            widgets.when(() -> Rs2Widget.getWidget(4980747)).thenReturn(selected);
            widgets.when(() -> Rs2Widget.getWidget(4980768)).thenReturn(teleport);
            widgets.when(() -> Rs2Widget.clickWidget(teleport)).thenReturn(false);

            Object edge = minigameEdge(GRAND_EXCHANGE, new WorldPoint(2399, 5177, 0), "TzHaar Fight Pit");
            assertEquals("FAILED",
                CrashIslandTransportTest.call(f.bridge, "executeMinigame", edge.getClass(), edge).toString());
            widgets.verify(() -> Rs2Widget.clickWidget(teleport), times(2));
            assertFalse((Boolean) get(f.bridge, "lastMinigameActivated"),
                "Failed teleport button click must not mark minigame as activated");
        }
    }

    @Test void postFailureBankReplanIsBoundedAndMinigamePreviewTriggersWeightedAnalysis() throws Exception
    {
        try (HousePortalRecoveryTest.Fixture f = new HousePortalRecoveryTest.Fixture())
        {
            f.inside.set(false);
            f.playerApi.when(Rs2Player::isTeleBlocked).thenReturn(false);
            EfficientWalkerConfig cfg = (EfficientWalkerConfig) get(f.walker, "config");
            when(cfg.useTeleportations()).thenReturn(true);
            when(cfg.useItemsFromBank()).thenReturn(true);
            set(f.walker, "bankSuppliesAllowed", true);

            Method shouldReplan = WalkerTestReflection.declaredMethod(
                f.coordinator.getClass(), "shouldReplanViaBankAfterFailure", WorldPoint.class);
            shouldReplan.setAccessible(true);
            Method recordReplan = WalkerTestReflection.declaredMethod(
                f.coordinator.getClass(), "recordPostFailureBankReplan", WorldPoint.class);
            recordReplan.setAccessible(true);

            assertTrue((Boolean) shouldReplan.invoke(f.coordinator, TZHAAR_BANK));
            recordReplan.invoke(f.coordinator, TZHAAR_BANK);
            assertTrue((Boolean) shouldReplan.invoke(f.coordinator, TZHAAR_BANK));
            recordReplan.invoke(f.coordinator, TZHAAR_BANK);
            assertFalse((Boolean) shouldReplan.invoke(f.coordinator, TZHAAR_BANK),
                "Post-failure bank replan must stop after bounded cap for the same target");
            assertTrue((Boolean) shouldReplan.invoke(f.coordinator, MOR_UL_REK_INFERNO),
                "New destination must receive a fresh post-failure bank replan budget");

            // Minigame preview with artificially small route cost (45 < 80) must still trigger weighted comparison.
            NetworkTransportSupport mockNet = mock(NetworkTransportSupport.class);
            when(mockNet.activePreviewUsesMinigame()).thenReturn(true);
            Object originalNet = get(f.walker, "networkTransportSupport");
            set(f.walker, "networkTransportSupport", mockNet);
            try
            {
                Method shouldAnalyze = WalkerTestReflection.declaredMethod(
                    f.coordinator.getClass(), "shouldAnalyzeWeightedRoute", WorldPoint.class, int.class);
                shouldAnalyze.setAccessible(true);
                assertTrue((Boolean) shouldAnalyze.invoke(f.coordinator, TZHAAR_BANK, 45),
                    "Minigame preview must trigger weighted route comparison even below 80 tiles");
            }
            finally
            {
                set(f.walker, "networkTransportSupport", originalNet);
            }
        }
    }

    @Test void closedDropdownSpriteRejectsStaleMinigameListUntilSprite773Opens() throws Exception
    {
        try (var f = new CrashIslandTransportTest.Fixture();
             var widgets = mockStatic(Rs2Widget.class))
        {
            Widget dropdown = f.mockOwned(Widget.class);
            Widget list = f.mockOwned(Widget.class);
            Widget row = f.mockOwned(Widget.class);
            when(list.isHidden()).thenReturn(false);
            when(list.getDynamicChildren()).thenReturn(new Widget[]{row});
            widgets.when(() -> Rs2Widget.getWidget(4980760)).thenReturn(dropdown);
            widgets.when(() -> Rs2Widget.getWidget(4980758)).thenReturn(list);

            Method ready = WalkerTestReflection.declaredMethod(NetworkTransportSupport.class, "minigameListReady");
            ready.setAccessible(true);

            // Closed arrow sprite (772) must not treat pre-populated 76.22 children as an open list.
            when(dropdown.getSpriteId()).thenReturn(772);
            assertFalse((Boolean) ready.invoke(f.bridge));

            // Open arrow sprite (773) makes the list ready.
            when(dropdown.getSpriteId()).thenReturn(773);
            assertTrue((Boolean) ready.invoke(f.bridge));
        }
    }

    private static Rs2RouteResult syntheticRoute(WorldPoint start, WorldPoint target, int tiles)
    {
        WorldPoint mid = new WorldPoint(start.getX() + tiles, start.getY(), start.getPlane());
        Rs2RouteResult route = mock(Rs2RouteResult.class);
        when(route.isTargetReached(0)).thenReturn(true);
        when(route.getTerminationReason()).thenReturn(Rs2RouteTermination.TARGET_REACHED);
        when(route.getPath()).thenReturn(List.of(start, target));
        when(route.getSteps()).thenReturn(List.of(Rs2RouteStep.walk(start, mid)));
        return route;
    }

    private static Object minigameEdge(WorldPoint origin, WorldPoint dest, String label) throws Exception
    {
        Class<?> type = Class.forName(NetworkTransportSupport.class.getName() + "$EdgeType");
        Class<?> edge = Class.forName(NetworkTransportSupport.class.getName() + "$NetworkEdge");
        Constructor<?> ctor = edge.getDeclaredConstructor(
            type, WorldPoint.class, WorldPoint.class, String.class, String.class, int.class, int.class);
        ctor.setAccessible(true);
        return ctor.newInstance(Enum.valueOf((Class) type, "MINIGAME"), origin, dest, label, "Grouping", -1, 0);
    }

    private static Object get(Object object, String name) throws Exception
    {
        Field field = WalkerTestReflection.declaredField(object.getClass(), name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static void set(Object object, String name, Object value) throws Exception
    {
        Field field = WalkerTestReflection.declaredField(object.getClass(), name);
        field.setAccessible(true);
        field.set(object, value);
    }
}
