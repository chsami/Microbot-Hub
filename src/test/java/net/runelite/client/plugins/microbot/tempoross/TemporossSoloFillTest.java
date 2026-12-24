package net.runelite.client.plugins.microbot.tempoross;

import net.runelite.api.events.GameTick;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class TemporossSoloFillTest
{
    private TemporossConfig previousConfig;
    private State previousState;
    private int previousIntensity;
    private int previousEssence;
    private int previousCooked;
    private int previousForfeit;
    private TemporossConfig config;
    private MockedStatic<Rs2Inventory> inventory;

    @BeforeEach
    void setUp()
    {
        previousConfig = TemporossScript.temporossConfig;
        previousState = TemporossScript.state;
        previousIntensity = TemporossScript.INTENSITY;
        previousEssence = TemporossScript.ESSENCE;
        previousCooked = TemporossScript.cachedCookedFish;
        previousForfeit = TemporossScript.thresholdForfeitIntensity;

        config = mock(TemporossConfig.class);
        inventory = mockStatic(Rs2Inventory.class);
        TemporossScript.temporossConfig = config;
        TemporossScript.INTENSITY = 50;
        TemporossScript.ESSENCE = 100;
        TemporossScript.thresholdForfeitIntensity = 92;
    }

    @AfterEach
    void tearDown()
    {
        inventory.close();
        TemporossScript.temporossConfig = previousConfig;
        TemporossScript.state = previousState;
        TemporossScript.INTENSITY = previousIntensity;
        TemporossScript.ESSENCE = previousEssence;
        TemporossScript.cachedCookedFish = previousCooked;
        TemporossScript.thresholdForfeitIntensity = previousForfeit;
    }

    private void holding(int raw, int cooked)
    {
        inventory.when(() -> Rs2Inventory.count(ItemID.TEMPOROSS_RAW_HARPOONFISH)).thenReturn(raw);
        inventory.when(() -> Rs2Inventory.count(ItemID.TEMPOROSS_HARPOONFISH)).thenReturn(cooked);
        TemporossScript.cachedCookedFish = cooked;
    }

    @Test
    void soloLoadsTheCannonAfterTheThirdCook()
    {
        when(config.solo()).thenReturn(true);
        holding(0, 19);

        assertTrue(State.THIRD_COOK.isComplete());
        assertSame(State.SECOND_FILL, State.THIRD_COOK.next);
        assertFalse(TemporossPlugin.skipsScheduledFill(State.SECOND_FILL, true));
        assertFalse(State.SECOND_FILL.isComplete());
    }

    @Test
    void onlyMassWorldSkipsTheScheduledFill()
    {
        for (State state : State.values())
        {
            assertFalse(TemporossPlugin.skipsScheduledFill(state, true));
            assertEquals(state == State.SECOND_FILL, TemporossPlugin.skipsScheduledFill(state, false));
        }
    }

    @Test
    void soloCooksCompleteWhenTheCatchOvershootsTheTarget()
    {
        when(config.solo()).thenReturn(true);

        holding(1, 20);
        assertTrue(State.THIRD_COOK.isComplete());

        holding(1, 18);
        assertFalse(State.THIRD_COOK.isComplete());
        assertTrue(State.SECOND_COOK.isComplete());

        holding(1, 16);
        assertFalse(State.SECOND_COOK.isComplete());
    }

    @Test
    void massWorldCooksStillWaitForTheWholeBag()
    {
        holding(1, 20);
        assertFalse(State.THIRD_COOK.isComplete());
        assertFalse(State.SECOND_COOK.isComplete());

        holding(0, 21);
        assertTrue(State.THIRD_COOK.isComplete());
        assertTrue(State.SECOND_COOK.isComplete());
    }

    @Test
    void soloDoesNotForfeitWhileHoldingCookedFish()
    {
        when(config.solo()).thenReturn(true);
        TemporossScript.state = State.THIRD_COOK;
        TemporossScript.INTENSITY = 92;

        holding(0, 21);
        assertFalse(TemporossScript.shouldForfeit());

        holding(19, 0);
        assertTrue(TemporossScript.shouldForfeit());
    }

    @Test
    void massWorldForfeitsAtTheThresholdRegardlessOfTheBag()
    {
        TemporossScript.state = State.THIRD_COOK;
        TemporossScript.INTENSITY = 92;
        holding(0, 21);
        assertTrue(TemporossScript.shouldForfeit());

        TemporossScript.INTENSITY = 91;
        assertFalse(TemporossScript.shouldForfeit());
    }

    @Test
    void soloKeepsCookingRawFishWhenTheStormIsHigh()
    {
        when(config.solo()).thenReturn(true);
        TemporossScript.INTENSITY = 92;

        holding(19, 0);
        assertFalse(State.THIRD_COOK.isComplete());

        holding(18, 1);
        assertTrue(State.THIRD_COOK.isComplete());
    }

    @Test
    void massWorldStillEndsTheThirdCookWhenTheStormIsHigh()
    {
        TemporossScript.INTENSITY = 92;
        holding(19, 0);
        assertTrue(State.THIRD_COOK.isComplete());
    }

    @Test
    void soloCooksCompleteWithAShortBagOnceNothingIsRaw()
    {
        when(config.solo()).thenReturn(true);

        holding(0, 12);
        assertTrue(State.THIRD_COOK.isComplete());
        assertTrue(State.SECOND_COOK.isComplete());

        holding(1, 11);
        assertFalse(State.THIRD_COOK.isComplete());
        assertFalse(State.SECOND_COOK.isComplete());
    }

    @Test
    void gameTickMovesSoloToTheCannonAndMassWorldBackToFishing()
    {
        holding(0, 19);

        when(config.solo()).thenReturn(true);
        assertSame(State.SECOND_FILL, stateAfterGameTick(State.THIRD_COOK));
        assertSame(State.SECOND_FILL, stateAfterGameTick(State.SECOND_FILL));

        when(config.solo()).thenReturn(false);
        assertSame(State.THIRD_CATCH, stateAfterGameTick(State.THIRD_COOK));
        assertSame(State.THIRD_CATCH, stateAfterGameTick(State.SECOND_FILL));
    }

    @Test
    void soloBreaksOffTheLoadWhenEnergyIsGone()
    {
        when(config.solo()).thenReturn(true);
        assertSame(State.ATTACK_TEMPOROSS, stateAfterStateLoop(State.SECOND_FILL, 0, 19));
        assertSame(State.SECOND_FILL, stateAfterStateLoop(State.SECOND_FILL, 1, 19));
        assertSame(State.THIRD_COOK, stateAfterStateLoop(State.THIRD_COOK, 1, 19));
    }

    @Test
    void massWorldOnlyBreaksOffTheScheduledLoadForScraps()
    {
        assertSame(State.SECOND_FILL, stateAfterStateLoop(State.SECOND_FILL, 0, 19));
        assertSame(State.ATTACK_TEMPOROSS, stateAfterStateLoop(State.SECOND_FILL, 0, 3));
    }

    private State stateAfterGameTick(State start)
    {
        TemporossWorkArea previousArea = TemporossScript.workArea;
        boolean previousInMinigame = TemporossScript.cachedInMinigame;
        try (MockedStatic<TemporossScript> script = mockStatic(TemporossScript.class);
             MockedStatic<Microbot> microbot = mockStatic(Microbot.class, RETURNS_DEEP_STUBS))
        {
            script.when(TemporossScript::isInMinigame).thenReturn(true);
            microbot.when(() -> Microbot.getRs2NpcCache().query().withId(anyInt()).nearest()).thenReturn(null);
            TemporossScript.workArea = mock(TemporossWorkArea.class);
            TemporossScript.state = start;
            new TemporossPlugin().onGameTick(new GameTick());
            return TemporossScript.state;
        }
        finally
        {
            TemporossScript.workArea = previousArea;
            TemporossScript.cachedInMinigame = previousInMinigame;
        }
    }

    private State stateAfterStateLoop(State start, int energy, int fish)
    {
        int previousEnergy = TemporossScript.ENERGY;
        int previousAll = TemporossScript.cachedAllFish;
        int previousSlots = TemporossScript.cachedTotalSlots;
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class))
        {
            ClientThread clientThread = mock(ClientThread.class);
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            TemporossScript.ENERGY = energy;
            TemporossScript.cachedAllFish = fish;
            TemporossScript.cachedTotalSlots = 22;
            TemporossScript.state = start;
            new TemporossScript().handleStateLoop();
            return TemporossScript.state;
        }
        finally
        {
            TemporossScript.ENERGY = previousEnergy;
            TemporossScript.cachedAllFish = previousAll;
            TemporossScript.cachedTotalSlots = previousSlots;
        }
    }

    @Test
    void soloOnlyHeadsForThePoolOnceEnergyIsGone()
    {
        assertEquals(0, TemporossScript.poolApproachEnergy(true, 2));
        assertEquals(2, TemporossScript.poolApproachEnergy(false, 2));
    }
}
