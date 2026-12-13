package net.runelite.client.plugins.microbot.accountstarter.run;

import java.awt.event.KeyEvent;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.Tile;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Habits;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spots;
import net.runelite.client.plugins.microbot.accountstarter.logic.XpGuard;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.run.SideTraining.Next;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

@Slf4j
public final class GatherActivity extends WalkingActivity {
    public static final String UNMARKED = "task complete but the game has not marked it; check Adventure Paths";
    static final long UNMARKED_MS = 120_000;
    private static final long SEARCH_MS = 10_000;
    private static final int MAX_REPICKS = 3;
    private static final int MAX_ROTATIONS = 3;
    private static final int MAX_FAILURES = 5;
    private static final int MAX_BANK_VISITS = 8;
    private static final int MAX_COOK_FAILS = 3;
    private static final long SHARE_AFTER_MS = 20_000;
    private static final int BUSY_GAP_MIN_MS = 550;
    private static final int BUSY_GAP_MAX_MS = 900;
    private static final int COOK_REACH = 6;
    private static final double FAVOURITE_CHANCE = 0.75;
    private static final Set<String> NET_ACTIONS = Set.of("net", "small net");
    private static final String[] COOK_TARGETS = {"Fire", "Range", "Cooking range"};

    private final ApTask task;
    private final Skill skill;
    private final Action gatherAction;
    private final Choices choices;
    private final Supplier<AccountSnapshot> snapshots;
    private final ApPace pace;
    private final Random random;
    private final Habits habits;
    private final long spotSeed;

    private Kit kit;
    private int bankVisits;
    private Spot spot;
    private final Set<String> triedSpots = new HashSet<>();
    private final Set<WorldPoint> refused = new HashSet<>();
    private int repicks;
    private long searchStart;
    private int lastLevel = -1;
    private long reachedAt;
    private long idleSince;
    private int bankAt = -1;
    private long idleWait;
    private Next side;
    private long allTakenSince;
    private int rotations;
    private WorldPoint anchor;
    private boolean cookBlocked;
    private int cookFails;
    private int failures;
    private int clickedId = -1;
    private WorldPoint clickedTile;

    public GatherActivity(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random,
                          Habits habits, long spotSeed) {
        if (task.path() != ApPath.GATHERER) {
            throw new IllegalArgumentException("GatherActivity cannot run " + task);
        }
        this.task = task;
        this.skill = task.skill();
        this.gatherAction = actionFor(skill);
        this.choices = choices;
        this.snapshots = snapshots;
        this.pace = pace;
        this.random = random;
        this.habits = habits;
        this.spotSeed = spotSeed;
        this.kit = newKit();
    }

    @Override
    public String describe() {
        return "Training " + skill.getName() + " to " + task.target();
    }

    @Override
    public Outcome tick(AccountSnapshot s) {
        if (s.getProgress().of(task) != TaskState.NOT_DONE) {
            return Outcome.done(task.name() + " marked complete");
        }
        int level = s.getLevels().getOrDefault(skill, 1);
        if (lastLevel < 0) lastLevel = level;
        if (level > lastLevel) {
            lastLevel = level;
            return Outcome.natural(skill.getName() + " level " + level);
        }
        long now = System.currentTimeMillis();
        if (unmarkedTooLong(level, task.target(), now)) {
            return Outcome.parked(UNMARKED);
        }
        if (!XpGuard.allowed(gatherAction, choices.getProtectedSkills())) {
            return Outcome.unavailable(skill.getName() + " is protected");
        }
        if (kit != null) {
            Outcome o = whileWalking(null, () -> kit.prepare(Needs.forTask(task, s), keep(s)));
            if (o.getKind() != Outcome.Kind.DONE) return o;
            kit = null;
            spot = null;
        }
        if (Rs2Dialogue.hasContinue()) {
            Global.sleep((int) pace.levelUpMs(random, habits.getGlanceAfterLevel()));
            Rs2Dialogue.clickContinue();
            return Outcome.cont();
        }
        Rs2NpcModel attacker = Attackers.onUs(-1);
        if (attacker != null) {
            if (Attackers.fightBack(attacker, choices.getProtectedSkills(), pace, random)) return Outcome.cont();
            String name = attacker.getName();
            whileWalking("away from the " + name, () -> Attackers.escape(attacker, pace, random));
            return fail("a " + name + " kept attacking");
        }
        // a stump or empty rock: the next pick starts at once (gather() still waits the human reaction time)
        boolean gone = clickedGone();
        if (gone) {
            clickedId = -1;
            idleSince = 0;
        } else {
            if (busy()) {
                idleSince = 0;
                AntiBan.gathering(skill);
                return Outcome.cont();
            }
            if (idleSince == 0) {
                idleSince = now;
                boolean gatherNext = spot != null && side == null && s.getFreeSlots() > Math.max(0, bankAt);
                idleWait = gatherNext ? pace.reclickMs(random) : pace.reactionMs(random);
                return Outcome.cont();
            }
            if (now - idleSince < idleWait) return Outcome.cont();
            idleSince = 0;
        }
        if (side != null && sideStillApplies(side, s)) {
            return doSide(side, s);
        }
        side = null;
        if (bankAt < 0 || s.getFreeSlots() > 12) bankAt = Math.max(0, habits.getBankAtFreeSlots() + random.nextInt(3) - 1);
        int free = Math.max(0, s.getFreeSlots() - bankAt);
        if (free == 0) {
            Next n = nextWhenFull(s);
            if (n == Next.BANK) return bank();
            side = n;
            return doSide(n, s);
        }
        return gather(s, now, !gone);
    }

    /** A rock gives one ore, so never take one another player is mining. */
    private Rs2TileObjectModel pickRock(List<Rs2TileObjectModel> rocks, WorldPoint me, long now, Set<WorldPoint> reach) {
        if (rocks.isEmpty() || me == null) return null;
        List<WorldPoint> miners = otherMiners();
        List<WorldPoint> rockTiles = rocks.stream().map(Rs2TileObjectModel::getWorldLocation).collect(Collectors.toList());
        if (anchor == null || miners.contains(anchor)) {
            anchor = bestAnchor(rockTiles, reach::contains, miners, me, random);
        }
        if (anchor != null && !me.equals(anchor)) {
            walkPlace = "a mining spot";
            Rs2Walker.walkFastCanvas(anchor);
            Global.sleepUntil(() -> anchor.equals(Rs2Player.getWorldLocation()), 3000);
            return null;
        }
        List<Rs2TileObjectModel> free = rocks.stream().filter(r -> !occupied(r.getWorldLocation(), miners))
                .filter(r -> anchor == null || adjacent(anchor, r.getWorldLocation()))
                .map(r -> new SimpleImmutableEntry<>(r, r.getWorldLocation().distanceTo(me)))
                .sorted(Comparator.comparingInt(SimpleImmutableEntry::getValue)).limit(3).map(SimpleImmutableEntry::getKey)
                .collect(Collectors.toList());
        if (!free.isEmpty()) {
            allTakenSince = 0;
            rotations = 0;
            return free.get(random.nextInt(free.size()));
        }
        if (allTakenSince == 0) allTakenSince = now;
        if (shareDue(now, allTakenSince)) {
            allTakenSince = 0;
            return nearest(rocks, me);
        }
        return null;
    }

    /** Every rock has been taken for longer than SHARE_AFTER_MS: share the nearest one. */
    static boolean shareDue(long now, long takenSince) {
        return takenSince > 0 && now - takenSince > SHARE_AFTER_MS;
    }

    public static boolean adjacent(WorldPoint tile, WorldPoint rock) {
        return tile.getPlane() == rock.getPlane() && Math.abs(tile.getX() - rock.getX()) + Math.abs(tile.getY() - rock.getY()) == 1;
    }

    public static WorldPoint bestAnchor(List<WorldPoint> rocks, Predicate<WorldPoint> walkable,
                                        List<WorldPoint> players, WorldPoint me, Random r) {
        Map<WorldPoint, Integer> touching = new HashMap<>();
        for (WorldPoint rock : rocks) {
            for (int[] d : new int[][]{{0, 1}, {1, 0}, {0, -1}, {-1, 0}}) {
                WorldPoint t = new WorldPoint(rock.getX() + d[0], rock.getY() + d[1], rock.getPlane());
                touching.merge(t, 1, Integer::sum);
            }
        }
        int best = touching.entrySet().stream().filter(e -> e.getValue() >= 2 && !rocks.contains(e.getKey())
                && !players.contains(e.getKey()) && walkable.test(e.getKey())).mapToInt(Map.Entry::getValue).max().orElse(0);
        if (best < 2) return null;
        List<WorldPoint> top = touching.entrySet().stream().filter(e -> e.getValue() == best && !rocks.contains(e.getKey())
                && !players.contains(e.getKey()) && walkable.test(e.getKey())).map(Map.Entry::getKey)
                .sorted(Comparator.comparingInt(t -> t.distanceTo(me))).limit(2).collect(Collectors.toList());
        return top.get(r.nextInt(top.size()));
    }

    public static boolean occupied(WorldPoint rock, List<WorldPoint> busyPlayers) {
        if (rock == null) return false;
        for (WorldPoint p : busyPlayers) {
            if (p.getPlane() == rock.getPlane() && Math.abs(p.getX() - rock.getX()) <= 1 && Math.abs(p.getY() - rock.getY()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private static List<WorldPoint> otherMiners() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me = Microbot.getClient().getLocalPlayer();
            List<WorldPoint> at = new ArrayList<>();
            for (Player p : Microbot.getClient().getTopLevelWorldView().players()) {
                if (p != me && p.getAnimation() != -1) at.add(p.getWorldLocation());
            }
            return at;
        }).orElse(Collections.emptyList());
    }

    private static Rs2TileObjectModel nearest(List<Rs2TileObjectModel> objs, WorldPoint me) {
        if (me == null) return objs.isEmpty() ? null : objs.get(0);
        return objs.stream().min(Comparator.comparingInt(o -> o.getWorldLocation().distanceTo(me))).orElse(null);
    }

    boolean unmarkedTooLong(int level, int target, long now) {
        if (level < target) {
            reachedAt = 0;
            return false;
        }
        if (reachedAt == 0) reachedAt = now;
        return now - reachedAt > UNMARKED_MS;
    }

    private Outcome gather(AccountSnapshot s, long now, boolean alreadyWaited) {
        if (Rs2Inventory.isItemSelected()) Rs2Inventory.deselect();
        if (spot == null) {
            List<Spot> usable = Spots.usable(task, s.getLevels().getOrDefault(skill, 1), skiller());
            Spot here = standingIn(usable, s.getLocation(), triedSpots);
            spot = here != null ? here : pickSpot(usable, spotSeed, random, triedSpots);
            anchor = null; // a tile beside the last spot's rocks would walk back there
            refused.clear();
            searchStart = 0;
            if (spot == null) {
                return Outcome.parked("no " + skill.getName() + " spot has anything to gather");
            }
            log.info("Account Starter: gathering at {}", spot.getName());
        }
        boolean near = s.getLocation().distanceTo2D(spot.getCenter()) <= spot.getRadius() + 2;
        int reach = spot.getRadius() + 4;
        Set<WorldPoint> walkable = Reach.tiles();
        if (skill == Skill.FISHING) {
            Rs2NpcModel npc = Microbot.getRs2NpcCache().query().fromWorldView().withNames(spot.getTargets().toArray(new String[0]))
                    .where(n -> netAction(n) != null && !refused.contains(n.getWorldLocation())
                            && Reach.touches(new WorldArea(n.getWorldLocation(), 1, 1), walkable))
                    .within(spot.getCenter(), reach).nearestOnClientThread();
            if (npc != null) {
                String op = Microbot.getClientThread().runOnClientThreadOptional(() -> netAction(npc)).orElse(null);
                if (!alreadyWaited) Global.sleep((int) pace.reactionMs(random));
                return started(op != null && HumanClick.npc(npc, op), npc.getWorldLocation(), s);
            }
        } else {
            String op = gatherAction == Action.CHOP ? "Chop down" : "Mine";
            List<Rs2TileObjectModel> found = Microbot.getRs2TileObjectCache().query().fromWorldView().ofType(TileObjectType.GAME)
                    .withNames(spot.getTargets().toArray(new String[0])).withAction(op)
                    .where(o -> !refused.contains(o.getWorldLocation()) && Reach.touches(o.getWorldArea(), walkable))
                    .within(spot.getCenter(), reach).toListOnClientThread();
            Rs2TileObjectModel obj = gatherAction == Action.MINE ? pickRock(found, s.getLocation(), now, walkable) : nearest(found, s.getLocation());
            if (obj != null) {
                if (!alreadyWaited) Global.sleep((int) pace.reactionMs(random));
                boolean clicked = HumanClick.object(obj, op);
                if (clicked) {
                    clickedId = obj.getId();
                    clickedTile = obj.getWorldLocation(); // scene min tile: a 2x2 tree is registered on all four
                }
                return started(clicked, obj.getWorldLocation(), s);
            }
        }
        if (!near) {
            return walk(spot.getCenter(), 2, spot.getRadius(), spot.getName());
        }
        if (searchStart == 0) {
            searchStart = now;
            return Outcome.cont();
        }
        if (now - searchStart < SEARCH_MS) return Outcome.cont();
        triedSpots.add(spot.getName());
        spot = null;
        if (allTakenSince > 0) {
            if (triedSpots.size() >= Spots.forTask(task).size()) {
                triedSpots.clear();
                rotations++;
            }
            // past the rotations, fall through to the repick park below
            if (rotations < MAX_ROTATIONS) return Outcome.cont();
        }
        if (++repicks > MAX_REPICKS) {
            return Outcome.parked("found nothing to gather at " + String.join(", ", triedSpots));
        }
        return Outcome.cont();
    }

    private Outcome started(boolean clicked, WorldPoint at, AccountSnapshot s) {
        searchStart = 0;
        int dist = s.getLocation().distanceTo2D(at);
        long since = System.currentTimeMillis();
        // the old node's animation ended under BUSY_GAP_MS ago: only movement or an animation after the click counts
        boolean ok = clicked && Global.sleepUntil(() -> Rs2Player.isMoving()
                        || (skill == Skill.FISHING && Rs2Player.isInteracting())
                        || Rs2Player.isAnimating((int) Math.max(1, System.currentTimeMillis() - since)),
                Math.min(8000, 1800 + 600 * dist));
        if (ok) {
            failures = 0;
            repicks = 0;
            triedSpots.clear();
            AntiBan.afterAction();
            return Outcome.cont();
        }
        // another player taking the resource first is ordinary waiting, not a refusal
        if (clicked && clickedGone()) return Outcome.cont();
        refused.add(at);
        return fail("the " + skill.getName() + " target at " + at + " did not respond");
    }

    /** True when the clicked object id is no longer among the tile's game objects. */
    static boolean depleted(int clickedId, List<Integer> idsNowOnTile) {
        return !idsNowOnTile.contains(clickedId);
    }

    private boolean clickedGone() {
        if (clickedId < 0 || clickedTile == null) return false;
        List<Integer> now = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Client client = Microbot.getClient();
            Player me = client.getLocalPlayer();
            WorldView wv = me == null ? null : me.getWorldView();
            if (wv == null || wv.getScene() == null || wv.getPlane() != clickedTile.getPlane()) return null;
            LocalPoint lp = LocalPoint.fromWorld(wv, clickedTile);
            if (lp == null) return null;
            Tile t = wv.getScene().getTiles()[wv.getPlane()][lp.getSceneX()][lp.getSceneY()];
            if (t == null) return null;
            List<Integer> ids = new ArrayList<>();
            for (GameObject go : t.getGameObjects()) {
                if (go != null) ids.add(go.getId());
            }
            return ids;
        }).orElse(null);
        return now != null && depleted(clickedId, now);
    }

    private boolean busy() {
        int gap = BUSY_GAP_MIN_MS + random.nextInt(BUSY_GAP_MAX_MS - BUSY_GAP_MIN_MS + 1);
        return Rs2Player.isAnimating(gap) || Rs2Player.isMoving()
                || (skill == Skill.FISHING && Rs2Player.isInteracting());
    }

    private Next nextWhenFull(AccountSnapshot s) {
        Map<Integer, Integer> inv = s.getInventory();
        int ck = s.getLevels().getOrDefault(Skill.COOKING, 1);
        boolean rawFish = !cookBlocked && SideTraining.firstUsable(inv, SideTraining.RAW_FISH, ck) != 0;
        boolean cookNear = rawFish && choices.isCook() && cookTarget() != null;
        return SideTraining.plan(inv, 0, choices, ck, cookNear);
    }

    private boolean sideStillApplies(Next n, AccountSnapshot s) {
        Map<Integer, Integer> inv = s.getInventory();
        switch (n) {
            case COOK:
                return !cookBlocked && XpGuard.allowed(Action.COOK, choices.getProtectedSkills())
                        && SideTraining.firstUsable(inv, SideTraining.RAW_FISH, s.getLevels().getOrDefault(Skill.COOKING, 1)) != 0;
            case BURY:
                return XpGuard.allowed(Action.BURY, choices.getProtectedSkills())
                        && inv.keySet().stream().anyMatch(SideTraining.BONES::contains);
            default:
                return false;
        }
    }

    private Outcome doSide(Next n, AccountSnapshot s) {
        if (!sideStillApplies(n, s)) {
            side = null;
            return Outcome.cont();
        }
        switch (n) {
            case COOK: return cook(s);
            default: return bury(s);
        }
    }

    private Outcome cook(AccountSnapshot s) {
        Rs2TileObjectModel fire = cookTarget();
        int raw = SideTraining.firstUsable(s.getInventory(), SideTraining.RAW_FISH, s.getLevels().getOrDefault(Skill.COOKING, 1));
        if (fire == null) return cookFailed("no fire or range in reach");
        String why = cookOn(fire, raw, pace, random);
        return why == null ? Outcome.cont() : cookFailed(why);
    }

    static String cookOn(Rs2TileObjectModel fire, int raw, ApPace pace, Random random) {
        Global.sleep((int) pace.reactionMs(random));
        if (!Rs2Inventory.use(raw) || !Global.sleepUntil(Rs2Inventory::isItemSelected, 1500)) {
            return "could not select the raw fish";
        }
        // one fish cooks at once with no menu
        if (Rs2Inventory.itemQuantity(raw) == 1) {
            return HumanClick.object(fire, "Use") && Global.sleepUntil(() -> Rs2Inventory.itemQuantity(raw) == 0, 5000) ? null : "the last fish did not cook";
        }
        if (!HumanClick.object(fire, "Use") || !Global.sleepUntil(Rs2Widget::isProductionWidgetOpen, 5000)) {
            return "the cook menu did not open";
        }
        Global.sleep((int) pace.reactionMs(random));
        Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
        return Global.sleepUntil(Rs2Player::isAnimating, 3000) ? null : "cooking did not start";
    }

    private Outcome cookFailed(String reason) {
        log.info("Account Starter: cook: {}", reason);
        Rs2Inventory.deselect();
        if (++cookFails >= MAX_COOK_FAILS) {
            cookBlocked = true;
            side = null;
        }
        return Outcome.cont();
    }

    private Outcome bury(AccountSnapshot s) {
        int id = s.getInventory().keySet().stream().filter(SideTraining.BONES::contains).findFirst().orElse(0);
        int before = Rs2Inventory.itemQuantity(id);
        Global.sleep((int) pace.reactionMs(random));
        if (!Rs2Inventory.interact(id, "Bury") || !Global.sleepUntil(() -> Rs2Inventory.itemQuantity(id) < before, 2400)) {
            return fail("could not bury the bones");
        }
        return Outcome.cont();
    }

    private Outcome bank() {
        if (++bankVisits > MAX_BANK_VISITS) {
            return Outcome.parked("banked " + MAX_BANK_VISITS + " times without finishing " + task.name());
        }
        kit = newKit();
        return Outcome.cont();
    }

    /** A restart mid-task keeps working where the account stands, as a player would, instead of re-rolling the spot. */
    public static Spot standingIn(List<Spot> usable, WorldPoint here, Set<String> tried) {
        if (here == null) return null;
        return usable.stream().filter(sp -> !tried.contains(sp.getName()) && sp.getCenter().getPlane() == here.getPlane()
                && sp.getCenter().distanceTo(here) <= sp.getRadius() + 3).findFirst().orElse(null);
    }

    public static Spot pickSpot(List<Spot> usable, long spotSeed, Random r, Set<String> tried) {
        List<Spot> left = usable.stream().filter(sp -> !tried.contains(sp.getName())).collect(Collectors.toList());
        if (left.isEmpty()) return null;
        List<Spot> byName = new ArrayList<>(usable);
        byName.sort(Comparator.comparing(Spot::getName));
        // SplittableRandom mixes the seed; a fresh Random gives near seeds the same first draw
        Spot favourite = byName.get(new SplittableRandom(spotSeed).nextInt(byName.size()));
        if (left.contains(favourite) && r.nextDouble() < FAVOURITE_CHANCE) return favourite;
        return left.get(r.nextInt(left.size()));
    }

    private Outcome walk(WorldPoint to, int distance, int arriveWithin, String place) {
        return whileWalking(place, () -> {
            if (Rs2Walker.walkTo(to, distance)) return Outcome.cont();
            // spot centres can be water or a busy tile: stopping inside the spot's area is arriving
            WorldPoint at = Rs2Player.getWorldLocation();
            return at != null && at.getPlane() == to.getPlane() && at.distanceTo(to) <= arriveWithin ? Outcome.cont() : fail("could not reach " + place, true);
        });
    }

    private Kit newKit() {
        return new Kit(task, choices, snapshots, pace, random);
    }

    private Set<Integer> keep(AccountSnapshot s) {
        Set<Integer> keep = new HashSet<>();
        for (Need n : Needs.forTask(task, s)) keep.addAll(n.getAnyOf());
        return keep;
    }

    private boolean skiller() {
        return choices.getChosen().stream().noneMatch(t -> t.path() == ApPath.COMBAT);
    }

    static Rs2TileObjectModel cookTarget() {
        return Microbot.getRs2TileObjectCache().query().fromWorldView().ofType(TileObjectType.GAME).withNames(COOK_TARGETS)
                .nearestOnClientThread(COOK_REACH);
    }

    /** Must run on the client thread (reads the NPC composition). */
    static String netAction(Rs2NpcModel npc) {
        NPCComposition c = npc.getNpc() == null ? null : npc.getNpc().getTransformedComposition();
        if (c == null || c.getActions() == null) return null;
        return Arrays.stream(c.getActions()).filter(a -> a != null && NET_ACTIONS.contains(a.toLowerCase()))
                .findFirst().orElse(null);
    }

    static int xp(Skill skill) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getSkillExperience(skill)).orElse(0);
    }

    private static Action actionFor(Skill skill) {
        switch (skill) {
            case FISHING: return Action.FISH;
            case WOODCUTTING: return Action.CHOP;
            default: return Action.MINE;
        }
    }

    private Outcome fail(String reason) {
        return fail(reason, false);
    }

    private Outcome fail(String reason, boolean walk) {
        log.info("Account Starter: gather: {}", reason);
        return ++failures >= MAX_FAILURES ? Outcome.parked(reason) : walk ? Outcome.navigationFailed(reason) : Outcome.interactionFailed(reason);
    }
}
