package net.runelite.client.plugins.microbot.cgprep;

final class LobbyDeposit
{
	static final String ENTRY_REFUSED = "you cannot keep any items";
	static final int MAX_TRIES = 3;
	static final int STORAGE_MAX_TRIES = 2;

	private LobbyDeposit()
	{
	}

	static boolean isEntryRefusal(String message)
	{
		return message != null && message.toLowerCase().contains(ENTRY_REFUSED);
	}

	static boolean giveUp(int fails)
	{
		return fails >= MAX_TRIES;
	}

	static boolean storageGivenUp(int fails)
	{
		return fails >= STORAGE_MAX_TRIES;
	}

	static boolean isGameText(net.runelite.api.ChatMessageType type)
	{
		return type == net.runelite.api.ChatMessageType.GAMEMESSAGE
			|| type == net.runelite.api.ChatMessageType.SPAM
			|| type == net.runelite.api.ChatMessageType.ENGINE
			|| type == net.runelite.api.ChatMessageType.MESBOX
			|| type == net.runelite.api.ChatMessageType.DIALOG;
	}

	static boolean needed(boolean reward, int free, int bankBelowFreeSlots, int chestFails, int carried, boolean wearing, boolean storageFailed)
	{
		if (reward)
		{
			return free < bankBelowFreeSlots || (chestFails >= 2 && free < 8);
		}
		return storageFailed && (carried > 0 || wearing);
	}

	static int storageOption(java.util.List<String> options)
	{
		if (options == null)
		{
			return -1;
		}
		int yes = -1;
		for (int i = 0; i < options.size(); i++)
		{
			String option = options.get(i) == null ? "" : options.get(i).replaceAll("<[^>]*>", "").trim().toLowerCase();
			if (option.startsWith("no"))
			{
				continue;
			}
			if (option.contains("store"))
			{
				return i;
			}
			if (yes < 0 && option.startsWith("yes"))
			{
				yes = i;
			}
		}
		return yes;
	}
}
