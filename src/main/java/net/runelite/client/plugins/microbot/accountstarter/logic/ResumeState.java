package net.runelite.client.plugins.microbot.accountstarter.logic;

import lombok.Data;

@Data
public class ResumeState {
    /** The file format this build writes; a file without a version predates it and reads as 0. */
    public static final int VERSION = 1;

    private int version = VERSION;
    /** An ApTask or Decision.Kind name. */
    private String currentTask;
    private int coinsSpent;
    private boolean starterKitClaimed;
    private String lastJonReply;
    private int mudfootStep;
    /** The fighting spot in use, so a restart (or a trip to the bank and back) returns to the same field. */
    private String combatSpot;
    /** Captain Harlan refuses for 30 minutes, across restarts too. */
    private long harlanClaimMs;
}
