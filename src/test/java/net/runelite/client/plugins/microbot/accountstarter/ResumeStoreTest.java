package net.runelite.client.plugins.microbot.accountstarter;

import static org.junit.jupiter.api.Assertions.*;

import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResumeStoreTest {
    @TempDir Path dir;

    @Test
    void resumeRoundTrips() {
        ResumeStore store = new ResumeStore(dir);
        ResumeState s = new ResumeState();
        s.setCurrentTask(ApTask.values()[0].name());
        s.setStarterKitClaimed(true);
        s.setLastJonReply("hello");
        store.save("abc", s);
        assertEquals(s, new ResumeStore(dir).load("abc"));
    }

    @Test
    void corruptFileGivesEmptyState() throws Exception {
        ResumeStore store = new ResumeStore(dir);
        store.save("abc", new ResumeState());
        Files.writeString(dir.resolve("resume-abc.json"), "{not json");
        assertEquals(new ResumeState(), store.load("abc"));
        assertEquals(new ResumeState(), store.load("missing"));
    }

    @Test
    void corruptFileIsSetAsideNotOverwritten() throws Exception {
        Files.writeString(dir.resolve("resume-abc.json"), "{not json");
        assertEquals(new ResumeState(), new ResumeStore(dir).load("abc"));
        assertFalse(Files.exists(dir.resolve("resume-abc.json")));
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> aside = files.filter(f -> f.getFileName().toString().startsWith("resume-abc.json.corrupt-")).collect(Collectors.toList());
            assertEquals(1, aside.size());
            assertEquals("{not json", Files.readString(aside.get(0)));
        }
    }

    @Test
    void oldFileWithoutVersionLoadsAsVersionZero() throws Exception {
        Files.writeString(dir.resolve("resume-abc.json"), "{\"currentTask\":\"DO_TASK\",\"coinsSpent\":120}");
        ResumeState s = new ResumeStore(dir).load("abc");
        assertEquals(0, s.getVersion());
        assertEquals("DO_TASK", s.getCurrentTask());
        assertEquals(120, s.getCoinsSpent());
        assertNull(s.getCombatSpot());
        assertEquals(0L, s.getHarlanClaimMs());
    }

    @Test
    void outOfRangeValuesReadAsDefaults() throws Exception {
        Files.writeString(dir.resolve("resume-abc.json"),
                "{\"version\":1,\"currentTask\":\"NOT_A_TASK\",\"coinsSpent\":-50,\"mudfootStep\":-1,\"harlanClaimMs\":-9}");
        ResumeState s = new ResumeStore(dir).load("abc");
        assertNull(s.getCurrentTask());
        assertEquals(0, s.getCoinsSpent());
        assertEquals(0, s.getMudfootStep());
        assertEquals(0L, s.getHarlanClaimMs());
        assertTrue(Files.exists(dir.resolve("resume-abc.json")), "a valid file with bad values is not set aside");
    }

    @Test
    void aNewStateCarriesTheVersionAndRoundTripsEveryField() {
        ResumeState s = new ResumeState();
        s.setCurrentTask(ApTask.values()[0].name());
        s.setCoinsSpent(250);
        s.setStarterKitClaimed(true);
        s.setLastJonReply("hi");
        s.setMudfootStep(4);
        s.setCombatSpot("Lumbridge cows");
        s.setHarlanClaimMs(123L);
        new ResumeStore(dir).save("abc", s);
        ResumeState back = new ResumeStore(dir).load("abc");
        assertEquals(ResumeState.VERSION, back.getVersion());
        assertEquals(s, back);
    }

    @Test
    void accountsDoNotShareState() {
        ResumeStore store = new ResumeStore(dir);
        ResumeState a = new ResumeState();
        a.setCoinsSpent(10);
        ResumeState b = new ResumeState();
        b.setCoinsSpent(20);
        store.save("a", a);
        store.save("b", b);
        assertEquals(10, store.load("a").getCoinsSpent());
        assertEquals(20, store.load("b").getCoinsSpent());
    }
}
