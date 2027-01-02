package net.runelite.client.plugins.microbot.TearsOfGuthix;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.runelite.api.DecorativeObject;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.GameState;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static net.runelite.client.plugins.microbot.util.antiban.enums.ActivityIntensity.EXTREME;

public class TearsOfGuthixScript extends Script {
    public static final int JUNA = 3193;
    private static final int TOG_REGION = 12948;
    private static final int COLLECTING_ANIMATION = 2043;
    public static State BOT_STATUS = State.TRAVELLING;
    private final int TearsCaveX = 3252;
    public final Map<DecorativeObject, Instant> Streams = new ConcurrentHashMap<>();
    /**
     * Talks to Juna to enter the tears collection area
     */
    boolean hadDialogue = false;
    private int bestWorld = 0;
    private boolean hasBeenRunning = false;
    private DecorativeObject currentStream = null;
    private Instant lastStreamClickTime = null;
    private Instant firstFailedClickTime = null;
    private boolean hasWarnedAboutClicks = false;

    {
        Microbot.enableAutoRunOn = false;
        Rs2Antiban.resetAntibanSettings();
        Rs2AntibanSettings.usePlayStyle = false;
        Rs2AntibanSettings.simulateFatigue = false;
        Rs2AntibanSettings.simulateAttentionSpan = false;
        Rs2AntibanSettings.behavioralVariability = true;
        Rs2AntibanSettings.nonLinearIntervals = true;
        Rs2AntibanSettings.dynamicActivity = false;
        Rs2AntibanSettings.profileSwitching = false;
        Rs2AntibanSettings.naturalMouse = true;
        Rs2AntibanSettings.simulateMistakes = false;
        Rs2AntibanSettings.moveMouseOffScreen = false;
        Rs2AntibanSettings.moveMouseRandomly = false;
        Rs2Antiban.setActivityIntensity(EXTREME);
    }

    public boolean run(TearsOfGuthixConfig config) {
        Microbot.log("Starting Tears of Guthix script");
        resetCaveVisit();
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn() || !super.run()) return;
                switch (BOT_STATUS) {
                    case TRAVELLING:
                        if (Rs2Player.getWorldLocation().getRegionID() == TOG_REGION) {
                            Microbot.log("Already in Tears of Guthix region, collecting tears...");
                            BOT_STATUS = State.GETTING_WORLD;
                            break;
                        }
                        var junaLocation = new WorldPoint(3251, 9516, 2);
                        if (!Rs2Inventory.hasItem("Games necklace")) {
                            Microbot.log("No games necklace in inventory, going to bank...");
                            Rs2Bank.walkToBank();
                            Rs2Bank.openBank();
                            sleepUntil(Rs2Bank::isOpen);
                            Rs2Bank.withdrawItem("Games necklace");
                            Rs2Inventory.waitForInventoryChanges(1200);
                            if (Rs2Inventory.hasItem("Games necklace")) {
                                Rs2Bank.closeBank();
                            } else {
                                Microbot.log("No games necklace in bank, stopping script.");
                                shutdown();
                            }
                        } else {
                            Microbot.log("Travelling to Tears of Guthix...");
                            Rs2Walker.walkTo(junaLocation);

                            if (Rs2Player.distanceTo(junaLocation) <= 5) {
                                BOT_STATUS = State.GETTING_WORLD;
                            }
                        }
                        break;
                    case GETTING_WORLD:
                        if (config.queryForOptimalWorld()) {
                            Microbot.log("Querying for optimal world...");
                            getBestWorld();
                        } else {
                            Microbot.log("Skipping world query, using current world.");
                            BOT_STATUS = State.GETTING_TEARS;
                        }
                        break;
                    case GETTING_TEARS:
                        getTears();
                        break;
                }
            } catch (Exception ex) {
                System.out.println("Exception message: " + ex.getMessage());
                ex.printStackTrace();
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    /**
     * Handles the process of collecting tears in the Tears of Guthix minigame.
     * This includes talking to Juna to enter the cave and collecting blue tears.
     */
    private void getTears() {
        // Check if player is in the correct region
        if (Rs2Player.getWorldLocation().getRegionID() != TOG_REGION) {
            if (hasBeenRunning) {
                Microbot.log("Done collecting tears - shutting down.");
                shutdown();
            }
            Microbot.log("Not in Tears of Guthix region, travelling...");
            BOT_STATUS = State.TRAVELLING;
            return;
        }

        // Check if player is in the tear collection area or still in the entrance
        if (Rs2Player.getWorldLocation().getX() > TearsCaveX) {
            hasBeenRunning = true;
            collectTears();
        } else {
            enterMinigame();
        }
    }

    private void enterMinigame() {
        if (!hadDialogue) {
            Microbot.log("Entering Minigame...");
            if (Rs2Equipment.isWearing(EquipmentInventorySlot.WEAPON)) {
                Microbot.log("Unequipping weapon...");
                Rs2Equipment.unEquip(EquipmentInventorySlot.WEAPON);
            }
            if (Rs2Equipment.isWearing(EquipmentInventorySlot.SHIELD)) {
                Microbot.log("Unequipping shield...");
                Rs2Equipment.unEquip(EquipmentInventorySlot.SHIELD);
            }
            Microbot.getRs2TileObjectCache().query().interact(JUNA, "Story");
        }
        while (Rs2Dialogue.hasContinue() && this.isRunning()) {
            Rs2Dialogue.clickContinue();
            hadDialogue = true;
        }
    }

    /**
     * Finds and collects the optimal blue tear streams
     */
    private void collectTears() {
        if (Microbot.getVarbitValue(VarbitID.TOG_COUNTDOWN) <= 0) {
            resetCaveVisit();
            return;
        }

        DecorativeObject selectedStream = currentStream;
        Instant selectedSpawnTime = selectedStream == null ? null : Streams.get(selectedStream);
        if (selectedSpawnTime == null || !isBlue(selectedStream)) {
            clearCurrentStream();
            selectedStream = null;
        }

        Instant clickTime = lastStreamClickTime;
        boolean isCollecting = selectedStream != null && isCollectingFrom(
                Rs2Player.getAnimation(), Rs2Player.getWorldLocation(), selectedStream.getWorldLocation());
        long selectedTimeRemaining = selectedStream == null ? 0 : timeRemaining(selectedSpawnTime);

        // Display current stream info if we have one selected
        if (selectedStream != null && selectedTimeRemaining > 0) {
            String status = isCollecting ? "Collecting from" : "Moving to";

            String timeSinceClick = "";
            if (clickTime != null) {
                long millisSinceClick = Duration.between(clickTime, Instant.now()).toMillis();
                timeSinceClick = " (Clicked " + (millisSinceClick / 1000.0) + "s ago)";
            }

            Microbot.log(status + " stream: ~" + selectedTimeRemaining + "s remaining" + timeSinceClick);
        }

        if (isCollecting) {
            firstFailedClickTime = null;
        }

        // If recently clicked a stream but not collecting yet, wait for animation
        if (!isCollecting && clickTime != null &&
                Duration.between(clickTime, Instant.now()).toMillis() < 1500) {
            return;
        }

        DecorativeObject bestStream = findBestStream(findBlueStreams());
        Instant bestSpawnTime = bestStream == null ? null : Streams.get(bestStream);
        if (bestSpawnTime == null) {
            firstFailedClickTime = null;
            return;
        }

        long bestTimeRemaining = timeRemaining(bestSpawnTime);
        DecorativeObject target = chooseStream(selectedStream, selectedTimeRemaining, bestStream, bestTimeRemaining);
        if (isCollecting && target == selectedStream) return;

        if (clickStream(target)) {
            if (target != selectedStream) {
                int distance = Rs2Player.getWorldLocation().distanceTo(target.getWorldLocation());
                Microbot.log("Switching to blue tear stream (Time left: ~" + bestTimeRemaining + "s, Distance: " + distance + " tiles)");
            }
            currentStream = target;
            lastStreamClickTime = Instant.now();
        }
    }

    private static long timeRemaining(Instant spawnTime) {
        return 9 - Duration.between(spawnTime, Instant.now()).getSeconds();
    }

    static DecorativeObject chooseStream(DecorativeObject current, long currentTimeRemaining,
                                         DecorativeObject best, long bestTimeRemaining) {
        return current == null || shouldLeaveStream(currentTimeRemaining, bestTimeRemaining) ? best : current;
    }

    static boolean shouldLeaveStream(long currentTimeRemaining, long bestTimeRemaining) {
        return currentTimeRemaining < 1.5 && bestTimeRemaining > currentTimeRemaining + 2;
    }

    static boolean isLiveBlueStream(Map<DecorativeObject, Instant> streams, DecorativeObject stream) {
        return streams.containsKey(stream) && isBlue(stream);
    }

    private static boolean isBlue(DecorativeObject stream) {
        int id = stream.getId();
        return id == ObjectID.TOG_WEEPING_WALL_GOOD_R ||
                id == ObjectID.TOG_WEEPING_WALL_GOOD_L;
    }

    private void clearCurrentStream() {
        currentStream = null;
        lastStreamClickTime = null;
    }

    private void resetCaveVisit() {
        clearCurrentStream();
        firstFailedClickTime = null;
        hasWarnedAboutClicks = false;
    }

    /**
     * Returns a list of all blue tear streams
     */
    private List<DecorativeObject> findBlueStreams() {
        return Streams.keySet().stream()
                .filter(TearsOfGuthixScript::isBlue)
                .collect(Collectors.toList());
    }

    /**
     * Checks if the player is collecting tears from the given stream
     */
    static boolean isCollectingFrom(int animation, WorldPoint player, WorldPoint stream) {
        return animation == COLLECTING_ANIMATION &&
                player.getPlane() == stream.getPlane() &&
                Math.abs(player.getX() - stream.getX()) + Math.abs(player.getY() - stream.getY()) == 1;
    }

    /**
     * Finds the best stream based on time remaining and distance
     */
    private DecorativeObject findBestStream(List<DecorativeObject> blueStreams) {
        final WorldPoint playerLocation = Rs2Player.getWorldLocation();

        return blueStreams.stream()
                .max(Comparator.comparingInt(stream -> {
                    // Calculate score based on time remaining and distance
                    Instant spawnTime = Streams.get(stream);
                    if (spawnTime == null) return 0;

                    long ageInSeconds = Duration.between(spawnTime, Instant.now()).getSeconds();
                    int timeRemaining = (int) (9 - ageInSeconds);
                    if (timeRemaining <= 0) return 0;

                    // Weight time remaining heavily (0-90 points)
                    int timeScore = timeRemaining * 10;

                    // Factor in distance more aggressively (0-50 points)
                    int distance = playerLocation.distanceTo(stream.getWorldLocation());
                    int distScore = Math.max(0, 50 - (distance * 6));

                    // Extra bonus for very close streams (within 2 tiles)
                    if (distance <= 2) {
                        distScore += 20;
                    }

                    return timeScore + distScore;
                }))
                .orElse(null);
    }

    /**
     * Collects from the wall behind the given stream
     */
    private boolean clickStream(DecorativeObject stream) {
        WorldPoint streamLocation = stream.getWorldLocation();
        Rs2TileObjectModel wall = Microbot.getRs2TileObjectCache().query()
                .withId(ObjectID.TOG_WEEPINGWALL)
                .where(object -> streamLocation.equals(object.getWorldLocation()))
                .first();
        if (!isLiveBlueStream(Streams, stream)) return false;
        if (wall == null || !wall.click("Collect-from")) {
            warnWhenClicksKeepFailing();
            return false;
        }

        firstFailedClickTime = null;
        return true;
    }

    private void warnWhenClicksKeepFailing() {
        Instant firstFailure = firstFailedClickTime;
        if (firstFailure == null) {
            firstFailedClickTime = Instant.now();
        } else if (!hasWarnedAboutClicks && Duration.between(firstFailure, Instant.now()).toMillis() >= 3000) {
            hasWarnedAboutClicks = true;
            Microbot.log("Can't click the blue tear stream. Click a blue stream yourself, or stop and start the plugin.");
        }
    }

    private void getBestWorld() {
        if (bestWorld != 0) {
            if (Microbot.getClient().getWorld() == bestWorld) {
                Microbot.log("Already in the best world: " + bestWorld);
                BOT_STATUS = State.GETTING_TEARS;
                return;
            }
            boolean isHopped = Microbot.hopToWorld(bestWorld);
            if (!isHopped) return;
            sleepUntil(() -> Microbot.getClient().getGameState() == GameState.HOPPING);
            sleepUntil(() -> Microbot.getClient().getGameState() == GameState.LOGGED_IN);
            BOT_STATUS = State.GETTING_TEARS;
            return;
        }
        Microbot.log("Fetching optimal world for tears collection...");

        // Create HTTP client and request
        HttpClient httpClient = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://www.togcrowdsourcing.com/worldinfo"))
                .build();

        try {
            // Send request and get response
            String jsonResponse = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenApply(HttpResponse::body)
                    .join();

            // Parse JSON response
            Gson gson = new Gson();
            Type listType = new TypeToken<List<TOGWorld>>() {
            }.getType();
            List<TOGWorld> worldData = gson.fromJson(jsonResponse, listType);

            Microbot.log("Fetched data for " + worldData.size() + " worlds");

            // First prioritize worlds with pattern "bbbggg" (highest blue count at beginning)
            TOGWorld optimalWorld = worldData.stream()
                    .filter(world -> world.getStream_order().equals("bbbggg") && world.getHits() > 30)
                    .max(Comparator.comparingInt(TOGWorld::getHits))
                    .orElse(null);

            // If no optimal world with "bbbggg", look for worlds with longest blue sequence
            if (optimalWorld == null) {
                optimalWorld = worldData.stream()
                        .filter(world -> world.getLongestBlueSequence() >= 3 && world.getHits() > 20)
                        .max(Comparator.comparingInt(TOGWorld::getHits))
                        .orElse(null);
            }

            // If still no world found, just get highest hits with decent blue count
            if (optimalWorld == null) {
                optimalWorld = worldData.stream()
                        .filter(world -> world.getBlueCount() >= 3)
                        .max(Comparator.comparingInt(TOGWorld::getHits))
                        .orElse(null);
            }

            if (optimalWorld != null) {
                bestWorld = optimalWorld.getWorld_number();
                Microbot.log("Found optimal world: " + bestWorld +
                        " (Hits: " + optimalWorld.getHits() +
                        ", Pattern: " + optimalWorld.getStream_order() + ")");

            } else {
                Microbot.log("No optimal world found, continuing with current world");
                BOT_STATUS = State.GETTING_TEARS;
            }
        } catch (Exception e) {
            Microbot.log("Error fetching TOG world data: " + e.getMessage());
            BOT_STATUS = State.GETTING_TEARS; // Continue with current world
        }
    }

    @Override
    public void shutdown() {
        super.shutdown();
        BOT_STATUS = State.TRAVELLING;
        hasBeenRunning = false;
        Streams.clear();
        hadDialogue = false;
        resetCaveVisit();
        bestWorld = 0;
        if (mainScheduledFuture != null && !mainScheduledFuture.isCancelled()) {
            mainScheduledFuture.cancel(true);
        }
        Microbot.log("Shutting down Tears of Guthix script");
    }

    public enum State {GETTING_WORLD, TRAVELLING, GETTING_TEARS}
}
