package net.runelite.client.plugins.microbot.arceuuslibrary;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.arceuuslibrary.KourendLibraryBridge.Solved;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmptyBookcasesTest
{
    private static final WorldPoint BOOKCASE = new WorldPoint(1618, 3794, 2);
    private static final WorldPoint OTHER = new WorldPoint(1622, 3816, 2);

    @Test
    void recordsSearchedBookcaseWhenNothingIsFound()
    {
        EmptyBookcases empty = new EmptyBookcases();

        assertTrue(empty.recordIfNothingFound(BOOKCASE, EmptyBookcases.NOTHING_FOUND_MESSAGE));

        assertTrue(empty.contains(BOOKCASE));
        assertFalse(empty.contains(OTHER));
        assertFalse(empty.isEmpty());
    }

    @Test
    void ignoresOtherMessagesAndSearchesWithoutTarget()
    {
        EmptyBookcases empty = new EmptyBookcases();

        assertFalse(empty.recordIfNothingFound(BOOKCASE, "You find a book."));
        assertFalse(empty.recordIfNothingFound(null, EmptyBookcases.NOTHING_FOUND_MESSAGE));

        assertTrue(empty.isEmpty());
        assertFalse(empty.contains(null));
    }

    @Test
    void keepsEmptyBookcasesWhileSolverStaysComplete()
    {
        EmptyBookcases empty = new EmptyBookcases();
        empty.recordIfNothingFound(BOOKCASE, EmptyBookcases.NOTHING_FOUND_MESSAGE);

        empty.syncWithSolver(Solved.COMPLETE);

        assertTrue(empty.contains(BOOKCASE));
    }

    @Test
    void forgetsEmptyBookcasesWhenLayoutChanges()
    {
        EmptyBookcases noData = new EmptyBookcases();
        noData.recordIfNothingFound(BOOKCASE, EmptyBookcases.NOTHING_FOUND_MESSAGE);
        noData.syncWithSolver(Solved.NO_DATA);
        assertFalse(noData.contains(BOOKCASE));

        EmptyBookcases incomplete = new EmptyBookcases();
        incomplete.recordIfNothingFound(BOOKCASE, EmptyBookcases.NOTHING_FOUND_MESSAGE);
        incomplete.syncWithSolver(Solved.INCOMPLETE);
        assertFalse(incomplete.contains(BOOKCASE));
    }
}
