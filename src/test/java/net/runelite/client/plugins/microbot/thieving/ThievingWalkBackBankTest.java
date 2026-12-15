package net.runelite.client.plugins.microbot.thieving;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ThievingWalkBackBankTest {

    private static final List<BankLocation> BANKS = Arrays.asList(
            BankLocation.GRAND_EXCHANGE,
            BankLocation.VARLAMORE_EAST,
            BankLocation.VARLAMORE_WEST);

    @Test
    void picksTheCivitasBankTheWalkFromTheWealthyCitizensEndsAt() {
        List<WorldPoint> path = Arrays.asList(
                new WorldPoint(1689, 3116, 0),
                new WorldPoint(1670, 3117, 0),
                new WorldPoint(1648, 3118, 0));

        assertEquals(BankLocation.VARLAMORE_WEST, ThievingScript.bankAtPathEnd(path, BANKS));
    }

    @Test
    void acceptsARouteEndingNextToTheBankTile() {
        List<WorldPoint> path = Collections.singletonList(new WorldPoint(1781, 3095, 0));

        assertEquals(BankLocation.VARLAMORE_EAST, ThievingScript.bankAtPathEnd(path, BANKS));
    }

    @Test
    void returnsNothingForAPartialRouteThatStopsShortOfEveryBank() {
        List<WorldPoint> path = Arrays.asList(
                new WorldPoint(1689, 3116, 0),
                new WorldPoint(1680, 3116, 0));

        assertNull(ThievingScript.bankAtPathEnd(path, BANKS));
    }

    @Test
    void returnsNothingWhenNoRouteWasFound() {
        assertNull(ThievingScript.bankAtPathEnd(Collections.emptyList(), BANKS));
        assertNull(ThievingScript.bankAtPathEnd(null, BANKS));
    }

    @Test
    void ignoresBanksTheRouteWasNotPlannedTo() {
        List<WorldPoint> path = Collections.singletonList(new WorldPoint(1647, 3118, 0));

        assertNull(ThievingScript.bankAtPathEnd(path, Collections.singletonList(BankLocation.GRAND_EXCHANGE)));
    }
}
