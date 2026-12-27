package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordedEvent;
import net.runelite.client.plugins.microbot.droscriptmaker.model.HumanRhythmProfile;

/**
 * Automatically calibrates a clean statistical HumanRhythmProfile from a [Dro] Recorder session
 * (inter-click cadence, banking pace, canvas exit rate, and median camera pitch/zoom).
 */
public final class HumanRhythmExtractor
{
    private HumanRhythmExtractor()
    {
    }

    public static HumanRhythmProfile extract(ParsedRecording recording, String primarySkill)
    {
        HumanRhythmProfile profile = new HumanRhythmProfile();
        profile.primarySkill = primarySkill == null ? "" : primarySkill;

        if (recording == null)
        {
            return profile;
        }

        List<Long> clickGaps = new ArrayList<>();
        List<Long> bankGaps = new ArrayList<>();
        long prevClickMs = -1L;
        int prevGroup = -1;

        for (RecordedEvent ev : recording.events)
        {
            if (!"menu_click".equals(ev.type) || ev.consumedAtCapture)
            {
                continue;
            }
            long ms = ev.sessionMs;
            int group = ev.widgetGroupId();
            if (prevClickMs >= 0 && ms > prevClickMs)
            {
                long gap = ms - prevClickMs;
                if (gap >= 140 && gap <= 2500)
                {
                    clickGaps.add(gap);
                    if ((group == 12 || group == 15) && (prevGroup == 12 || prevGroup == 15))
                    {
                        bankGaps.add(gap);
                    }
                }
            }
            prevClickMs = ms;
            prevGroup = group;
        }

        if (clickGaps.size() >= 3)
        {
            long sum = 0;
            for (long g : clickGaps) sum += g;
            double mean = (double) sum / clickGaps.size();
            double var = 0;
            for (long g : clickGaps)
            {
                double diff = g - mean;
                var += diff * diff;
            }
            double std = Math.sqrt(var / clickGaps.size());
            profile.meanReactionMs = clamp((int) Math.round(mean * 0.65), 240, 820);
            profile.stdReactionMs = clamp((int) Math.round(std * 0.55), 80, 280);
        }

        if (bankGaps.size() >= 2)
        {
            long sum = 0;
            for (long g : bankGaps) sum += g;
            profile.meanBankDelayMs = clamp((int) Math.round((double) sum / bankGaps.size() * 0.75), 220, 680);
        }

        // Off-screen parking chance calibrated from observed canvas exits per minute
        double minutes = Math.max(0.5, recording.durationMs / 60_000.0);
        if (recording.mouseExitCount > 0)
        {
            double exitsPerMin = recording.mouseExitCount / minutes;
            profile.offscreenParkChance = Math.max(0.25, Math.min(0.85, 0.30 + exitsPerMin * 0.14));
        }

        if (!recording.cameraPitches.isEmpty())
        {
            profile.preferredCameraPitch = median(recording.cameraPitches);
        }
        if (!recording.cameraScales.isEmpty())
        {
            profile.preferredCameraScale = median(recording.cameraScales);
        }
        return profile;
    }

    private static int median(List<Integer> values)
    {
        List<Integer> copy = new ArrayList<>(values);
        Collections.sort(copy);
        return copy.get(copy.size() / 2);
    }

    private static int clamp(int val, int min, int max)
    {
        return Math.max(min, Math.min(max, val));
    }
}
