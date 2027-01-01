package net.runelite.client.plugins.microbot.hellrathunter;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.hellrathunter.HellratHunterConfig.Spice;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

@Slf4j
@Singleton
public class HellratHunterScript extends Script
{
    private static final int CURTAIN = ObjectID._100_DAVE_CRYPT_CURTAINS_BIGRAT;
    private static final int FOOD = ItemID.TBWT_RAW_KARAMBWANJI;
    private static final int MIN_FOOD = 5;
    private static final int RESTOCK_AMOUNT = 100;
    private static final int BEHEMOTH_MAX_HITPOINTS = 15;
    private static final int ENTRY_TIMEOUT = 24;
    private static final int REWARD_TIMEOUT = 10;
    private static final int NO_PROGRESS_TICKS = 18;
    private static final int INTERACTION_ZOOM = 200;
    private static final int ROUTE_TIMEOUT = 140;
    private static final int FIGHT_TIMEOUT = 600;
    private static final WorldPoint TRAPDOOR = new WorldPoint(3077, 3493, 0);
    private static final WorldPoint STAIRS = new WorldPoint(3076, 9893, 0);
    private static final WorldPoint RETREAT = new WorldPoint(3080, 9894, 0);
    private static final Spice[] SPICE_COLORS = Spice.values();
    private static final Set<Integer> SPICES = Arrays.stream(SPICE_COLORS)
        .map(spice -> spice.rewardId).collect(Collectors.toUnmodifiableSet());
    private static final Set<Integer> SPICE_OBJECTS = Set.of(ObjectID._100_DAVE_SPICE_RED,
        ObjectID._100_DAVE_SPICE_ORANGE, ObjectID._100_DAVE_SPICE_BROWN, ObjectID._100_DAVE_SPICE_YELLOW);

    private enum Phase { RETURN, READY, ENTERING, FIGHT, REWARD, LEAVING, RETREAT, BANK }

    private enum Follower { MATCHING, OTHER, ABSENT, UNKNOWN }

    private final Set<WorldPoint> visited = new HashSet<>();
    private int lastProgressTick;
    private int bankSlotsFreed;
    private int bankFood;
    private boolean bankOpened;
    private boolean bankCatWithdrawn;

    private HellratHunterConfig config;
    private HellratHunterConfig.Pen pen;
    private HellratHunterConfig.Pen encounterPen;
    private HellratHunterConfig.CatType catType;
    private boolean oneFightEnabled;
    private int stopAfterSpices;
    private Phase phase;
    private int phaseTick;
    private int lastTick;
    private int nextAction;
    private int[] startingSpices;
    private boolean entryInstanceSeen;
    private boolean entryContinueSent;
    private int catReleaseTick;
    private int fightTick;
    private int foodBeforeFeed;
    private int feedTick;
    private String retreatReason;
    private String routeIssue;
    private volatile String status = "Waiting to start";
    private volatile String errorMessage = "";
    private volatile int collected;
    private volatile int targetSpices;
    private int beforeFeedHitpoints = -1;
    private volatile int[] spiceTotals = new int[SPICE_COLORS.length];
    private volatile CombatHealth combatHealth = CombatHealth.UNKNOWN;
    private volatile int foodRemaining;
    private volatile int lastHealHitpoints = -1;
    private volatile long startedAtNanos;
    private volatile long stoppedAtNanos;

    static final class CombatHealth
    {
        private static final CombatHealth UNKNOWN = new CombatHealth(Hitpoints.UNKNOWN, Hitpoints.UNKNOWN);

        final Hitpoints cat;
        final Hitpoints rat;

        CombatHealth(Hitpoints cat, Hitpoints rat)
        {
            this.cat = cat;
            this.rat = rat;
        }
    }

    static final class Hitpoints
    {
        private static final Hitpoints UNKNOWN = new Hitpoints(-1, 0, false, 0);

        final int current;
        final int maximum;
        final boolean estimated;
        private final double barFraction;

        private Hitpoints(int current, int maximum, boolean estimated, double barFraction)
        {
            this.current = current;
            this.maximum = maximum;
            this.estimated = estimated;
            this.barFraction = barFraction;
        }

        static Hitpoints fromBar(int ratio, int scale, int maximum)
        {
            if (ratio < 0 || scale <= 0 || maximum <= 0)
            {
                return UNKNOWN;
            }

            // RuneLite exposes bar units. The usual 30-unit bar can distinguish every HP for these actors.
            double barFraction = Math.min(1.0, (double) ratio / scale);
            int current = ratio == 0 ? 0 : Math.max(1, (int) Math.round(barFraction * maximum));
            return new Hitpoints(current, maximum, scale < 2 * maximum, barFraction);
        }

        double fraction()
        {
            return current < 0 ? 0 : estimated ? barFraction : (double) current / maximum;
        }
    }

    public String getStatus()
    {
        return status;
    }

    String getErrorMessage()
    {
        return errorMessage;
    }

    int getCollected(Spice spice)
    {
        return spiceTotals[spice.ordinal()];
    }

    int getTotalCollected()
    {
        return collected;
    }

    int getTargetSpices()
    {
        return targetSpices;
    }

    CombatHealth getCombatHealth()
    {
        return combatHealth;
    }

    int getFoodRemaining()
    {
        return foodRemaining;
    }

    int getLastHealHitpoints()
    {
        return lastHealHitpoints;
    }

    long getRuntimeSeconds()
    {
        long start = startedAtNanos;
        long stop = stoppedAtNanos;
        return start == 0 ? 0 : TimeUnit.NANOSECONDS.toSeconds((stop == 0 ? System.nanoTime() : stop) - start);
    }

    public void run(HellratHunterConfig config)
    {
        this.config = config;
        pen = config.pen();
        encounterPen = null;
        catType = config.catType();
        targetSpices = Math.max(0, config.targetSpices());
        oneFightEnabled = config.singleFight();
        stopAfterSpices = oneFightEnabled && targetSpices == 0 ? 1 : 0;
        lastTick = -1;
        catReleaseTick = -1;
        collected = 0;
        spiceTotals = new int[SPICE_COLORS.length];
        combatHealth = CombatHealth.UNKNOWN;
        foodRemaining = 0;
        lastHealHitpoints = -1;
        stoppedAtNanos = 0;
        startedAtNanos = System.nanoTime();
        foodBeforeFeed = 0;
        beforeFeedHitpoints = -1;
        status = "Waiting for game";
        errorMessage = "";
        routeIssue = null;
        phase = null;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::step, 100, 100, TimeUnit.MILLISECONDS);
    }

    private void step()
    {
        try
        {
            if (!super.run())
            {
                return;
            }

            Client client = Microbot.getClient();
            int tick = client.getTickCount();
            if (tick == lastTick)
            {
                return;
            }

            WorldPoint location = Rs2Player.getWorldLocation();
            if (location == null)
            {
                return;
            }

            lastTick = tick;
            updateOneFightMode();
            foodRemaining = foodCount();
            Boolean instance = Microbot.getClientThread().runOnClientThreadOptional(
                () -> client.getTopLevelWorldView().isInstance()).orElse(null);
            if (instance == null)
            {
                return;
            }
            if (instance && (phase == null || phase == Phase.RETURN || phase == Phase.READY || phase == Phase.BANK))
            {
                HellratHunterConfig.Pen currentPen = nearbyPen(location);
                if (currentPen == null)
                {
                    fail("The current instance is outside the Behemoth pens");
                    return;
                }
                beginEntry(currentPen, tick);
            }
            if (phase == null)
            {
                if (inBasement(location))
                {
                    transition(Phase.READY, tick);
                }
                else if (location.distanceTo(TRAPDOOR) <= 45 && (needsBank() || Rs2Bank.isOpen()))
                {
                    transition(Phase.BANK, tick);
                }
                else
                {
                    transition(Phase.RETURN, tick);
                }
            }

            if ((phase == Phase.ENTERING || phase == Phase.FIGHT || phase == Phase.REWARD)
                && recordSpices())
            {
                transition(Phase.LEAVING, tick);
            }

            if ((phase == Phase.READY || phase == Phase.LEAVING) && inBasement(location)
                && dismissSpiceReward(tick))
            {
                return;
            }

            if (!routeMakingProgress(location, tick))
            {
                return;
            }

            switch (phase)
            {
                case RETURN:
                    returnToBasement(location, tick);
                    break;
                case READY:
                    startFight(location, tick);
                    break;
                case ENTERING:
                case FIGHT:
                    handleFight(instance, tick);
                    break;
                case REWARD:
                    collectReward(instance, tick);
                    break;
                case LEAVING:
                    finishFight(instance, tick);
                    break;
                case RETREAT:
                    retreat(instance, tick);
                    break;
                case BANK:
                    bank(location, tick);
                    break;
            }
        }
        catch (RuntimeException e)
        {
            log.warn("Hellrat Hunter failed in {}", phase, e);
            if (phase == Phase.FIGHT || phase == Phase.ENTERING)
            {
                beginRetreat("Fight check failed", lastTick);
            }
            else
            {
                fail("Stopped during " + phase + ". Check the client log.");
            }
        }
    }

    private void startFight(WorldPoint location, int tick)
    {
        if (!inBasement(location))
        {
            transition(Phase.RETURN, tick);
            return;
        }
        if (needsBank())
        {
            transition(Phase.BANK, tick);
            return;
        }
        if (tick < nextAction || !ensureFollower(tick))
        {
            return;
        }
        if (tick - phaseTick >= ROUTE_TIMEOUT)
        {
            fail(routeIssue == null ? "Cannot reach the " + pen + " pen." : routeIssue);
            return;
        }

        if (hasCatPrompt())
        {
            HellratHunterConfig.Pen currentPen = nearbyPen(location);
            if (currentPen != null)
            {
                beginEntry(currentPen, tick);
            }
            return;
        }

        status = "Approaching " + pen + " curtain";
        if (location.distanceTo(pen.curtain) > 5)
        {
            routeIssue = "Cannot reach the " + pen + " pen.";
            paceNextAction(tick);
            Rs2Walker.walkTo(pen.curtain, 3);
            return;
        }

        Rs2TileObjectModel curtain = objectAt(CURTAIN, pen.curtain);
        if (curtain != null && clickAction(curtain, "Enter"))
        {
            beginEntry(pen, tick);
        }
        else
        {
            routeIssue = curtain == null ? "Cannot find the " + pen + " pen curtain."
                : "Cannot enter the " + pen + " pen. Check the curtain and any open dialogue.";
            paceNextAction(tick);
        }
    }

    private static HellratHunterConfig.Pen nearbyPen(WorldPoint location)
    {
        return Arrays.stream(HellratHunterConfig.Pen.values())
            .filter(candidate -> location.distanceTo(candidate.curtain) <= 2)
            .min(Comparator.comparingInt(candidate -> location.distanceTo(candidate.curtain)))
            .orElse(null);
    }

    private void beginEntry(HellratHunterConfig.Pen currentPen, int tick)
    {
        encounterPen = currentPen;
        entryInstanceSeen = false;
        entryContinueSent = false;
        startingSpices = inventorySpices();
        foodBeforeFeed = 0;
        beforeFeedHitpoints = -1;
        transition(Phase.ENTERING, tick);
        status = "Waiting for the cat to engage";
    }

    private static boolean hasCatPrompt()
    {
        return Rs2Dialogue.hasDialogueOptionTitle("too big to enter the narrow alcove")
            && Rs2Dialogue.hasDialogueOption("Insert your cat (");
    }

    private void handleFight(boolean instance, int tick)
    {
        if (phase == Phase.ENTERING && instance && !entryInstanceSeen)
        {
            entryInstanceSeen = true;
            phaseTick = tick;
        }
        if (instance && handleFightIntroduction(tick))
        {
            return;
        }

        NPC fightingCat = findFightingCat(instance);
        if (fightingCat == null)
        {
            if (phase == Phase.FIGHT)
            {
                transition(Phase.REWARD, tick);
            }
            else if (tick - phaseTick >= ENTRY_TIMEOUT)
            {
                beginRetreat("Could not confirm the cat entered combat", tick);
            }
            else if (instance && rewardObject() != null)
            {
                transition(Phase.REWARD, tick);
            }
            else if (!instance && tick >= nextAction && hasCatPrompt())
            {
                if (Rs2Dialogue.clickOption("Insert your cat ("))
                {
                    status = "Sending the cat into the pen";
                }
                paceNextAction(tick);
            }
            return;
        }

        if (phase == Phase.ENTERING)
        {
            transition(Phase.FIGHT, tick);
            fightTick = tick;
            if (foodCount() == 0)
            {
                beginRetreat("Out of raw karambwanji during the fight", tick);
                return;
            }
        }
        if (tick - fightTick >= FIGHT_TIMEOUT)
        {
            beginRetreat("Fight timed out", tick);
            return;
        }

        CombatHealth currentHealth = readCombatHealth(fightingCat);
        combatHealth = currentHealth;
        Hitpoints health = currentHealth.cat;
        trackHeal(health, tick);

        if (foodBeforeFeed > 0)
        {
            if (foodCount() < foodBeforeFeed)
            {
                foodBeforeFeed = 0;
            }
            else if (tick - feedTick >= 3)
            {
                beginRetreat("Feeding did not consume a fish", tick);
                return;
            }
            else
            {
                return;
            }
        }

        if (health.current < 0)
        {
            status = "Waiting for the cat's health bar";
            return;
        }
        status = "Watching the fight";
        if (health.current == 0)
        {
            beginRetreat("Cat health reached zero", tick);
            return;
        }
        if (health.fraction() > 0.5)
        {
            return;
        }

        int available = foodCount();
        if (available == 0)
        {
            beginRetreat("Out of raw karambwanji during the fight", tick);
            return;
        }
        if (!feedThroughCurtain(health.fraction() > 0.34))
        {
            beginRetreat("Could not feed the cat", tick);
            return;
        }
        foodBeforeFeed = available;
        beforeFeedHitpoints = health.estimated ? -1 : health.current;
        feedTick = tick;
        status = "Feeding the cat";
    }

    private boolean handleFightIntroduction(int tick)
    {
        if (!Rs2Dialogue.hasContinue() || !Rs2Dialogue.hasDialogueText("your cat will retreat from the fight"))
        {
            return false;
        }
        if (tick >= nextAction)
        {
            Rs2Dialogue.clickContinue();
            paceNextAction(tick);
            status = "Continuing into the Behemoth fight";
            if (!entryContinueSent && phase == Phase.ENTERING)
            {
                phaseTick = tick;
                entryContinueSent = true;
            }
        }
        if (tick - phaseTick >= ENTRY_TIMEOUT)
        {
            fail("The fight introduction is still open. Continue it manually and restart.");
        }
        return true;
    }

    private CombatHealth readCombatHealth(NPC cat)
    {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Actor target = cat.getInteracting();
            NPC rat = target instanceof NPC && ((NPC) target).getId() == NpcID.HUNDRED_DAVE_BIGRAT
                ? (NPC) target : null;
            if (rat == null)
            {
                int closest = 7;
                for (NPC candidate : cat.getWorldView().npcs())
                {
                    if (candidate.getId() == NpcID.HUNDRED_DAVE_BIGRAT)
                    {
                        int distance = candidate.getWorldLocation().distanceTo(cat.getWorldLocation());
                        if (distance < closest)
                        {
                            closest = distance;
                            rat = candidate;
                        }
                    }
                }
            }
            return new CombatHealth(readHitpoints(cat, catType.maxHitpoints), readHitpoints(rat, BEHEMOTH_MAX_HITPOINTS));
        }).orElse(CombatHealth.UNKNOWN);
    }

    private static Hitpoints readHitpoints(Actor actor, int maximum)
    {
        return actor == null ? Hitpoints.UNKNOWN
            : Hitpoints.fromBar(actor.getHealthRatio(), actor.getHealthScale(), maximum);
    }

    private void trackHeal(Hitpoints health, int tick)
    {
        if (beforeFeedHitpoints < 0)
        {
            return;
        }
        if (tick - feedTick > 4)
        {
            beforeFeedHitpoints = -1;
            return;
        }
        if (health.current < 0 || health.estimated || (foodBeforeFeed != 0 && foodRemaining >= foodBeforeFeed))
        {
            return;
        }
        int gained = health.current - beforeFeedHitpoints;
        if (gained > 0)
        {
            lastHealHitpoints = gained;
            beforeFeedHitpoints = -1;
        }
    }

    private boolean feedThroughCurtain(boolean normalPace)
    {
        Set<WorldPoint> curtainLocations = Microbot.getClientThread().invoke(() ->
            Set.copyOf(WorldPoint.toLocalInstance(Microbot.getClient().getTopLevelWorldView(), encounterPen.curtain)));
        Rs2TileObjectModel curtain = Microbot.getRs2TileObjectCache().query().fromWorldView().withId(CURTAIN)
            .where(obj -> curtainLocations.contains(obj.getRuneLiteWorldLocation())).nearest();
        if (curtain == null)
        {
            return false;
        }
        if (Rs2Inventory.getSelectedItemId() != FOOD)
        {
            long selectAfter = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(
                normalPace ? ThreadLocalRandom.current().nextInt(120, 241) : 0);
            if (!Rs2Inventory.use(FOOD)
                || !sleepUntil(() -> Rs2Inventory.getSelectedItemId() == FOOD && System.nanoTime() - selectAfter >= 0, 450))
            {
                return false;
            }
        }
        zoomOutIfObscured(curtain);
        return curtain.click();
    }

    private NPC findFightingCat(boolean instance)
    {
        return Microbot.getClientThread().invoke(() -> {
            Client client = Microbot.getClient();
            NPC follower = client.getFollower();
            if (follower != null && catType.matches(follower.getName())
                && follower.getInteracting() instanceof NPC
                && ((NPC) follower.getInteracting()).getId() == NpcID.HUNDRED_DAVE_BIGRAT)
            {
                return follower;
            }
            WorldPoint player = client.getLocalPlayer().getWorldLocation();
            NPC nearbyCat = null;
            boolean nearbyBehemoth = false;
            for (NPC npc : client.getTopLevelWorldView().npcs())
            {
                if (instance && npc.getWorldLocation().distanceTo(player) <= 6)
                {
                    if (catType.matches(npc.getName()) && !npc.isDead())
                    {
                        nearbyCat = npc;
                    }
                    if (npc.getId() == NpcID.HUNDRED_DAVE_BIGRAT && !npc.isDead())
                    {
                        nearbyBehemoth = true;
                    }
                }
                if (npc.getId() != NpcID.HUNDRED_DAVE_BIGRAT || npc.isDead())
                {
                    continue;
                }
                Actor target = npc.getInteracting();
                if (target instanceof NPC && catType.matches(target.getName())
                    && (target == follower || (instance && npc.getWorldLocation().distanceTo(player) <= 6)))
                {
                    return (NPC) target;
                }
            }
            return nearbyBehemoth ? nearbyCat : null;
        });
    }

    private void collectReward(boolean instance, int tick)
    {
        if (findFightingCat(instance) != null)
        {
            // A missing target for a tick can occur between combat updates.
            phase = Phase.FIGHT;
            return;
        }
        status = "Waiting for the spice reward";
        if (tick - phaseTick >= REWARD_TIMEOUT)
        {
            beginRetreat("No spice reward appeared", tick);
            return;
        }
        if (tick < nextAction || Rs2Inventory.isFull())
        {
            return;
        }

        if (Rs2Inventory.isItemSelected())
        {
            if (Rs2Inventory.getSelectedItemId() == FOOD)
            {
                Rs2Inventory.deselect();
            }
            return;
        }

        Rs2TileObjectModel reward = rewardObject();
        if (reward != null && (instance || reward.getWorldLocation().distanceTo(Rs2Player.getWorldLocation()) <= 2))
        {
            clickAction(reward, "Take");
            paceNextAction(tick);
            return;
        }

        Rs2TileItemModel drop = Microbot.getRs2TileItemCache().query().fromWorldView()
            .where(item -> SPICES.contains(item.getId()) && (instance ? item.isLootAble() : item.isOwned()))
            .within(5).nearest();
        if (drop != null && drop.pickup())
        {
            paceNextAction(tick);
        }
    }

    private static Rs2TileObjectModel rewardObject()
    {
        return Microbot.getRs2TileObjectCache().query().fromWorldView()
            .where(obj -> SPICE_OBJECTS.contains(obj.getId())).within(5).nearest();
    }

    private boolean dismissSpiceReward(int tick)
    {
        boolean visible = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget text = Microbot.getClient().getWidget(InterfaceID.Objectbox.TEXT);
            return text != null && !text.isHidden() && text.getText() != null
                && text.getText().startsWith("Your cat slays the rat");
        }).orElse(false);
        if (!visible)
        {
            return false;
        }
        if (tick >= nextAction)
        {
            Rs2Dialogue.clickContinue();
            paceNextAction(tick);
        }
        if (tick - phaseTick >= ENTRY_TIMEOUT)
        {
            fail("Spice collected. Close the reward message to continue.");
        }
        return true;
    }

    private void finishFight(boolean instance, int tick)
    {
        if (!instance)
        {
            if (targetReached())
            {
                transition(Phase.BANK, tick);
            }
            else if (stopAfterSpices > 0 && collected >= stopAfterSpices)
            {
                stop("One fight complete. " + collected + " spices collected this run.");
            }
            else
            {
                transition(Phase.READY, tick);
            }
            return;
        }
        status = "Leaving after collecting the spice";
        if (tick - phaseTick >= ENTRY_TIMEOUT)
        {
            fail("Spice collected. Walk away from the curtain to leave.");
        }
        else if (tick - phaseTick >= 3 && tick >= nextAction)
        {
            walkAway(tick);
        }
    }

    private void beginRetreat(String reason, int tick)
    {
        retreatReason = reason;
        log.warn("Retreating from the Behemoth fight: {}", reason);
        transition(Phase.RETREAT, tick);
        errorMessage = reason;
        status = "Retreating to the basement";
    }

    private void retreat(boolean instance, int tick)
    {
        if (!instance && findFightingCat(false) == null)
        {
            fail(retreatReason);
        }
        else if (tick - phaseTick >= ENTRY_TIMEOUT)
        {
            fail(retreatReason + ". Walk away from the curtain now.");
        }
        else if (tick >= nextAction)
        {
            walkAway(tick);
        }
    }

    private void walkAway(int tick)
    {
        WorldPoint target = Microbot.getClientThread().invoke(() -> {
            WorldView view = Microbot.getClient().getTopLevelWorldView();
            WorldPoint player = Microbot.getClient().getLocalPlayer().getWorldLocation();
            return WorldPoint.toLocalInstance(view, RETREAT).stream()
                .min(Comparator.comparingInt(player::distanceTo)).orElse(null);
        });
        if (target != null)
        {
            Rs2Walker.walkFastCanvas(target);
        }
        nextAction = tick + 3;
    }

    private void returnToBasement(WorldPoint location, int tick)
    {
        status = "Returning to Evil Dave’s basement";
        if (inBasement(location))
        {
            transition(Phase.READY, tick);
            return;
        }
        if (location.distanceTo(TRAPDOOR) > 45)
        {
            fail("Start near the Edgeville bank or in the basement.");
            return;
        }
        if (tick - phaseTick >= ROUTE_TIMEOUT)
        {
            fail(routeIssue == null ? "Cannot reach Evil Dave’s basement." : routeIssue);
            return;
        }
        if (tick < nextAction || !ensureFollower(tick))
        {
            return;
        }

        paceNextAction(tick);
        if (location.distanceTo(TRAPDOOR) > 5)
        {
            routeIssue = "Cannot reach the Edgeville trapdoor.";
            Rs2Walker.walkTo(TRAPDOOR, 3);
            return;
        }

        status = "Entering through the Edgeville trapdoor";
        Rs2TileObjectModel trapdoor = objectAt(ObjectID._100_DAVE_CELLER_TRAPDOOR, TRAPDOOR);
        if (trapdoor == null)
        {
            trapdoor = objectAt(ObjectID._100_DAVE_CELLER_TRAPDOOR_OPEN, TRAPDOOR);
        }
        if (trapdoor == null)
        {
            trapdoor = objectAt(ObjectID._100_DAVE_CELLER_TRAPDOOR_CLOSED, TRAPDOOR);
        }
        routeIssue = trapdoor == null ? "Cannot find the Edgeville trapdoor."
            : "Cannot go down the Edgeville trapdoor.";
        if (trapdoor != null)
        {
            clickAction(trapdoor, trapdoor.hasAction("Go-down") ? "Go-down" : "Open");
        }
    }

    private boolean ensureFollower(int tick)
    {
        Follower state = follower();
        if (state == Follower.MATCHING)
        {
            catReleaseTick = -1;
            return true;
        }
        if (state == Follower.OTHER)
        {
            fail("The follower does not match the selected cat type");
            return false;
        }
        if (state == Follower.UNKNOWN || tick - phaseTick < 3)
        {
            return false;
        }

        Rs2ItemModel carriedCat = carriedCat();
        if (carriedCat != null)
        {
            status = "Getting the " + catType + " to follow";
            paceNextAction(tick);
            if (Rs2Bank.isOpen())
            {
                Rs2Bank.closeBank();
            }
            else if (Rs2Inventory.interact(carriedCat, "Drop"))
            {
                catReleaseTick = tick;
            }
        }
        else if (catReleaseTick >= 0)
        {
            if (tick - catReleaseTick >= 8)
            {
                fail("Could not confirm the selected cat is following");
            }
        }
        else if (collected == 0)
        {
            transition(Phase.BANK, tick);
        }
        else if (tick - phaseTick >= 8)
        {
            fail("The cat did not return after the fight");
        }
        return false;
    }

    private Follower follower()
    {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            NPC npc = Microbot.getClient().getFollower();
            if (npc == null)
            {
                return Follower.ABSENT;
            }
            return catType.matches(npc.getName()) ? Follower.MATCHING : Follower.OTHER;
        }).orElse(Follower.UNKNOWN);
    }

    private Rs2ItemModel carriedCat()
    {
        return Rs2Inventory.get(item -> catType.matchesItem(item.getId()) && !item.isNoted());
    }

    private void bank(WorldPoint location, int tick)
    {
        status = targetReached() ? "Target reached. Banking spices." : "Banking spices and restocking raw karambwanji";
        if (tick - phaseTick >= ROUTE_TIMEOUT)
        {
            fail(routeIssue == null ? "Cannot complete the Edgeville bank trip." : routeIssue);
            return;
        }
        if (tick < nextAction)
        {
            return;
        }
        paceNextAction(tick);
        if (inBasement(location))
        {
            if (location.distanceTo(STAIRS) > 5)
            {
                routeIssue = "Cannot reach the cellar stairs.";
                Rs2Walker.walkTo(STAIRS, 3);
            }
            else
            {
                Rs2TileObjectModel stairs = objectAt(ObjectID._100_DAVE_CELLER_STAIRS, STAIRS);
                routeIssue = stairs == null ? "Cannot find the cellar stairs." : "Cannot climb the cellar stairs.";
                if (stairs != null)
                {
                    clickAction(stairs, "Climb");
                }
            }
            return;
        }

        WorldPoint bank = BankLocation.EDGEVILLE.getWorldPoint();
        if (location.distanceTo(bank) > 5)
        {
            routeIssue = "Cannot reach the Edgeville bank.";
            Rs2Walker.walkTo(bank, 3);
            return;
        }
        if (!Rs2Bank.isOpen())
        {
            routeIssue = "Cannot find or open the Edgeville bank.";
            Rs2Bank.openBank();
            return;
        }

        routeIssue = "Cannot finish banking at Edgeville.";
        Rs2ItemModel spice = Rs2Inventory.get(item -> item.getId() >= ItemID.HUNDRED_DAVE_SPICE_RED_4
            && item.getId() <= ItemID.HUNDRED_DAVE_SPICE_YELLOW_1);
        if (spice != null)
        {
            routeIssue = "Cannot deposit spices at the Edgeville bank.";
            Rs2Bank.depositAll(spice.getId());
            return;
        }

        if (targetReached())
        {
            if (Rs2Bank.closeBank())
            {
                stop("Target reached. Banked " + collected + " spices.");
            }
            return;
        }

        int food = foodCount();
        if (Rs2Inventory.isFull() || (food == 0 && Rs2Inventory.getEmptySlots() < 2))
        {
            fail("Make room for fish and spices in your inventory");
            return;
        }
        int amount = Math.min(RESTOCK_AMOUNT - food, Rs2Bank.count(FOOD));
        if (amount > 0)
        {
            routeIssue = "Cannot withdraw raw karambwanji from the Edgeville bank.";
            withdrawItems(FOOD, amount);
            return;
        }
        Follower state = follower();
        if (state == Follower.UNKNOWN)
        {
            return;
        }
        if (state == Follower.OTHER)
        {
            fail("The follower does not match the selected cat type");
            return;
        }
        if (state == Follower.ABSENT && carriedCat() == null)
        {
            Rs2ItemModel storedCat = Rs2Bank.get(item -> catType.matchesItem(item.getId()) && item.getQuantity() > 0);
            if (storedCat == null)
            {
                fail("No " + catType + " found in the Edgeville bank");
            }
            else
            {
                status = "Taking the " + catType + " from the bank";
                routeIssue = "Cannot withdraw the selected cat from the Edgeville bank.";
                withdrawItems(storedCat.getId(), 1);
            }
            return;
        }
        if (food < MIN_FOOD)
        {
            fail(food == 0 ? "Out of raw karambwanji. Restock before starting again."
                : "At least five raw karambwanji are needed before starting a fight.");
        }
        else if (Rs2Bank.closeBank())
        {
            transition(Phase.RETURN, tick);
        }
    }

    private static void withdrawItems(int itemId, int amount)
    {
        boolean wasNoted = Rs2Bank.hasWithdrawAsNote();
        if (!Rs2Bank.setWithdrawAsItem())
        {
            return;
        }
        try
        {
            Rs2Bank.withdrawX(itemId, amount);
        }
        finally
        {
            if (wasNoted)
            {
                Rs2Bank.setWithdrawAsNote();
            }
        }
    }

    private boolean routeMakingProgress(WorldPoint location, int tick)
    {
        if (phase != Phase.RETURN && phase != Phase.READY && phase != Phase.BANK)
        {
            return true;
        }

        boolean progressed = visited.add(location);
        if (phase == Phase.BANK && Rs2Bank.isOpen())
        {
            int freeSlots = Rs2Inventory.getEmptySlots();
            int food = foodCount();
            boolean catInInventory = carriedCat() != null;
            progressed |= !bankOpened || freeSlots > bankSlotsFreed || food > bankFood
                || (catInInventory && !bankCatWithdrawn);
            bankOpened = true;
            bankSlotsFreed = Math.max(bankSlotsFreed, freeSlots);
            bankFood = Math.max(bankFood, food);
            bankCatWithdrawn |= catInInventory;
        }
        if (progressed)
        {
            lastProgressTick = tick;
        }
        if (tick - lastProgressTick < NO_PROGRESS_TICKS)
        {
            return true;
        }
        fail(routeIssue == null ? "No progress while " + status.toLowerCase(Locale.ROOT) + "." : routeIssue);
        log.warn("Hellrat Hunter stopped after {} ticks without progress in {} at {}", NO_PROGRESS_TICKS, phase, location);
        return false;
    }

    private static Rs2TileObjectModel objectAt(int id, WorldPoint location)
    {
        return Microbot.getRs2TileObjectCache().query().fromWorldView().withId(id)
            .where(obj -> location.equals(obj.getRuneLiteWorldLocation())).first();
    }

    private static boolean clickAction(Rs2TileObjectModel object, String action)
    {
        if (Rs2Inventory.isItemSelected())
        {
            return false;
        }
        String available = object.findAction(action);
        if (available == null)
        {
            return false;
        }
        zoomOutIfObscured(object);
        return object.click(available);
    }

    private static void zoomOutIfObscured(Rs2TileObjectModel object)
    {
        if (Rs2Camera.getZoom() > INTERACTION_ZOOM
            && (!Rs2Camera.isTileOnScreen(object.getTileObject())
                || Rs2UiHelper.clearClickArea(Rs2UiHelper.getObjectClickbox(object.getTileObject())) == null))
        {
            Rs2Camera.setZoom(INTERACTION_ZOOM);
            sleepUntil(() -> Rs2Camera.getZoom() <= INTERACTION_ZOOM, 400);
        }
    }

    private static boolean inBasement(WorldPoint location)
    {
        return location.getPlane() == 0 && location.getX() >= 3068 && location.getX() <= 3086
            && location.getY() >= 9874 && location.getY() <= 9904;
    }

    private static boolean needsBank()
    {
        return Rs2Inventory.isFull() || foodCount() < MIN_FOOD;
    }

    private void updateOneFightMode()
    {
        boolean enabled = config.singleFight();
        if (enabled != oneFightEnabled)
        {
            oneFightEnabled = enabled;
            stopAfterSpices = enabled ? collected + 1 : 0;
        }
    }

    private boolean targetReached()
    {
        return targetSpices > 0 && collected >= targetSpices;
    }

    private static int[] inventorySpices()
    {
        return Arrays.stream(SPICE_COLORS).mapToInt(spice -> Rs2Inventory.count(spice.rewardId)).toArray();
    }

    private boolean recordSpices()
    {
        int[] inventory = inventorySpices();
        int[] totals = spiceTotals.clone();
        int gained = 0;
        for (Spice spice : SPICE_COLORS)
        {
            int index = spice.ordinal();
            int amount = Math.max(0, inventory[index] - startingSpices[index]);
            gained += amount;
            totals[index] += amount;
        }
        if (gained == 0)
        {
            return false;
        }
        spiceTotals = totals;
        collected += gained;
        return true;
    }

    private static int foodCount()
    {
        return Rs2Inventory.itemQuantity(FOOD);
    }

    private void paceNextAction(int tick)
    {
        nextAction = tick + ThreadLocalRandom.current().nextInt(3, 6);
    }

    private void transition(Phase newPhase, int tick)
    {
        phase = newPhase;
        phaseTick = tick;
        routeIssue = null;
        if (newPhase != Phase.FIGHT)
        {
            combatHealth = CombatHealth.UNKNOWN;
        }
        nextAction = tick;
        if (newPhase == Phase.READY || newPhase == Phase.RETURN || newPhase == Phase.BANK || newPhase == Phase.LEAVING)
        {
            nextAction += ThreadLocalRandom.current().nextInt(1, 3);
        }
        lastProgressTick = tick;
        visited.clear();
        bankOpened = false;
        bankSlotsFreed = 0;
        bankFood = 0;
        bankCatWithdrawn = false;
    }

    private void fail(String message)
    {
        errorMessage = message;
        stop("Stopped");
    }

    private void stop(String message)
    {
        status = message;
        stoppedAtNanos = System.nanoTime();
        mainScheduledFuture.cancel(false);
    }
}
