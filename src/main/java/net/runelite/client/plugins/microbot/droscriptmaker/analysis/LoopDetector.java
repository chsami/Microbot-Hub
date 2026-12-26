package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;

/**
 * Detects repeated gameplay loops when a user records 2+ cycles while preserving any non-repeating
 * lead-in prefix (e.g. one-time travel/setup) and trailing teardown steps instead of dropping them.
 */
public final class LoopDetector
{
    public static final class LoopDetection
    {
        public final List<ScriptStep> leadInSteps;
        public final List<ScriptStep> canonicalLoop;
        public final List<ScriptStep> trailingSteps;
        public final int loopCount;
        public final boolean extracted;
        public final String summary;

        LoopDetection(
                List<ScriptStep> leadInSteps,
                List<ScriptStep> canonicalLoop,
                List<ScriptStep> trailingSteps,
                int loopCount,
                boolean extracted,
                String summary)
        {
            this.leadInSteps = leadInSteps;
            this.canonicalLoop = canonicalLoop;
            this.trailingSteps = trailingSteps;
            this.loopCount = loopCount;
            this.extracted = extracted;
            this.summary = summary;
        }
    }

    private LoopDetector()
    {
    }

    public static LoopDetection extractCanonicalLoop(List<ScriptStep> fullSteps)
    {
        if (fullSteps == null || fullSteps.size() < 4)
        {
            List<ScriptStep> copy = copyList(fullSteps);
            return new LoopDetection(new ArrayList<>(), copy, new ArrayList<>(), 1, false,
                    "Single sequence (" + copy.size() + " step(s)).");
        }

        List<String> sigs = new ArrayList<>(fullSteps.size());
        for (ScriptStep step : fullSteps)
        {
            sigs.add(signature(step));
        }

        int bestPeriod = -1;
        int bestStart = 0;
        int bestRepeats = 1;
        double bestScore = 0.0;

        int n = sigs.size();
        // Allow arbitrary lead-in prefix (up to half the recording) so long setup/travel before the loop works!
        int maxOffset = Math.max(0, n - 4);
        for (int offset = 0; offset <= maxOffset; offset++)
        {
            int remaining = n - offset;
            int maxPeriod = remaining / 2;
            for (int period = 2; period <= maxPeriod; period++)
            {
                int repeats = countRepeats(sigs, offset, period);
                if (repeats >= 2)
                {
                    int covered = repeats * period;
                    double postOffsetCoverage = (double) covered / (double) remaining;
                    double totalCoverage = (double) covered / (double) n;
                    // Require strong coverage of the repeating body (>= 65%) and meaningful portion of recording (>= 40%)
                    if (postOffsetCoverage >= 0.65 && totalCoverage >= 0.40)
                    {
                        // Prefer full outer trip cycles (containing both work and bank) over tiny inner repeats
                        boolean hasBankInPeriod = containsBank(fullSteps, offset, period);
                        double bankBonus = hasBankInPeriod ? 45.0 : 0.0;
                        double score = totalCoverage * 90.0
                                + postOffsetCoverage * 35.0
                                + repeats * 10.0
                                + Math.min(period, 16) * 1.5
                                + bankBonus;
                        if (score > bestScore)
                        {
                            bestScore = score;
                            bestPeriod = period;
                            bestStart = offset;
                            bestRepeats = repeats;
                        }
                    }
                }
            }
        }

        if (bestPeriod > 0)
        {
            List<ScriptStep> leadIn = new ArrayList<>();
            for (int i = 0; i < bestStart; i++)
            {
                ScriptStep copy = fullSteps.get(i).copy();
                copy.id = "start_" + (i + 1);
                leadIn.add(copy);
            }

            // Prefer the second repetition when available (cleaner than warm-up loop #1)
            int chosenStart = (bestStart + bestPeriod * 2 <= n) ? (bestStart + bestPeriod) : bestStart;
            List<ScriptStep> extracted = new ArrayList<>(bestPeriod);
            for (int i = 0; i < bestPeriod; i++)
            {
                ScriptStep copy = fullSteps.get(chosenStart + i).copy();
                copy.id = "step_" + (i + 1);
                extracted.add(copy);
            }

            int repeatEnd = bestStart + bestRepeats * bestPeriod;
            List<ScriptStep> trailing = new ArrayList<>();
            for (int i = repeatEnd; i < n; i++)
            {
                ScriptStep copy = fullSteps.get(i).copy();
                copy.id = "tail_" + (trailing.size() + 1);
                trailing.add(copy);
            }

            String prefixNote = leadIn.isEmpty() ? "" : (leadIn.size() + " startup + ");
            String summary = "Detected " + bestRepeats + " loops — " + prefixNote
                    + bestPeriod + " loop steps";
            return new LoopDetection(leadIn, extracted, trailing, bestRepeats, true, summary);
        }

        List<ScriptStep> copy = copyList(fullSteps);
        return new LoopDetection(new ArrayList<>(), copy, new ArrayList<>(), 1, false,
                "1 loop (" + copy.size() + " steps)");
    }

    private static boolean containsBank(List<ScriptStep> steps, int start, int period)
    {
        for (int i = start; i < start + period && i < steps.size(); i++)
        {
            switch (steps.get(i).type)
            {
                case BANK_OPEN:
                case BANK_AT_LOCATION:
                case DEPOSIT_BOX_OPEN:
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    private static int countRepeats(List<String> sigs, int offset, int period)
    {
        int repeats = 1;
        int n = sigs.size();
        while (offset + (repeats + 1) * period <= n)
        {
            int matches = 0;
            for (int i = 0; i < period; i++)
            {
                if (sigs.get(offset + i).equals(sigs.get(offset + repeats * period + i)))
                {
                    matches++;
                }
            }
            double similarity = (double) matches / (double) period;
            if (similarity >= 0.80)
            {
                repeats++;
            }
            else
            {
                break;
            }
        }
        return repeats;
    }

    static String signature(ScriptStep step)
    {
        String target = step.targetName == null ? "" : step.targetName.trim().toLowerCase(Locale.ROOT);
        String action = step.action == null ? "" : step.action.trim().toLowerCase(Locale.ROOT);
        switch (step.type)
        {
            case WALK_TO:
                return "WALK:" + (step.worldX / 8) + ":" + (step.worldY / 8) + ":" + step.worldPlane;
            case BANK_OPEN:
            case BANK_DEPOSIT_ALL:
            case BANK_DEPOSIT_EQUIPMENT:
            case BANK_CLOSE:
            case DEPOSIT_BOX_OPEN:
            case DEPOSIT_BOX_DEPOSIT_ALL:
            case DEPOSIT_BOX_CLOSE:
                return step.type.name();
            case BANK_WITHDRAW:
            case BANK_DEPOSIT_ITEM:
                return step.type.name() + ":" + target;
            default:
                return step.type.name() + ":" + action + ":" + target;
        }
    }

    private static List<ScriptStep> copyList(List<ScriptStep> source)
    {
        List<ScriptStep> copy = new ArrayList<>();
        if (source == null)
        {
            return copy;
        }
        for (int i = 0; i < source.size(); i++)
        {
            ScriptStep c = source.get(i).copy();
            c.id = "step_" + (i + 1);
            copy.add(c);
        }
        return copy;
    }
}
