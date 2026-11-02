package net.runelite.client.plugins.microbot.arceuuslibrary;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.arceuuslibrary.KourendLibraryBridge.Solved;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class EmptyBookcasesTest
{
    private static final WorldPoint PREDICTED = new WorldPoint(1618, 3794, 2);
    private static final WorldPoint OTHER = new WorldPoint(1622, 3816, 2);

    @Test
    void nothingFoundMarksTheBookcaseBeingSearched()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.searching(PREDICTED);

        assertEquals(PREDICTED, empty.onGameMessage(EmptyBookcases.NOTHING_FOUND));
        assertTrue(empty.contains(PREDICTED));
        assertFalse(empty.contains(OTHER));
        assertFalse(empty.isEmpty());
    }

    @Test
    void ignoresMessagesWithoutAPendingSearch()
    {
        EmptyBookcases empty = new EmptyBookcases();

        assertNull(empty.onGameMessage(EmptyBookcases.NOTHING_FOUND));
        assertTrue(empty.isEmpty());
    }

    @Test
    void ignoresUnrelatedMessages()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.searching(PREDICTED);

        assertNull(empty.onGameMessage("You find: Killing of a King."));
        assertFalse(empty.contains(PREDICTED));
    }

    @Test
    void secondNothingFoundDoesNotMarkWithoutANewSearch()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.searching(PREDICTED);
        empty.onGameMessage(EmptyBookcases.NOTHING_FOUND);

        assertNull(empty.onGameMessage(EmptyBookcases.NOTHING_FOUND));
    }

    @Test
    void layoutShiftMessageClearsMarks()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.searching(PREDICTED);
        empty.onGameMessage(EmptyBookcases.NOTHING_FOUND);

        empty.onGameMessage("<col=7f0000>" + EmptyBookcases.LAYOUT_SHIFTED);

        assertFalse(empty.contains(PREDICTED));
        assertTrue(empty.isEmpty());
    }

    @Test
    void solverDroppingToNoDataClearsMarks()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.onSolverState(Solved.COMPLETE);
        empty.searching(PREDICTED);
        empty.onGameMessage(EmptyBookcases.NOTHING_FOUND);

        empty.onSolverState(Solved.COMPLETE);
        assertTrue(empty.contains(PREDICTED));

        empty.onSolverState(Solved.NO_DATA);
        assertFalse(empty.contains(PREDICTED));
    }

    @Test
    void marksMadeWhileNoDataSurviveTheSolverNarrowing()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.onSolverState(Solved.NO_DATA);
        empty.searching(OTHER);
        empty.onGameMessage(EmptyBookcases.NOTHING_FOUND);

        empty.onSolverState(Solved.NO_DATA);
        empty.onSolverState(Solved.INCOMPLETE);
        empty.onSolverState(Solved.COMPLETE);

        assertTrue(empty.contains(OTHER));
    }
}
