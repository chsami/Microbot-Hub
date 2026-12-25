package net.runelite.client.plugins.microbot.gotr;

import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.gotr.data.CellType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GotrCellTypeTest
{
    @Test
    void placeableEmptyTileIsTierZero()
    {
        assertEquals(0, CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_INACTIVE));
    }

    @Test
    void noOptionEmptyTileIsNotAShield()
    {
        assertEquals(-1, CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_INACTIVE_NOOP));
    }

    @Test
    void anyChargedCellUpgradesAnEmptyTile()
    {
        int emptyTier = CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_INACTIVE);
        for (int cell : CellType.PoweredCellList())
        {
            assertTrue(emptyTier >= 0 && emptyTier < CellType.GetCellTier(cell));
        }
    }

    @Test
    void poweredTilesKeepTheirTier()
    {
        assertEquals(1, CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_TIER1));
        assertEquals(2, CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_TIER2));
        assertEquals(3, CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_TIER3));
        assertEquals(4, CellType.GetShieldTier(ObjectID.GOTR_CELL_TILE_TIER4));
    }
}
