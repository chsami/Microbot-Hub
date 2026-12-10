package net.runelite.client.plugins.microbot.woodcutting;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AutoWoodcuttingWalkBackBankTest {

    private static final List<BankLocation> BANKS = Arrays.asList(
            BankLocation.LUMBRIDGE_TOP,
            BankLocation.CAMELOT,
            BankLocation.GRAND_EXCHANGE);

    @Test
    void picksTheSeersBankTheWalkFromTheMagicTreesEndsAt() {
        List<WorldPoint> path = Arrays.asList(
                new WorldPoint(2690, 3424, 0),
                new WorldPoint(2710, 3460, 0),
                new WorldPoint(2725, 3492, 0));

        assertEquals(BankLocation.CAMELOT, AutoWoodcuttingScript.bankAtPathEnd(path, BANKS));
    }

    @Test
    void acceptsARouteEndingNextToTheBankTile() {
        List<WorldPoint> path = Collections.singletonList(new WorldPoint(3210, 3221, 2));

        assertEquals(BankLocation.LUMBRIDGE_TOP, AutoWoodcuttingScript.bankAtPathEnd(path, BANKS));
    }

    @Test
    void returnsNothingForAPartialRouteThatStopsShortOfEveryBank() {
        List<WorldPoint> path = Arrays.asList(
                new WorldPoint(2690, 3424, 0),
                new WorldPoint(2700, 3440, 0));

        assertNull(AutoWoodcuttingScript.bankAtPathEnd(path, BANKS));
    }

    @Test
    void returnsNothingWhenNoRouteWasFound() {
        assertNull(AutoWoodcuttingScript.bankAtPathEnd(Collections.emptyList(), BANKS));
        assertNull(AutoWoodcuttingScript.bankAtPathEnd(null, BANKS));
    }

    @Test
    void ignoresBanksTheRouteWasNotPlannedTo() {
        List<WorldPoint> path = Collections.singletonList(new WorldPoint(2725, 3493, 0));

        assertNull(AutoWoodcuttingScript.bankAtPathEnd(path, Collections.singletonList(BankLocation.LUMBRIDGE_TOP)));
    }
}
