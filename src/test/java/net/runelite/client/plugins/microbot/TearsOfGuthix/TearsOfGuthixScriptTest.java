package net.runelite.client.plugins.microbot.TearsOfGuthix;

import net.runelite.api.DecorativeObject;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ObjectID;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TearsOfGuthixScriptTest {
    private static final WorldPoint NORTH_STREAM = new WorldPoint(3258, 9520, 2);

    @Test
    void despawnedStreamIsNoLongerLive() {
        DecorativeObject stream = stream(ObjectID.TOG_WEEPING_WALL_GOOD_R);
        Map<DecorativeObject, Instant> streams = new HashMap<>();
        streams.put(stream, Instant.now());
        assertTrue(TearsOfGuthixScript.isLiveBlueStream(streams, stream));

        streams.remove(stream);
        assertFalse(TearsOfGuthixScript.isLiveBlueStream(streams, stream));
    }

    @Test
    void greenStreamIsNeverLiveBlue() {
        DecorativeObject stream = stream(ObjectID.TOG_WEEPING_WALL_BAD_L);
        assertFalse(TearsOfGuthixScript.isLiveBlueStream(Map.of(stream, Instant.now()), stream));
    }

    @Test
    void collectingCountsOnlyInFrontOfTheSelectedStream() {
        assertTrue(TearsOfGuthixScript.isCollectingFrom(2043, new WorldPoint(3258, 9519, 2), NORTH_STREAM));
        assertFalse(TearsOfGuthixScript.isCollectingFrom(2043, new WorldPoint(3259, 9519, 2), NORTH_STREAM));
        assertFalse(TearsOfGuthixScript.isCollectingFrom(2043, new WorldPoint(3258, 9515, 2), NORTH_STREAM));
        assertFalse(TearsOfGuthixScript.isCollectingFrom(2044, new WorldPoint(3258, 9519, 2), NORTH_STREAM));
    }

    @Test
    void staysOnLiveStreamUntilItIsAboutToEnd() {
        assertFalse(TearsOfGuthixScript.shouldLeaveStream(5, 9));
        assertFalse(TearsOfGuthixScript.shouldLeaveStream(1, 1));
        assertFalse(TearsOfGuthixScript.shouldLeaveStream(1, 3));
        assertTrue(TearsOfGuthixScript.shouldLeaveStream(1, 8));
    }

    @Test
    void keepsWalkingToSelectedStreamWhenAFresherOneSpawns() {
        DecorativeObject selected = stream(ObjectID.TOG_WEEPING_WALL_GOOD_R);
        DecorativeObject fresher = stream(ObjectID.TOG_WEEPING_WALL_GOOD_L);

        assertSame(selected, TearsOfGuthixScript.chooseStream(selected, 7, fresher, 9));
        assertSame(fresher, TearsOfGuthixScript.chooseStream(selected, 1, fresher, 9));
        assertSame(fresher, TearsOfGuthixScript.chooseStream(null, 0, fresher, 9));
    }

    private static DecorativeObject stream(int id) {
        DecorativeObject stream = mock(DecorativeObject.class);
        when(stream.getId()).thenReturn(id);
        return stream;
    }
}
