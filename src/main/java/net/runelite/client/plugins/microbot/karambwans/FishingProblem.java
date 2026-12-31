package net.runelite.client.plugins.microbot.karambwans;

enum FishingProblem {
    NO_SPOT("LOOKING FOR FISHING SPOT",
            "No karambwan fishing spot found nearby. Still looking. If this continues, "
                    + "move next to the fishing spot north of the fairy ring (DKP) or restart the plugin."),
    CLICK_FAILED("RETRYING FISHING SPOT",
            "Could not click the karambwan fishing spot. Still trying. If this continues, "
                    + "close any open windows and move next to the fishing spot.");

    private final String status;
    private final String message;

    FishingProblem(String status, String message) {
        this.status = status;
        this.message = message;
    }

    String getStatus() {
        return status;
    }

    String getMessage() {
        return message;
    }
}
