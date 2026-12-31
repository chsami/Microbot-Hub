package net.runelite.client.plugins.microbot.karambwans;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.karambwans.enums.KarambwanBankLocation;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GabulhasKarambwansScriptTest {
    private static final WorldPoint ZANARIS_BANK = new WorldPoint(2381, 4455, 0);
    private static final int MAX_WALK_TO_BANK_ATTEMPTS = 3;

    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        logger = (Logger) LoggerFactory.getLogger(GabulhasKarambwansScript.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        GabulhasKarambwansInfo.botStatus = GabulhasKarambwansInfo.states.FISHING;
        GabulhasKarambwansInfo.fishingProblem = null;
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        GabulhasKarambwansInfo.botStatus = null;
        GabulhasKarambwansInfo.fishingProblem = null;
    }

    private static GabulhasKarambwansScript startedScript() {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        doReturn(mock(ScheduledFuture.class)).when(executor).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        GabulhasKarambwansScript script = new GabulhasKarambwansScript() {{
            scheduledExecutorService = executor;
        }};
        GabulhasKarambwansConfig config = mock(GabulhasKarambwansConfig.class);
        when(config.bankLocation()).thenReturn(KarambwanBankLocation.NONE);
        script.run(config);
        return script;
    }

    @Test
    void failedWalksToZanarisBankAreRetriedThenFallBackToNearestBank() {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
                 MockedStatic<Rs2Antiban> antiban = mockStatic(Rs2Antiban.class);
                 MockedStatic<Rs2Player> rs2Player = mockStatic(Rs2Player.class);
                 MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
                 MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
                rs2Player.when(() -> Rs2Player.isInArea(any(WorldPoint.class), anyInt())).thenReturn(false);
                walker.when(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt())).thenReturn(false);

                startedScript().doBank();

                walker.verify(() -> Rs2Walker.walkTo(ZANARIS_BANK, 3), times(MAX_WALK_TO_BANK_ATTEMPTS));
                bank.verify(Rs2Bank::walkToBankAndUseBank);
                bank.verify(Rs2Bank::openBank);
            }
        });
    }

    @Test
    void arrivingOnTheFirstWalkWalksOnlyOnce() {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
                 MockedStatic<Rs2Antiban> antiban = mockStatic(Rs2Antiban.class);
                 MockedStatic<Rs2Player> rs2Player = mockStatic(Rs2Player.class);
                 MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
                 MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
                rs2Player.when(() -> Rs2Player.isInArea(any(WorldPoint.class), anyInt())).thenReturn(false);
                walker.when(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt())).thenReturn(true);
                bank.when(Rs2Bank::walkToBankAndUseBank).thenReturn(true);

                startedScript().doBank();

                walker.verify(() -> Rs2Walker.walkTo(ZANARIS_BANK, 3), times(1));
                bank.verify(Rs2Bank::walkToBankAndUseBank);
                bank.verify(Rs2Bank::openBank, times(0));
            }
        });
    }

    @Test
    void nearestFishingSpotIsClicked() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            Rs2NpcModel fishingSpot = mock(Rs2NpcModel.class);
            when(fishingSpot.click("Fish")).thenReturn(true);
            stubNearestFishingSpot(microbot, fishingSpot);

            new GabulhasKarambwansScript().interactWithFishingSpot();

            verify(fishingSpot).click("Fish");
            assertEquals(List.of(), warnings());
            assertEquals("FISHING", GabulhasKarambwansInfo.statusText());
        }
    }

    @Test
    void repeatedFailedClicksWarnOnceUntilAClickSucceeds() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            Rs2NpcModel fishingSpot = mock(Rs2NpcModel.class);
            when(fishingSpot.click("Fish")).thenReturn(false, false, true, false);
            stubNearestFishingSpot(microbot, fishingSpot);
            GabulhasKarambwansScript script = new GabulhasKarambwansScript();
            String warning = FishingProblem.CLICK_FAILED.getMessage();

            script.interactWithFishingSpot();
            script.interactWithFishingSpot();
            assertEquals(List.of(warning), warnings());
            assertEquals("RETRYING FISHING SPOT", GabulhasKarambwansInfo.statusText());

            script.interactWithFishingSpot();
            assertEquals("FISHING", GabulhasKarambwansInfo.statusText());

            script.interactWithFishingSpot();
            assertEquals(List.of(warning, warning), warnings());
        }
    }

    @Test
    void missingFishingSpotWarnsOnceAndANewProblemWarnsAgain() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            GabulhasKarambwansScript script = new GabulhasKarambwansScript();
            stubNearestFishingSpot(microbot, null);

            script.interactWithFishingSpot();
            script.interactWithFishingSpot();
            assertEquals(List.of(FishingProblem.NO_SPOT.getMessage()), warnings());
            assertEquals("LOOKING FOR FISHING SPOT", GabulhasKarambwansInfo.statusText());

            stubNearestFishingSpot(microbot, mock(Rs2NpcModel.class));
            script.interactWithFishingSpot();
            assertEquals(List.of(FishingProblem.NO_SPOT.getMessage(), FishingProblem.CLICK_FAILED.getMessage()), warnings());
        }
    }

    @Test
    void fishingProblemIsNotShownOutsideFishingAndIsClearedOnStart() {
        GabulhasKarambwansInfo.fishingProblem = FishingProblem.NO_SPOT;
        GabulhasKarambwansInfo.botStatus = GabulhasKarambwansInfo.states.WALKING_TO_BANK;
        assertEquals("WALKING TO BANK", GabulhasKarambwansInfo.statusText());

        GabulhasKarambwansInfo.botStatus = GabulhasKarambwansInfo.states.FISHING;
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Antiban> antiban = mockStatic(Rs2Antiban.class)) {
            startedScript();
        }
        assertEquals("FISHING", GabulhasKarambwansInfo.statusText());
    }

    private List<String> warnings() {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.toList());
    }

    private static void stubNearestFishingSpot(MockedStatic<Microbot> microbot, Rs2NpcModel fishingSpot) {
        Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
        when(query.withId(NpcID._0_45_48_KARAMBWAN)).thenReturn(query);
        when(query.nearestOnClientThread()).thenReturn(fishingSpot);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(query);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
    }
}
