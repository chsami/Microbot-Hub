package net.runelite.client.plugins.microbot.cluesolver;

import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameTick;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.plugins.cluescrolls.ClueScrollPlugin;
import net.runelite.client.plugins.cluescrolls.clues.CrypticClue;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.cluesolver.cluetask.CrypticClueTask;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class CrypticClueTaskTest {

    private static final WorldPoint LOCATION = new WorldPoint(3285, 3934, 0);
    private static final WorldPoint FAR_LOCATION = new WorldPoint(3200, 3200, 0);

    private final AtomicBoolean onClientThread = new AtomicBoolean(false);
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Walker> walker;
    private ClueScrollPlugin clueScrollPlugin;
    private CrypticClue clue;
    private Client client;

    @BeforeEach
    void setUp() {
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenAnswer(invocation -> {
            onClientThread.set(true);
            try {
                return Optional.ofNullable(((Callable<?>) invocation.getArgument(0)).call());
            } finally {
                onClientThread.set(false);
            }
        });
        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        walker = mockStatic(Rs2Walker.class);
        walker.when(() -> Rs2Walker.walkTo(any(WorldPoint.class))).thenReturn(true);

        Player player = mock(Player.class);
        when(player.getWorldLocation()).thenReturn(LOCATION);
        client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(player);

        clueScrollPlugin = mock(ClueScrollPlugin.class);
        clue = mock(CrypticClue.class);
        when(clue.getObjectId()).thenReturn(-1);
    }

    @AfterEach
    void tearDown() {
        walker.close();
        microbot.close();
    }

    @Test
    void missingLocationWhileWalkingRetriesInsteadOfFailing() {
        AtomicBoolean locationKnown = new AtomicBoolean(true);
        when(clue.getLocation(clueScrollPlugin)).thenAnswer(invocation -> {
            if (!onClientThread.get()) {
                throw new IllegalStateException("must be called on client thread");
            }
            return locationKnown.get() ? LOCATION : null;
        });

        CrypticClueTask task = newTask();
        CompletableFuture<Boolean> result = start(task);
        walker.verify(() -> Rs2Walker.walkTo(LOCATION));

        locationKnown.set(false);
        task.onGameTick(new GameTick());
        assertFalse(result.isDone());

        locationKnown.set(true);
        task.onGameTick(new GameTick());
        assertTrue(result.isDone());
        assertTrue(result.join());
        assertFalse(task.hasUnknownLocation());
    }

    @Test
    void locationMissingForTenTicksFailsTheTask() {
        AtomicReference<WorldPoint> location = new AtomicReference<>(LOCATION);
        when(clue.getLocation(clueScrollPlugin)).thenAnswer(invocation -> location.get());

        CrypticClueTask task = newTask();
        CompletableFuture<Boolean> result = start(task);

        location.set(null);
        tick(task, 9);
        assertFalse(result.isDone());

        tick(task, 1);
        assertTrue(result.isDone());
        assertFalse(result.join());
        assertTrue(task.hasUnknownLocation());
    }

    @Test
    void locationUnknownAtStartFailsWithUnknownLocation() {
        when(clue.getLocation(clueScrollPlugin)).thenReturn(null);

        CrypticClueTask task = newTask();
        CompletableFuture<Boolean> result = start(task);

        assertTrue(result.isDone());
        assertFalse(result.join());
        assertTrue(task.hasUnknownLocation());
        walker.verifyNoInteractions();
    }

    @Test
    void locationReturningResetsTheMissingCount() {
        AtomicReference<WorldPoint> location = new AtomicReference<>(FAR_LOCATION);
        when(clue.getLocation(clueScrollPlugin)).thenAnswer(invocation -> location.get());

        CrypticClueTask task = newTask();
        CompletableFuture<Boolean> result = start(task);

        location.set(null);
        tick(task, 9);
        location.set(FAR_LOCATION);
        tick(task, 1);
        location.set(null);
        tick(task, 9);
        assertFalse(result.isDone());

        tick(task, 1);
        assertTrue(result.isDone());
        assertFalse(result.join());
    }

    private void tick(CrypticClueTask task, int count) {
        for (int i = 0; i < count; i++) {
            task.onGameTick(new GameTick());
        }
    }

    private CrypticClueTask newTask() {
        return new CrypticClueTask(client, clue, clueScrollPlugin, null,
                mock(EventBus.class), new DirectExecutor());
    }

    private CompletableFuture<Boolean> start(CrypticClueTask task) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        task.setFuture(result);
        task.run();
        return result;
    }

    private static final class DirectExecutor extends AbstractExecutorService {
        @Override
        public void execute(Runnable command) {
            command.run();
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return Collections.emptyList();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }
}
