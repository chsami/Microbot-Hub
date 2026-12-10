package net.runelite.client.plugins.microbot.banksshopper;

import net.runelite.api.TileObject;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BanksShopperBankPickTest {

    private static final WorldPoint DEPOSIT_BOX = new WorldPoint(2402, 3790, 0);
    private static final WorldPoint BOOTH = new WorldPoint(2416, 3800, 0);

    @Test
    void unreachableClosestBankIsSkippedForReachableOne() {
        Rs2TileObjectModel depositBox = bankObject("Deposit", DEPOSIT_BOX, false);
        Rs2TileObjectModel booth = bankObject("Bank", BOOTH, true);

        assertSame(booth, BanksShopperScript.pickBankObject(Arrays.asList(depositBox, booth), Collections.emptySet()));
    }

    @Test
    void noReachableBankFallsBackToNull() {
        Rs2TileObjectModel depositBox = bankObject("Deposit", DEPOSIT_BOX, false);

        assertNull(BanksShopperScript.pickBankObject(Collections.singletonList(depositBox), Collections.emptySet()));
    }

    @Test
    void bankThatFailedToOpenIsNotPickedAgain() {
        Rs2TileObjectModel depositBox = bankObject("Deposit", DEPOSIT_BOX, true);
        Rs2TileObjectModel booth = bankObject("Bank", BOOTH, true);
        Set<WorldPoint> failed = Collections.singleton(DEPOSIT_BOX);

        assertSame(booth, BanksShopperScript.pickBankObject(Arrays.asList(depositBox, booth), failed));
        verify(depositBox, never()).isReachable();
    }

    @Test
    void objectWithoutBankActionIsNotPicked() {
        Rs2TileObjectModel chest = bankObject("Open", DEPOSIT_BOX, true);

        assertNull(BanksShopperScript.pickBankObject(Collections.singletonList(chest), Collections.emptySet()));
    }

    private static Rs2TileObjectModel bankObject(String action, WorldPoint location, boolean reachable) {
        TileObject tileObject = mock(TileObject.class);
        when(tileObject.getWorldLocation()).thenReturn(location);
        Rs2TileObjectModel object = mock(Rs2TileObjectModel.class);
        when(object.hasAction(anyString())).thenAnswer(invocation -> action.equalsIgnoreCase(invocation.getArgument(0)));
        when(object.getTileObject()).thenReturn(tileObject);
        when(object.isReachable()).thenReturn(reachable);
        return object;
    }
}
