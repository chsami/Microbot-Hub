package net.runelite.client.plugins.microbot.graardor;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.runelite.client.RuneLite;

/**
 * One file per session in {@code .runelite/graardor/}: every in-room tick, every shot, Graardor
 * animation, hitsplat, the player's own clicks, the bot's decisions and clicks. This is the
 * Entry 1 recording, so it's written in every mode. Writes go through one background thread.
 */
public final class TickLog
{
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(TickLog.class);

	private static final int KEEP_FILES = 30;

	private ExecutorService writer;
	private BufferedWriter out;
	private File file;
	private volatile int tick;

	public synchronized void open()
	{
		close();
		File dir = new File(RuneLite.RUNELITE_DIR, "graardor");
		if (!dir.isDirectory() && !dir.mkdirs())
		{
			log.warn("graardor: can't create {}", dir);
			return;
		}
		prune(dir);
		file = new File(dir, "graardor-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".log");
		try
		{
			out = new BufferedWriter(new FileWriter(file, true));
		}
		catch (IOException e)
		{
			log.warn("graardor: can't open {}", file, e);
			out = null;
			return;
		}
		writer = Executors.newSingleThreadExecutor(r ->
		{
			Thread t = new Thread(r, "graardor-log");
			t.setDaemon(true);
			return t;
		});
	}

	public void setTick(int tick)
	{
		this.tick = tick;
	}

	/** {@code t<tick> +<ms into the tick> TYPE body}. */
	public void line(String type, String body)
	{
		line(type, body, -1);
	}

	public void line(String type, String body, long tickStartMs)
	{
		ExecutorService w = writer;
		BufferedWriter o = out;
		if (w == null || o == null || w.isShutdown())
		{
			return;
		}
		long now = System.currentTimeMillis();
		String text = "t" + tick + (tickStartMs > 0 ? " +" + (now - tickStartMs) : "") + " " + type + " " + body;
		try
		{
			w.execute(() ->
			{
				try
				{
					o.write(text);
					o.newLine();
					o.flush();
				}
				catch (IOException ignored)
				{
				}
			});
		}
		catch (java.util.concurrent.RejectedExecutionException ignored)
		{
		}
	}

	public File getFile()
	{
		return file;
	}

	public synchronized void close()
	{
		ExecutorService w = writer;
		writer = null;
		if (w != null)
		{
			w.shutdown();
			try
			{
				w.awaitTermination(2, TimeUnit.SECONDS);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
			}
		}
		if (out != null)
		{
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

	private static void prune(File dir)
	{
		File[] logs = dir.listFiles((d, n) -> n.startsWith("graardor-") && n.endsWith(".log"));
		if (logs == null || logs.length < KEEP_FILES)
		{
			return;
		}
		java.util.Arrays.sort(logs, java.util.Comparator.comparing(File::getName));
		for (int i = 0; i <= logs.length - KEEP_FILES; i++)
		{
			if (!logs[i].delete())
			{
				log.debug("graardor: couldn't delete old log {}", logs[i]);
			}
		}
	}
}
