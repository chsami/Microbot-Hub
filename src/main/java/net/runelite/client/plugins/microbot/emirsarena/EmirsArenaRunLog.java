package net.runelite.client.plugins.microbot.emirsarena;

import lombok.extern.slf4j.Slf4j;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The bot's diary: one plain text file per session, one line per event.
 * Records what the bot saw, expected and did (OK / MISS). Never account or player names.
 * Folder: ~/.runelite/emirs-logs/
 */
@Slf4j
final class EmirsArenaRunLog
{
	private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");
	private static final DateTimeFormatter LINE = DateTimeFormatter.ofPattern("HH:mm:ss");

	private BufferedWriter out;

	synchronized void open(String version)
	{
		close();
		try
		{
			Path dir = Paths.get(System.getProperty("user.home"), ".runelite", "emirs-logs");
			Files.createDirectories(dir);
			Path file = dir.resolve(LocalDateTime.now().format(FILE) + ".txt");
			out = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			line("SESSION", "Emir's Arena " + version + " started");
		}
		catch (IOException e)
		{
			log.warn("[Emir's Arena] run log could not open: {}", e.getMessage());
			out = null;
		}
	}

	synchronized void line(String tag, String text)
	{
		if (out == null) return;
		try
		{
			out.write(String.format("%s  %-9s %s", LocalDateTime.now().format(LINE), tag, text));
			out.newLine();
			out.flush();
		}
		catch (IOException e)
		{
			log.warn("[Emir's Arena] run log write failed: {}", e.getMessage());
		}
	}

	synchronized void close()
	{
		if (out == null) return;
		line("SESSION", "stopped");
		try
		{
			out.close();
		}
		catch (IOException ignored)
		{
		}
		out = null;
	}
}
