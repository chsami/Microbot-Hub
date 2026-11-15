package net.runelite.client.plugins.microbot.cgprep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.runelite.api.ChatMessageType;
import org.junit.jupiter.api.Test;

class LobbyDepositTest
{
	@Test
	void keepsTheLootAndGoesInWithoutTheDepositBox()
	{
		assertFalse(LobbyDeposit.needed(false, 24, 5, 0, 4, false, false));
		assertFalse(LobbyDeposit.needed(false, 28, 5, 0, 0, true, false));
	}

	@Test
	void depositsOnlyAfterTheEntranceFailedToStoreTheItems()
	{
		assertTrue(LobbyDeposit.needed(false, 24, 5, 0, 4, false, true));
		assertTrue(LobbyDeposit.needed(false, 28, 5, 0, 0, true, true));
	}

	@Test
	void goesStraightInWithNothingCarried()
	{
		assertFalse(LobbyDeposit.needed(false, 28, 5, 0, 0, false, false));
		assertFalse(LobbyDeposit.needed(false, 28, 5, 0, 0, false, true));
	}

	@Test
	void opensTheChestFirstWhileThereIsRoom()
	{
		assertFalse(LobbyDeposit.needed(true, 24, 5, 0, 4, false, false));
		assertFalse(LobbyDeposit.needed(true, 24, 5, 0, 4, false, true));
	}

	@Test
	void makesRoomBeforeTheChestWhenTheBagIsNearlyFull()
	{
		assertTrue(LobbyDeposit.needed(true, 4, 5, 0, 24, false, false));
		assertTrue(LobbyDeposit.needed(true, 7, 5, 2, 21, false, false));
		assertFalse(LobbyDeposit.needed(true, 7, 5, 1, 21, false, false));
	}

	@Test
	void picksTheEntranceOptionThatStoresTheItems()
	{
		assertEquals(1, LobbyDeposit.storageOption(List.of("No, I'll use the deposit box.", "<col=ff0000>Store my items</col> and enter.")));
		assertEquals(1, LobbyDeposit.storageOption(List.of("Yes.", "Yes, store them and don't ask again.", "No.")));
		assertEquals(-1, LobbyDeposit.storageOption(List.of("No, don't store them.", "Cancel.")));
		assertEquals(-1, LobbyDeposit.storageOption(List.of()));
		assertEquals(-1, LobbyDeposit.storageOption(null));
	}

	@Test
	void neverAnswersAnOptionThatDoesNotNameStoring()
	{
		assertEquals(-1, LobbyDeposit.storageOption(List.of("Yes.", "No.")));
		assertEquals(-1, LobbyDeposit.storageOption(List.of("Yes, and don't ask again.", "Yes.", "No.")));
		assertEquals(-1, LobbyDeposit.storageOption(List.of("Use the deposit box.", "Cancel.")));
	}

	@Test
	void banksOnceAfterAMissThenTriesTheEntranceAgainOnTheNextRun()
	{
		LobbyDeposit.EntranceStorage storage = new LobbyDeposit.EntranceStorage();
		assertFalse(storage.bankFirst());
		storage.missed();
		assertTrue(storage.bankFirst());
		assertFalse(storage.givenUp());
		storage.runStarted();
		assertFalse(storage.bankFirst());
		assertFalse(storage.givenUp());
	}

	@Test
	void keepsBankingAfterTwoMissesInARowUntilTheRestart()
	{
		LobbyDeposit.EntranceStorage storage = new LobbyDeposit.EntranceStorage();
		storage.missed();
		storage.runStarted();
		storage.missed();
		assertTrue(storage.givenUp());
		storage.runStarted();
		assertTrue(storage.bankFirst());
		storage.runStarted();
		assertTrue(storage.bankFirst());
		storage.reset();
		assertFalse(storage.bankFirst());
		assertFalse(storage.givenUp());
	}

	@Test
	void aStoredRunClearsTheEarlierMiss()
	{
		LobbyDeposit.EntranceStorage storage = new LobbyDeposit.EntranceStorage();
		storage.missed();
		storage.runStarted();
		storage.stored();
		storage.runStarted();
		storage.missed();
		assertFalse(storage.givenUp());
		storage.runStarted();
		assertFalse(storage.bankFirst());
	}

	@Test
	void triesTheEntranceAgainAfterOneMissAndGivesUpAfterTwo()
	{
		assertFalse(LobbyDeposit.storageGivenUp(0));
		assertFalse(LobbyDeposit.storageGivenUp(1));
		assertTrue(LobbyDeposit.storageGivenUp(2));
		assertTrue(LobbyDeposit.storageGivenUp(3));
	}

	@Test
	void recognisesTheEntryRefusal()
	{
		assertTrue(LobbyDeposit.isEntryRefusal("You cannot keep any items whilst you are in the Gauntlet. You may deposit your items in the nearby bank deposit box, or store them here."));
		assertTrue(LobbyDeposit.isEntryRefusal("You cannot keep any items whilst you are<br>in the Gauntlet."));
		assertFalse(LobbyDeposit.isEntryRefusal("Your reward awaits you in the nearby chest."));
		assertFalse(LobbyDeposit.isEntryRefusal(null));
	}

	@Test
	void stopsAfterThreeDepositsThatLeaveItemsBehind()
	{
		assertFalse(LobbyDeposit.giveUp(0));
		assertFalse(LobbyDeposit.giveUp(2));
		assertTrue(LobbyDeposit.giveUp(3));
		assertTrue(LobbyDeposit.giveUp(4));
	}

	@Test
	void readsTheRefusalFromGameTextOnly()
	{
		assertTrue(LobbyDeposit.isGameText(ChatMessageType.GAMEMESSAGE));
		assertTrue(LobbyDeposit.isGameText(ChatMessageType.MESBOX));
		assertTrue(LobbyDeposit.isGameText(ChatMessageType.DIALOG));
		assertTrue(LobbyDeposit.isGameText(ChatMessageType.ENGINE));
		assertTrue(LobbyDeposit.isGameText(ChatMessageType.SPAM));
		assertFalse(LobbyDeposit.isGameText(ChatMessageType.PUBLICCHAT));
	}
}
