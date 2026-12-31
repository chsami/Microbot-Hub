package net.runelite.client.plugins.microbot.karambwans;

public class GabulhasKarambwansInfo {
    public static states botStatus;
    static volatile FishingProblem fishingProblem;


    public enum states {
        FISHING,
        WALKING_TO_RING_TO_BANK,
        WALKING_TO_BANK,
        BANKING,
        WALKING_TO_FISH,
        }

    static String statusText() {
        FishingProblem problem = fishingProblem;
        if (botStatus == states.FISHING && problem != null) {
            return problem.getStatus();
        }
        return botStatus.toString().replace("_", " ");
    }

}
