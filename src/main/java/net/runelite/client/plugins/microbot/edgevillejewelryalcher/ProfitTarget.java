package net.runelite.client.plugins.microbot.edgevillejewelryalcher;

public enum ProfitTarget {
    LOW("Low (~80 gp/amulet)", 80),
    MEDIUM("Medium (~150 gp/amulet)", 150),
    HIGH("High (~210 gp/amulet)", 210);

    private final String displayName;
    private final int minProfitGp;

    ProfitTarget(String displayName, int minProfitGp) {
        this.displayName = displayName;
        this.minProfitGp = minProfitGp;
    }

    public int getMinProfitGp() {
        return minProfitGp;
    }

    public ProfitTarget nextLower() {
        switch (this) {
            case HIGH:
                return MEDIUM;
            case MEDIUM:
                return LOW;
            default:
                return null;
        }
    }

    @Override
    public String toString() {
        return displayName;
    }
}
