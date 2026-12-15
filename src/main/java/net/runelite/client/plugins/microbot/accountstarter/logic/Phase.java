package net.runelite.client.plugins.microbot.accountstarter.logic;

/** The high-level phase of the run. Always derived from the script's facts, never stored. */
public enum Phase {
    STARTING, PLANNING, CLAIMING, TRAINING, QUEST, RESTOCKING, RECOVERING, WAITING, DONE, STOPPED;

    /**
     * @param kind          kind of the decision being run, null when nothing is running
     * @param restocking    the running activity is a food run
     * @param waiting       planning found nothing to start but a wait (parked retry, quest retry, Harlan) is pending
     * @param recovering    a step just failed and will be tried again
     */
    public static Phase of(boolean stopping, boolean finished, boolean settled, Decision.Kind kind,
                           boolean restocking, boolean waiting, boolean recovering) {
        if (finished) return DONE;
        if (stopping) return STOPPED;
        if (!settled) return STARTING;
        if (kind == null) return waiting ? WAITING : recovering ? RECOVERING : PLANNING;
        if (restocking) return RESTOCKING;
        switch (kind) {
            case CLAIM_AT_JON:
            case STARTER_KIT:
            case USE_LAMP:
            case REDEEM_VOUCHER:
                return CLAIMING;
            case DO_QUEST:
                return QUEST;
            case DO_TASK:
                return TRAINING;
            case WAIT:
                return WAITING;
            default:
                return PLANNING;
        }
    }
}
