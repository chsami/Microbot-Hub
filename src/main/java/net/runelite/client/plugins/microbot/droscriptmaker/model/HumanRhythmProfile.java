package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * Lightweight statistical human cadence automatically calibrated from a [Dro] Recorder session.
 * Drives natural log-normal delays, off-screen mouse parking frequency, and camera framing
 * inside generated JARs with zero manual sliders required.
 */
public class HumanRhythmProfile
{
    public int meanReactionMs = 420;
    public int stdReactionMs = 155;
    public int meanBankDelayMs = 340;
    public double offscreenParkChance = 0.55;
    public int preferredCameraPitch = 280;
    public int preferredCameraScale = 520;
    public String primarySkill = "";
    public int tileJitterRadius = 2;
    public boolean randomizeDropOrder = true;
    public boolean coordinateBreakHandler = true;
}
