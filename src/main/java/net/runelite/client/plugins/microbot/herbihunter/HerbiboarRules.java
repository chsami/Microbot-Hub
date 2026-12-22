package net.runelite.client.plugins.microbot.herbihunter;

import java.util.Collection;
import net.runelite.api.ChatMessageType;

/** Pure decisions for the harvest receipt, banking safety and G.E. restock. No client calls, so they are testable. */
final class HerbiboarRules
{
    private HerbiboarRules()
    {
    }

    // Same text and chat types RuneLite's LootTracker matches.
    static final String HARVEST_RECEIPT = "You harvest herbs from the herbiboar, whereupon it escapes.";
    static final int RECLICK_MAX = 2;
    static final long HARVEST_CONFIRM_MS = 20_000;
    /** The character needs a tick or two after a click to start walking; idle before then is not a missed click. */
    static final long RECLICK_MIN_AFTER_CLICK_MS = 1800;
    /** One tick for the chat message to land before an idle character counts as a missed click. */
    static final long RECLICK_CHAT_MARGIN_MS = 700;
    static final int BANK_OPEN_LIMIT = 5;

    static boolean isHarvestReceipt(ChatMessageType type, String message)
    {
        return (type == ChatMessageType.GAMEMESSAGE || type == ChatMessageType.SPAM || type == ChatMessageType.MESBOX)
                && HARVEST_RECEIPT.equals(message);
    }

    /** Click Harvest once more only when nothing is happening, no receipt came and the same boar still offers it. */
    static boolean reclickDue(boolean idle, long idleMs, long reactionMs, boolean receipt, boolean sameBoarOffersHarvest,
                              int extraClicks, long sinceClickMs)
    {
        return idle && !receipt && sameBoarOffersHarvest && extraClicks < RECLICK_MAX
                && sinceClickMs >= RECLICK_MIN_AFTER_CLICK_MS && idleMs >= reactionMs + RECLICK_CHAT_MARGIN_MS;
    }

    static boolean harvestUnconfirmed(long sinceClickMs)
    {
        return sinceClickMs > HARVEST_CONFIRM_MS;
    }

    /** -1 is "not known": a bank not read this session says nothing about what it holds. */
    static int stockOrUnknown(boolean bankLoaded, int count)
    {
        return bankLoaded ? count : -1;
    }

    enum Placement { NOT_PLACED, ONE, AMBIGUOUS }

    /** How many new offers matching ours appeared after a buy attempt: exactly one is ours, anything else is not adopted. */
    static Placement placementOutcome(int newMatches)
    {
        return newMatches == 0 ? Placement.NOT_PLACED : newMatches == 1 ? Placement.ONE : Placement.AMBIGUOUS;
    }

    /** Only a bank known for this opening can say supplies ran out; unknown ends the pass and tries again. */
    static boolean outOfSuppliesVerdict(boolean bankKnown, boolean setupOk, boolean storageMayHold)
    {
        return bankKnown && !setupOk && !storageMayHold;
    }

    enum RestockGate { BUY, LOOK, HAVE_STOCK, NOT_DELIVERED }

    /** At the start of a restock, bank open: confirmed stock anywhere means bank; buy only when both read 0. */
    static RestockGate restockGate(boolean awaitingDelivery, int bankDoses, int storageDoses)
    {
        if (bankDoses > 0 || storageDoses > 0) return RestockGate.HAVE_STOCK;
        if (bankDoses < 0 || storageDoses < 0) return RestockGate.LOOK;
        return awaitingDelivery ? RestockGate.NOT_DELIVERED : RestockGate.BUY;
    }

    /** An offer is ours only if this restock tried a placement, the slot was free before it, and it matches. */
    static boolean adoptable(boolean placementTried, boolean slotWasOccupiedBefore, boolean matches)
    {
        return placementTried && !slotWasOccupiedBefore && matches;
    }

    enum BuyGate { BUY, CLOSE_OFFER_SCREEN, BLOCKED, UNKNOWN }

    static BuyGate buyGate(boolean offersKnown, boolean offerScreenOpen, boolean potionBuyOfferExists)
    {
        if (!offersKnown) return BuyGate.UNKNOWN;
        if (offerScreenOpen) return BuyGate.CLOSE_OFFER_SCREEN;
        return potionBuyOfferExists ? BuyGate.BLOCKED : BuyGate.BUY;
    }

    /** Failures in a row: the bank did not open and the player did not move. */
    static int bankOpenFails(int fails, boolean bankOpened, boolean moved)
    {
        return bankOpened || moved ? 0 : fails + 1;
    }

    static boolean bankOpenGiveUp(int fails)
    {
        return fails >= BANK_OPEN_LIMIT;
    }

    /** The bag holds nothing but the kept slots (sack, secateurs, the player's locked slots). */
    static boolean bagHoldsOnly(Collection<Integer> occupiedSlots, Collection<Integer> keptSlots)
    {
        return keptSlots.containsAll(occupiedSlots);
    }

    /** A bank pass made progress only when a deposit that had to be retried has now completed. */
    static boolean bankPassProgress(boolean depositRetry, boolean bagClean)
    {
        return depositRetry && bagClean;
    }

    /** The player's bank lock options are theirs again once the live values equal the saved ones. */
    static boolean lockOptionsRestored(int savedShow, int savedIgnore, int liveShow, int liveIgnore)
    {
        return savedShow == liveShow && savedIgnore == liveIgnore;
    }

    /** Menu text under the cursor equals the intended action, ignoring colour tags and case; null expects anything. */
    static boolean optionMatches(String expected, String underCursor)
    {
        if (expected == null) return true;
        return underCursor != null && expected.equalsIgnoreCase(underCursor.replaceAll("<[^>]*>", "").trim());
    }
}
