package net.runelite.client.plugins.microbot.emirsarena;

import net.runelite.client.RuneLite;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Pacing for the script's waits, built on Microbot's own anti-ban (Rs2Antiban: natural mouse, fatigue, random
 * mouse drift) plus plain gaussian spreads around the means each call site asks for. Nothing here is tied to the
 * account; it is the client's shared humanisation. The scene decides the room: LOW scenes (offer, staging, arena)
 * never get long tails, because there the script's timing comes first.
 */
public class Pacing
{
	public enum Room { LOW, MEDIUM, HIGH }

	public boolean loaded;
	private long sessionStartMs;

	/** Called once the account is known. Sets up Microbot's anti-ban for this script. */
	public void load(long accountHash)
	{
		sessionStartMs = System.currentTimeMillis();
		Rs2Antiban.resetAntibanSettings();
		Rs2Antiban.antibanSetupTemplates.applyGeneralBasicSetup(); // natural mouse + fatigue, no micro-breaks (the loop has its own idle habits)
		Rs2AntibanSettings.moveMouseRandomlyChance = 0.0; // the script decides when to drift the mouse
		loaded = true;
	}

	/** A wait around {@code mean} ms, clamped to [min, max]. HIGH rooms may drift long now and then. */
	public int pauseMs(int mean, int min, int max, Room room)
	{
		double hours = (System.currentTimeMillis() - sessionStartMs) / 3_600_000.0;
		double m = mean * (1 + 0.05 * Math.min(hours, 4)); // a touch slower as the session goes on
		int ms = Rs2Random.randomGaussian(m, m * 0.25);
		if (room == Room.HIGH && Rs2Random.dicePercentage(8))
		{
			ms = Rs2Random.between((int) (m * 1.8), (int) (m * 3.0)); // a look away
		}
		int hiCap = room == Room.LOW ? Math.min(max, (int) (m * 1.6)) : max;
		return (int) Math.max(min, Math.min(hiCap, ms));
	}

	public void noteMiss() { /* the shared anti-ban has no per-account memory; nothing to note */ }

	public long nextFidgetMs(double baseMean)
	{
		return Math.max(5_000, Rs2Random.randomGaussian(baseMean, baseMean * 0.35));
	}

	public long nextStrollMs()
	{
		return Math.max(15_000, Rs2Random.randomGaussian(42_000, 12_000));
	}

	public boolean fidgetIsMouse()
	{
		return Rs2Random.dicePercentage(50);
	}

	/** Index into the script's four peek tabs: skills, inventory, equipment, friends. */
	public int pickPeek()
	{
		return Rs2Random.between(0, 3);
	}

	public long glanceMs()
	{
		return Math.max(400, Rs2Random.randomGaussian(1_100, 350));
	}

	public String describe()
	{
		return "public pacing: Microbot anti-ban (natural mouse, fatigue), gaussian waits around each scene's mean";
	}

	/**
	 * Six hex characters standing in for a player name in the run log, salted per install so the log never holds
	 * names and codes cannot be looked up across installs.
	 */
	public static String anonCode(String name)
	{
		try
		{
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			md.update(salt());
			byte[] b = md.digest(name.getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < 3; i++) sb.append(String.format("%02x", b[i]));
			return sb.toString();
		}
		catch (Exception e)
		{
			return "??????";
		}
	}

	private static byte[] saltCache;

	private static synchronized byte[] salt() throws Exception
	{
		if (saltCache != null) return saltCache;
		Path dir = RuneLite.RUNELITE_DIR.toPath().resolve("emirs-arena");
		Path p = dir.resolve("salt.txt");
		if (Files.exists(p))
		{
			saltCache = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).trim().getBytes(StandardCharsets.UTF_8);
			return saltCache;
		}
		Files.createDirectories(dir);
		byte[] raw = new byte[16];
		new SecureRandom().nextBytes(raw);
		StringBuilder sb = new StringBuilder();
		for (byte x : raw) sb.append(String.format("%02x", x));
		Files.write(p, sb.toString().getBytes(StandardCharsets.UTF_8));
		saltCache = sb.toString().getBytes(StandardCharsets.UTF_8);
		return saltCache;
	}
}
