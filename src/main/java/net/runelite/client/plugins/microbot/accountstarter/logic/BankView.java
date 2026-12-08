package net.runelite.client.plugins.microbot.accountstarter.logic;

/** What the snapshot knows of the bank. An empty bank that was opened is LIVE and empty, not UNKNOWN. */
public enum BankView {
    /** Never read: the bank map says nothing. */
    UNKNOWN,
    /** Mirrored from an earlier open: planning may use it, the next open confirms it. */
    REMEMBERED,
    /** Open and verified this session: the contents are what the server holds. */
    LIVE;

    /** The Rs2Bank epoch counts container snapshots; an open bank whose mirror was verified is live. */
    public static BankView of(boolean epochSeen, boolean open, boolean verified) {
        if (!epochSeen) return UNKNOWN;
        return open && verified ? LIVE : REMEMBERED;
    }
}
