package net.runelite.client.plugins.microbot.accountstarter.logic;

import lombok.Value;

@Value
public class PlannerTuning {
    double noise;
    int claimBatch;
    long blockMinMs;
    long blockMaxMs;
    double buyBuffer;
    int voucherStart;
    boolean gatherFirst;

    public PlannerTuning(double noise, int claimBatch, long blockMinMs, long blockMaxMs, double buyBuffer, int voucherStart) {
        this(noise, claimBatch, blockMinMs, blockMaxMs, buyBuffer, voucherStart, false);
    }

    public PlannerTuning(double noise, int claimBatch, long blockMinMs, long blockMaxMs, double buyBuffer, int voucherStart, boolean gatherFirst) {
        this.noise = noise;
        this.claimBatch = claimBatch;
        this.blockMinMs = blockMinMs;
        this.blockMaxMs = blockMaxMs;
        this.buyBuffer = buyBuffer;
        this.voucherStart = voucherStart;
        this.gatherFirst = gatherFirst;
    }
}
