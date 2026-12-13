package net.runelite.client.plugins.microbot.accountstarter.model;

public enum ApPath {
    COMBAT(10228, 10229, 10230, 0),
    GATHERER(10231, 10232, 10233, 0),
    WARRIOR(10500, 10501, 10502, 10517),
    WIZARD(10503, 10504, 10505, 10518),
    RANGER(10506, 10507, 10508, 10519);

    private final int doneVarbit;
    private final int f2pVarbit;
    private final int p2pVarbit;
    private final int selectorVarbit;

    ApPath(int doneVarbit, int f2pVarbit, int p2pVarbit, int selectorVarbit) {
        this.selectorVarbit = selectorVarbit;
        this.doneVarbit = doneVarbit;
        this.f2pVarbit = f2pVarbit;
        this.p2pVarbit = p2pVarbit;
    }

    public int doneVarbit() { return doneVarbit; }
    public int f2pVarbit() { return f2pVarbit; }
    public int p2pVarbit() { return p2pVarbit; }
    /** Non-zero while the account has this path instead of the Combat path. */
    public int selectorVarbit() { return selectorVarbit; }
    public boolean alternative() { return selectorVarbit != 0; }
}
