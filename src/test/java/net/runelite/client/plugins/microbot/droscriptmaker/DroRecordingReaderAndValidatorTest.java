package net.runelite.client.plugins.microbot.droscriptmaker;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingDiscovery;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingReader;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordingHealthValidator;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingHealthReport;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingSummary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DroRecordingReaderAndValidatorTest
{
    @TempDir
    Path tempDir;

    @Test
    void readsGzippedSessionAndEventsAndValidatesReady() throws IOException
    {
        Path sessionDir = tempDir.resolve("20261226-101500-000");
        Files.createDirectories(sessionDir);

        String events = String.join("\n",
                "{\"type\":\"session_start\",\"tick\":10,\"sessionMs\":0,\"recorderVersion\":\"1.3\",\"compressed\":true}",
                "{\"type\":\"menu_click\",\"tick\":12,\"sessionMs\":1200,\"option\":\"Chop down\",\"target\":\"<col=ffff>Oak tree\",\"action\":\"GAME_OBJECT_FIRST_OPTION\",\"identifier\":10820,\"param0\":40,\"param1\":50,\"resolvedTarget\":{\"id\":10820,\"world\":{\"x\":3160,\"y\":3420,\"plane\":0},\"objects\":[{\"id\":10820,\"name\":\"Oak tree\"}]},\"player\":{\"world\":{\"x\":3159,\"y\":3420,\"plane\":0}}}",
                "{\"type\":\"stat_changed\",\"tick\":15,\"sessionMs\":3000,\"skill\":\"WOODCUTTING\",\"xp\":1000,\"level\":15}",
                "{\"type\":\"stat_changed\",\"tick\":18,\"sessionMs\":4800,\"skill\":\"WOODCUTTING\",\"xp\":1037,\"level\":15}",
                "{\"type\":\"session_stop\",\"tick\":20,\"sessionMs\":6000,\"droppedLines\":0,\"essentialRecordsLost\":0}"
        ) + "\n";

        String session = String.join("\n",
                "{\"type\":\"tick\",\"tick\":11,\"sessionMs\":600,\"player\":{\"world\":{\"x\":3159,\"y\":3420,\"plane\":0},\"animation\":-1,\"hp\":50,\"hpBase\":50,\"prayer\":43,\"prayerBase\":43},\"inventory\":[{\"slot\":0,\"id\":1351,\"quantity\":1,\"name\":\"Bronze axe\"}],\"scene\":{\"instance\":false}}",
                "{\"type\":\"mouse_moved\",\"tick\":12,\"sessionMs\":900,\"x\":100,\"y\":200}",
                "{\"type\":\"tick\",\"tick\":15,\"sessionMs\":3000,\"player\":{\"world\":{\"x\":3159,\"y\":3420,\"plane\":0},\"animation\":879,\"hp\":50,\"hpBase\":50},\"inventory\":[{\"slot\":0,\"id\":1351,\"quantity\":1,\"name\":\"Bronze axe\"},{\"slot\":1,\"id\":1521,\"quantity\":1,\"name\":\"Oak logs\"}],\"scene\":{\"instance\":false}}"
        ) + "\n";

        writeGzip(sessionDir.resolve("events.jsonl.gz"), events);
        writeGzip(sessionDir.resolve("session.jsonl.gz"), session);

        ParsedRecording parsed = DroRecordingReader.read(sessionDir);
        assertTrue(parsed.hasSessionStart);
        assertTrue(parsed.hasSessionStop);
        assertFalse(parsed.truncatedStream);
        assertEquals(1, parsed.menuClickCount);
        assertEquals(2, parsed.ticks.size());
        assertEquals(37, parsed.skillXpGain.get("WOODCUTTING"));
        assertEquals("Oak logs", parsed.itemNameCatalog.get(1521));

        RecordingHealthReport health = RecordingHealthValidator.validate(parsed);
        assertEquals(RecordingHealthReport.Status.READY, health.status);
        assertTrue(health.warnings.isEmpty());
        assertTrue(health.blockers.isEmpty());

        List<RecordingSummary> discovered = DroRecordingDiscovery.scanRecordings(tempDir);
        assertEquals(1, discovered.size());
        assertEquals("READY", discovered.get(0).healthStatus);
        assertEquals(1, discovered.get(0).menuClickCount);
    }

    @Test
    void recoversGracefullyFromTruncatedUnfinalizedGzip() throws IOException
    {
        Path sessionDir = tempDir.resolve("20261226-102000-000");
        Files.createDirectories(sessionDir);

        String events = String.join("\n",
                "{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0,\"recorderVersion\":\"1.3\",\"compressed\":true}",
                "{\"type\":\"menu_click\",\"tick\":2,\"sessionMs\":600,\"option\":\"Bank\",\"target\":\"Bank booth\",\"action\":\"GAME_OBJECT_SECOND_OPTION\",\"identifier\":10355,\"resolvedTarget\":{\"id\":10355,\"world\":{\"x\":3164,\"y\":3487,\"plane\":0},\"objects\":[{\"id\":10355,\"name\":\"Bank booth\"}]}}"
        ) + "\n";

        byte[] gz = gzipBytes(events);
        // Truncate trailing gzip footer bytes to simulate an unclosed stream
        byte[] truncated = new byte[Math.max(12, gz.length - 6)];
        System.arraycopy(gz, 0, truncated, 0, truncated.length);
        Files.write(sessionDir.resolve("events.jsonl.gz"), truncated);

        ParsedRecording parsed = DroRecordingReader.read(sessionDir);
        assertFalse(parsed.hasSessionStop);

        RecordingHealthReport health = RecordingHealthValidator.validate(parsed);
        // Should warn rather than crashing
        assertNotEquals(RecordingHealthReport.Status.READY, health.status);
    }

    @Test
    void blocksEmptyRecordingWithNoMenuClicks() throws IOException
    {
        Path sessionDir = tempDir.resolve("empty-session");
        Files.createDirectories(sessionDir);
        Files.writeString(sessionDir.resolve("events.jsonl"),
                "{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0}\n{\"type\":\"session_stop\",\"tick\":5,\"sessionMs\":2400}\n",
                StandardCharsets.UTF_8);

        ParsedRecording parsed = DroRecordingReader.read(sessionDir);
        RecordingHealthReport health = RecordingHealthValidator.validate(parsed);
        assertEquals(RecordingHealthReport.Status.BLOCKED, health.status);
        assertFalse(health.blockers.isEmpty());
    }

    private static void writeGzip(Path path, String text) throws IOException
    {
        Files.write(path, gzipBytes(text));
    }

    private static byte[] gzipBytes(String text) throws IOException
    {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(baos);
             OutputStreamWriter w = new OutputStreamWriter(gz, StandardCharsets.UTF_8))
        {
            w.write(text);
        }
        return baos.toByteArray();
    }
}
