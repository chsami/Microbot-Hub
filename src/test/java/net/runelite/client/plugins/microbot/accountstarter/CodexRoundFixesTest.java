package net.runelite.client.plugins.microbot.accountstarter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.runelite.client.plugins.microbot.accountstarter.AccountStarterScript.RetaliateRestore;
import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Retaliate restore generations, the stop-request cap and unsupported resume versions. */
class CodexRoundFixesTest {
    @TempDir Path dir;

    @Test
    void theRestoreThreadActsOnlyWhileNoNewerRunStarted() {
        RetaliateRestore r = new RetaliateRestore();
        int first = r.begin();
        r.owe();
        assertTrue(r.claim(first), "no newer run: the shutdown thread restores");
        assertFalse(r.claim(first), "once only");
        assertFalse(r.inherit(), "nothing left owed");
    }

    @Test
    void aQuickRestartTakesTheRestoreOver() {
        RetaliateRestore r = new RetaliateRestore();
        int first = r.begin();
        r.owe();
        r.begin();
        assertTrue(r.inherit(), "the newer run now owes the restore");
        assertFalse(r.claim(first), "the old thread stands down");
    }

    @Test
    void aStaleThreadCannotClaimEvenWhenTheNewRunHasNotInheritedYet() {
        RetaliateRestore r = new RetaliateRestore();
        int first = r.begin();
        r.owe();
        r.begin();
        assertFalse(r.claim(first));
        assertTrue(r.inherit());
    }

    @Test
    void stopIsAskedTenTimesAtMost() {
        int requests = 1;
        int retries = 0;
        while (AccountStarterScript.mayAskAgain(retries)) {
            retries++;
            requests++;
        }
        assertEquals(AccountStarterScript.MAX_STOP_REQUESTS, requests);
        assertEquals(10, requests);
    }

    @Test
    void aNewerResumeVersionIsKeptAsideNotOverwritten() throws Exception {
        String newer = "{\"version\":" + (ResumeState.VERSION + 1) + ",\"coinsSpent\":120,\"futureField\":true}";
        Files.writeString(dir.resolve("resume-abc.json"), newer);
        ResumeStore store = new ResumeStore(dir);
        assertEquals(new ResumeState(), store.load("abc"));
        store.save("abc", new ResumeState());
        List<Path> aside = aside();
        assertEquals(1, aside.size());
        assertEquals(newer, Files.readString(aside.get(0)), "the newer file is kept whole");
    }

    @Test
    void anInvalidResumeVersionIsKeptAside() throws Exception {
        Files.writeString(dir.resolve("resume-abc.json"), "{\"version\":\"two\",\"coinsSpent\":120}");
        assertEquals(new ResumeState(), new ResumeStore(dir).load("abc"));
        assertEquals(1, aside().size());
        assertFalse(Files.exists(dir.resolve("resume-abc.json")));
    }

    @Test
    void versionOneIsReadAsWritten() throws Exception {
        Files.writeString(dir.resolve("resume-abc.json"), "{\"version\":1,\"coinsSpent\":120}");
        assertEquals(120, new ResumeStore(dir).load("abc").getCoinsSpent());
        assertTrue(aside().isEmpty());
    }

    private List<Path> aside() throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().startsWith("resume-abc.json.unsupported-")).collect(Collectors.toList());
        }
    }
}
