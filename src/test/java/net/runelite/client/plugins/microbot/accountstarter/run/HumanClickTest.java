package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import org.junit.jupiter.api.Test;

class HumanClickTest {
    @Test
    void pointInsideStaysInsideTheShapeAndClustersNearTheMiddle() {
        // an ellipse: its bounding box has empty corners that would read "Walk here"
        Shape tri = new Ellipse2D.Double(0, 0, 120, 120);
        double sumX = 0, sumY = 0;
        int n = 500;
        for (int i = 0; i < n; i++) {
            Point p = HumanClick.pointInside(tri);
            assertNotNull(p);
            assertTrue(tri.contains(p), "outside the shape: " + p);
            sumX += p.x;
            sumY += p.y;
        }
        // Gaussian about the bounding-box centre (60,60), a sixth of the size wide, clipped to the shape
        assertEquals(60, sumX / n, 8);
        assertEquals(60, sumY / n, 8);
    }

    @Test
    void pointInsideGivesNothingForAnEmptyShape() {
        assertNull(HumanClick.pointInside(new Rectangle(5, 5, 0, 0)));
    }

    @Test
    void leftClickDoesMatchesOptionAndIdIgnoringCaseAndTags() {
        assertTrue(HumanClick.leftClickDoes("Attack", 42, "attack", 42));
        assertTrue(HumanClick.leftClickDoes("<col=ff9040>Talk-to</col>", 7, "Talk-to", 7));
        assertFalse(HumanClick.leftClickDoes("Attack", 41, "Attack", 42), "wrong identifier");
        assertFalse(HumanClick.leftClickDoes("Walk here", 42, "Attack", 42), "wrong option");
        assertFalse(HumanClick.leftClickDoes(null, 42, "Attack", 42));
        assertTrue(HumanClick.leftClickDoes("Mine", 5, "Mine", -1), "-1 matches any identifier");
    }

    @Test
    void leadExtrapolatesTheSlideOverTheTravelTime() {
        // 0.1 px/ms to the right, 0.05 px/ms down; the cursor needs 200 ms to arrive
        Point led = HumanClick.lead(new Point(100, 100), new Point(10, 10), new Point(20, 15), 100, 200);
        assertEquals(new Point(120, 110), led);
    }

    @Test
    void leadIgnoresAJumpFasterThanAnyWalkAndAZeroInterval() {
        Point aim = new Point(100, 100);
        assertEquals(aim, HumanClick.lead(aim, new Point(0, 0), new Point(500, 0), 100, 200), "a snap is not a slide");
        assertEquals(aim, HumanClick.lead(aim, new Point(0, 0), new Point(5, 0), 0, 200));
    }

    @Test
    void roamIsRateLimitedAndRollGated() {
        assertFalse(AntiBan.roamDue(100_000, 100_000 - 1_000, 0.0), "too soon after the last one");
        assertFalse(AntiBan.roamDue(100_000, 0, 0.9), "roll too high");
        assertTrue(AntiBan.roamDue(100_000, 0, 0.001));
    }

    @Test
    void menuRowCountsBottomUpFromTheHeader() {
        // 3 entries, the client lists them bottom-up: index 2 is the first row under the header
        Rectangle first = HumanClick.menuRow(100, 200, 120, 3, 2);
        assertEquals(new Rectangle(106, 200 + 19 + 4, 60, 7), first);
        Rectangle last = HumanClick.menuRow(100, 200, 40, 3, 0);
        assertEquals(106, last.x);
        assertEquals(200 + 19 + 2 * 15 + 4, last.y);
        assertEquals(28, last.width, "a narrow menu trims the row to its width");
    }

    @Test
    void sceneCoordMovesAMultiTileObjectToItsCornerTile() {
        assertEquals(50, HumanClick.sceneCoord(50, 1));
        assertEquals(49, HumanClick.sceneCoord(50, 2));
        assertEquals(49, HumanClick.sceneCoord(50, 3));
    }

    @Test
    void aNeighbourOnAnotherTileDoesNotMatch() {
        assertTrue(HumanClick.onTile(10, 20, 10, 20));
        assertFalse(HumanClick.onTile(11, 20, 10, 20));
        assertFalse(HumanClick.onTile(10, 21, 10, 20));
        assertTrue(HumanClick.onTile(0, 0, -1, -1), "NPCs have no tile to check");
    }

    @Test
    void cursorOnTargetIsByKind() {
        assertTrue(HumanClick.cursorOn(HumanClick.Kind.NPC, "NPC_FIRST_OPTION", 5, 0, 0, 5, -1, -1));
        assertFalse(HumanClick.cursorOn(HumanClick.Kind.NPC, "NPC_FIRST_OPTION", 6, 0, 0, 5, -1, -1));
        assertFalse(HumanClick.cursorOn(HumanClick.Kind.NPC, "WALK", 5, 0, 0, 5, -1, -1));
        assertTrue(HumanClick.cursorOn(HumanClick.Kind.OBJECT, "GAME_OBJECT_FIRST_OPTION", 9, 3, 4, 9, 3, 4));
        assertFalse(HumanClick.cursorOn(HumanClick.Kind.OBJECT, "GAME_OBJECT_FIRST_OPTION", 9, 4, 4, 9, 3, 4));
        // a pile: the top entry may be another item on the same tile
        assertTrue(HumanClick.cursorOn(HumanClick.Kind.ITEM, "GROUND_ITEM_THIRD_OPTION", 995, 3, 4, 1511, 3, 4));
        assertFalse(HumanClick.cursorOn(HumanClick.Kind.ITEM, "GROUND_ITEM_THIRD_OPTION", 995, 5, 4, 1511, 3, 4));
        assertFalse(HumanClick.cursorOn(HumanClick.Kind.ITEM, null, 995, 3, 4, 1511, 3, 4));
    }

    @Test
    void withinKeepsOnlyTheClearPartOfAnOutline() {
        Shape box = new Rectangle(0, 0, 100, 100);
        Shape part = HumanClick.within(box, new Rectangle(50, 0, 100, 100));
        assertNotNull(part);
        assertTrue(part.contains(75, 50));
        assertFalse(part.contains(25, 50));
        assertNull(HumanClick.within(box, new Rectangle(200, 200, 10, 10)), "nothing left");
        assertNull(HumanClick.within(null, new Rectangle(0, 0, 10, 10)));
    }

    @Test
    void withinKeepsATargetBesideAnOverlayInANonLargestRegion() {
        Area clear = new Area(new Rectangle(0, 0, 500, 300));
        clear.subtract(new Area(new Rectangle(100, 0, 400, 300)));   // a big panel: the largest clear block is no longer the left strip
        Shape part = HumanClick.within(new Rectangle(20, 100, 50, 50), clear);
        assertNotNull(part, "the strip beside the panel is still visible");
        assertTrue(part.contains(40, 120));
        assertNull(HumanClick.within(new Rectangle(150, 100, 50, 50), clear), "under the panel");
    }

    @Test
    void outsideMenuIsClearOfTheMenuAndInsideTheCanvas() {
        Rectangle canvas = new Rectangle(0, 0, 800, 600);
        for (Rectangle menu : new Rectangle[] {new Rectangle(300, 200, 120, 90), new Rectangle(700, 100, 100, 90),
                new Rectangle(0, 100, 100, 90), new Rectangle(0, 0, 800, 560)}) {
            for (int i = 0; i < 50; i++) {
                Point p = HumanClick.outsideMenu(menu, canvas);
                assertNotNull(p, "room exists beside " + menu);
                assertTrue(canvas.contains(p) && !menu.contains(p), p + " vs " + menu);
            }
        }
        assertNull(HumanClick.outsideMenu(canvas, canvas), "no room at all");
    }
}
