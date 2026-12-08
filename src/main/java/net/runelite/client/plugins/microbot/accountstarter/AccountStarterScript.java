package net.runelite.client.plugins.microbot.accountstarter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Skill;
import net.runelite.api.events.GameTick;
import net.runelite.client.RuneLite;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.statemachine.StateMachineScript;
import net.runelite.client.plugins.microbot.statemachine.Transition;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.breakhandler.BreakPreparation;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.FreeSource;
import net.runelite.client.plugins.microbot.accountstarter.logic.Habits;
import net.runelite.client.plugins.microbot.accountstarter.logic.LoopRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.HarlanClaim;
import net.runelite.client.plugins.microbot.accountstarter.logic.NeedResolver;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.PanelModel;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.Phase;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.logic.Resolution;
import net.runelite.client.plugins.microbot.accountstarter.logic.SessionHistory;
import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spots;
import net.runelite.client.plugins.microbot.accountstarter.logic.StepCheck;
import net.runelite.client.plugins.microbot.accountstarter.logic.Surplus;
import net.runelite.client.plugins.microbot.accountstarter.logic.XpGuard;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import net.runelite.client.plugins.microbot.accountstarter.run.Activity;
import net.runelite.client.plugins.microbot.accountstarter.run.AntiBan;
import net.runelite.client.plugins.microbot.accountstarter.run.CombatActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.FocusActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.FoodRunActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.Kit;
import net.runelite.client.plugins.microbot.accountstarter.logic.QuestLampChoice;
import net.runelite.client.plugins.microbot.accountstarter.run.MudfootActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.PathActionActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.GatherActivity;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.shop.Rs2Shop;
import net.runelite.client.plugins.microbot.accountstarter.run.TabHome;
import net.runelite.client.plugins.microbot.accountstarter.run.JonActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.LampActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.LiveRecorder;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import net.runelite.client.plugins.microbot.accountstarter.run.SnapshotReader;
import net.runelite.client.plugins.microbot.accountstarter.run.SessionSetup;
import net.runelite.client.plugins.microbot.accountstarter.run.VoucherActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.Watchdogs;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;

@Singleton
@Slf4j
public class AccountStarterScript extends StateMachineScript<Phase> {
    private static final long PARK_RETRY_MS = LoopRules.PARK_RETRY_MS;
    private static final int PARK_RETRY_SPREAD_MS = LoopRules.PARK_RETRY_SPREAD_MS;
    private static final int QUEST_TRIES = 3;
    /** Tries of a Jon, lamp or voucher step before a failure stops the run. */
    private static final int STEP_TRIES = 3;
    /** Times a parked task is brought forward when nothing else is left to do. */
    private static final int EARLY_RETRIES = 3;

    private static final int MAX_LOOP_ERRORS = 20;
    private static final long ERROR_LOG_GAP_MS = 60_000L;
    private static final Path DIR = RuneLite.RUNELITE_DIR.toPath().resolve("microbot").resolve("irked-adventurepaths");

    private AccountStarterConfig config;
    private AccountStarterPlugin plugin;
    private ItemManager itemManager;
    private final Random random = new Random();

    private long accountHash;
    private String accountKey;
    private ResumeStore store;
    private ResumeState state;
    private final TabHome tabHome = new TabHome();
    private Habits habits;
    private ApPace pace;
    private long spotSeed;
    private SnapshotReader reader;
    private PlannerMemory memory;
    private SessionSetup setup = new SessionSetup(new Random());
    private final Map<ApTask, String> parked = Collections.synchronizedMap(new EnumMap<>(ApTask.class));
    private final Set<String> warnedUnbuilt = new HashSet<>();
    private volatile Activity current;
    private volatile Watchdogs watchdogs;
    @Getter
    private volatile Decision currentDecision;
    @Getter
    private volatile AccountSnapshot lastSnapshot;
    private volatile boolean wantsFood;
    private volatile boolean questGaveUp;
    private int questParks;
    /** Mudfoot's Big Adventure is held back until then after a park, so the tries are not back to back. */
    private volatile long questRetryAt;
    /** The game's own "quest still to do", before the hold above is applied. */
    private volatile boolean questPending;
    /** Lamps that failed this session; the planner leaves them alone until restart. */
    private final Set<Integer> lampsSetAside = ConcurrentHashMap.newKeySet();
    /** Voucher rewards whose redemption failed this session; the planner tries the next one. */
    private final Set<VoucherReward> vouchersSetAside = ConcurrentHashMap.newKeySet();
    /** Jon gave no members reward this session: members rewards stop counting as pending so the run can finish. */
    private volatile boolean membersBlocked;
    private final Map<ApTask, Integer> parkCounts = new ConcurrentHashMap<>();
    private final Map<ApTask, Integer> parkXp = new ConcurrentHashMap<>();
    private final Map<ApTask, Integer> harlanWaits = new EnumMap<>(ApTask.class);
    private long harlanWaitUntil;
    private Set<ApTask> harlanWaitTasks = Collections.emptySet();
    /** Set once the quest is parked for a retry: it stays due after the Ranged and Magic tasks finish. */
    private volatile boolean questLatched;
    /** Why the quest was given up this session, or null. */
    private volatile String questGaveUpReason;
    private volatile long foodBlockedUntil;
    private final Map<ApTask, Long> parkedUntil = new ConcurrentHashMap<>();
    private final Map<ApTask, Integer> earlyRetries = new EnumMap<>(ApTask.class);
    private final Map<Decision.Kind, Integer> stepFails = new EnumMap<>(Decision.Kind.class);
    private final AtomicReference<String> sessionSpot = new AtomicReference<>();
    @Getter
    private volatile long sessionStartMs;
    private int firstTick;
    private Decision.Kind lastStepKind;
    private ApTask lastFocused;
    private String lastStepFingerprint;
    @Getter
    private volatile String status = "";
    /** stopPlugin toggles on the EDT later, so the loop must not plan once this is set. */
    private volatile boolean stopping;
    private int loopErrors;
    private BreakPreparation.Handle breakPrep;
    private SessionHistory history;
    /** Task states when this session first read them; the history entry counts against these. */
    private Map<ApTask, TaskState> sessionBaseline;
    private volatile String stopReason;
    @Getter
    private volatile String historyLine;
    private long lastErrorLogMs;
    @Getter
    private volatile boolean settled;
    @Getter
    private volatile boolean finished;
    @Getter
    private volatile PanelModel.XpSample xpSample;
    /** Facts the derived Phase is computed from, besides the ones above. */
    private volatile boolean waiting;
    private volatile boolean recovering;
    private volatile int tickNow;
    /** Game tick the not-participating varbit was first seen on, or -1. */
    private int stopSeenTick = -1;
    /** Snapshot from when the running step started; the step's expected change is checked against it. */
    private volatile AccountSnapshot stepBefore;
    private Phase lastPhase = Phase.STARTING;
    private volatile String lastObjective = "-";
    private volatile String lastReason = "-";
    private volatile String lastExpected = "-";
    private volatile String lastObserved = "-";
    private volatile String lastRecovery = "-";

    public boolean run(AccountStarterConfig config, AccountStarterPlugin plugin, ItemManager itemManager) {
        this.config = config;
        this.plugin = plugin;
        this.itemManager = itemManager;
        // shops spend against the Spending limit; the account's state is loaded later, so read it when asked
        Kit.useWallet(() -> state == null ? 0 : budget(read()), n -> {
            if (state == null || n <= 0) return;
            state.setCoinsSpent(state.getCoinsSpent() + n);
            saveState();
        });
        accountHash = -1;
        accountKey = null;
        store = null;
        state = null;
        reader = null;
        parked.clear();
        parkedUntil.clear();
        earlyRetries.clear();
        parkCounts.clear();
        parkXp.clear();
        stepFails.clear();
        warnedUnbuilt.clear();
        current = null;
        currentDecision = null;
        lastSnapshot = null;
        sessionStartMs = System.currentTimeMillis();
        firstTick = -1;
        setup = new SessionSetup(new Random());
        lastStepKind = null;
        lastStepFingerprint = null;
        lastFocused = null;
        status = "starting";
        waiting = false;
        recovering = false;
        stopSeenTick = -1;
        stepBefore = null;
        lastPhase = Phase.STARTING;
        lastObjective = lastReason = lastExpected = lastObserved = lastRecovery = "-";
        stopping = false;
        loopErrors = 0;
        lastErrorLogMs = 0;
        settled = false;
        finished = false;
        questGaveUp = false;
        questParks = 0;
        resetWaits();
        foodBlockedUntil = 0;
        wantsFood = false;
        sessionSpot.set(null);
        xpSample = null;
        history = null;
        historyLine = null;
        sessionBaseline = null;
        stopReason = null;
        watchdogs = new Watchdogs(config, this::abortActivity, this::stop);
        // an earlier script may have left the lock on, and then no break would ever start
        BreakHandlerScript.setLockState(false);
        if (breakPrep != null) breakPrep.close();
        breakPrep = BreakPreparation.register("irked-accountstarter");
        AntiBan.setup();
        log.info("Account Starter {} started", AccountStarterPlugin.version);
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::loop, 0, 300, TimeUnit.MILLISECONDS);
        return true;
    }

    public Map<ApTask, String> getParked() {
        synchronized (parked) {
            // EnumMap's copy constructor throws on an empty non-EnumMap source (parked is a synchronized wrapper)
            Map<ApTask, String> copy = new EnumMap<>(ApTask.class);
            copy.putAll(parked);
            return copy;
        }
    }

    private void loop() {
        try {
            if (stopping) return;
            // the framework step() checks the base guard and evaluates the phase transitions, then calls onState
            if (!step()) {
                watchdogs.paused();
                answerBreakRequest();
            }
            loopErrors = 0;
        } catch (Exception e) {
            if (!isRunning() || stopping) return;
            loopErrors++;
            long now = System.currentTimeMillis();
            if (loopErrors == 1 || now - lastErrorLogMs >= ERROR_LOG_GAP_MS) {
                lastErrorLogMs = now;
                log.warn("Account Starter: loop error ({} in a row): {}", loopErrors, e.toString());
            }
            if (loopErrors >= MAX_LOOP_ERRORS) stop(MAX_LOOP_ERRORS + " loop errors in a row, last: " + e);
        }
    }

    private void tick() {
        if (stopping) return;
        if (!Microbot.isLoggedIn()) {
            watchdogs.paused();
            // a scene load or world hop is not a logout: pause, keep the settle, XP baseline and watchdogs
            if (LoopRules.briefOutage(Microbot.getClient().getGameState())) return;
            settled = false;
            firstTick = -1;
            watchdogs.disarm();
            String why = setup.whileLoggedOut();
            if (why != null) stop(why);
            return;
        }
        // runsWhileLoggedOut() skips super.run()'s world-location check: logged in but not placed yet is not ready
        if (Rs2Player.getWorldLocation() == null) {
            watchdogs.paused();
            return;
        }
        if (SessionSetup.breakActive() || !ensureAccount() || setup.busy()) {
            watchdogs.paused();
            return;
        }
        // a break handler is waiting: once nothing holds the lock (a fight, a dialogue), say so and start nothing new
        BreakPreparation.Handle prep = breakPrep;
        if (prep != null && prep.isRequested()) {
            watchdogs.paused();
            if (!BreakHandlerScript.isLockState()) {
                prep.ready();
                return;
            }
        }
        if (setup.backFromLogout()) {
            log.info("Account Starter: back in game; re-planning from the game's state");
            abortCurrent();
        }
        int now = Microbot.getClientThread().invoke(() -> {
            return Microbot.getClient().getTickCount();
        });
        tickNow = now;
        if (firstTick < 0) firstTick = now;
        AccountSnapshot s = read();
        if (!s.isLoggedIn() || !LoopRules.settled(now, firstTick, s)) {
            settled = false;
            return;
        }
        if (!settled) xpSample = null;
        settled = true;
        if (sessionBaseline == null && s.getProgress() != null) sessionBaseline = new EnumMap<>(s.getProgress().getTasks());
        sampleXp(s);
        Set<Skill> protectedNow = choices().getProtectedSkills();
        if (!watchdogs.armedFor(protectedNow)) {
            watchdogs.arm(s, protectedNow);
            // one hit back gives Hitpoints XP that cannot be taken away
            if (protectedNow.contains(Skill.HITPOINTS) && !Rs2Combat.setAutoRetaliate(false)) {
                stop("could not turn auto retaliate off");
                return;
            }
        }
        Optional<Outcome> w = watchdogs.check(s, activityKey());
        if (w.isPresent()) {
            onWatchdog(w.get());
            return;
        }
        if (current == null || !current.walking()) setup.hold();
        if (current == null && !plan(s)) return;
        Activity a = current;
        if (a == null) return;
        if (a instanceof FoodRunActivity) status = a.describe();
        settle(a.tick(s), s);
        tabHome.tick((a instanceof CombatActivity || a instanceof GatherActivity) && !Rs2Bank.isOpen() && !Rs2Shop.isOpen()
                && !Rs2Dialogue.isInDialogue(), random);
        Global.sleep(random.nextInt(300));
    }

    @Override
    protected Phase initialState() {
        return Phase.STARTING;
    }

    /** Every pair, guarded by the derived phase: the phase is computed from the script's facts, never stored twice. */
    @Override
    protected List<Transition<Phase>> defineTransitions() {
        List<Transition<Phase>> out = new ArrayList<>();
        for (Phase from : Phase.values()) {
            for (Phase to : Phase.values()) {
                if (from != to) out.add(Transition.from(from).when(() -> derivePhase() == to, "phase == " + to)
                        .because(because(to)).goTo(to));
            }
        }
        return out;
    }

    private static String because(Phase to) {
        return "derived phase is " + to;
    }

    @Override
    protected void onState(Phase phase) {
        tick();
    }

    /** Rethrown so loop() still counts the error towards MAX_LOOP_ERRORS. */
    @Override
    protected Phase onError(Phase phase, Exception e) {
        throw e instanceof RuntimeException ? (RuntimeException) e : new IllegalStateException(e);
    }

    @Override
    protected void onTransition(Phase from, Phase to, String reason) {
        logPhase(from, to);
    }

    public String getPhase() {
        return derivePhase().name();
    }

    private Phase derivePhase() {
        Decision d = currentDecision;
        Activity a = current;
        return Phase.of(stopping, finished, settled, a == null || d == null ? null : d.getKind(),
                a instanceof FoodRunActivity, waiting, recovering);
    }

    /** One line per phase change, never per tick. */
    private synchronized void logPhase(Phase from, Phase to) {
        lastPhase = to;
        String blocker = parked.isEmpty() ? (stopReason == null ? "-" : stopReason) : parkedText();
        String line = String.format("[AS] %s -> %s objective=%s reason=%s expected=%s observed=%s recovery=%s blocker=%s",
                from, to, lastObjective, lastReason, lastExpected, lastObserved, lastRecovery, blocker);
        log.info("{}", line);
        LiveRecorder.status(line);
    }

    /** stop() can end the run before the framework gets to evaluate the next transition. */
    private void logPhaseIfChanged() {
        Phase now = derivePhase();
        if (now != lastPhase) logPhase(lastPhase, now);
    }

    /** Without this super.run() is false while logged out and the relogin branch in tick() never runs. */
    @Override
    protected boolean runsWhileLoggedOut() {
        return true;
    }

    private boolean ensureAccount() {
        long hash = Microbot.getClientThread().invoke(() -> {
            return Microbot.getClient().getAccountHash();
        });
        if (hash == -1) return false;
        if (hash == accountHash) return true;
        abortCurrent();
        settled = false;
        firstTick = -1;
        lastStepKind = null;
        lastStepFingerprint = null;
        lastFocused = null;
        saveState();
        AccountPersonality p = AccountPersonality.load(DIR, hash);
        accountHash = hash;
        accountKey = p.key();
        store = new ResumeStore(DIR);
        state = store.load(accountKey);
        sessionSpot.set(state.getCombatSpot());
        history = loadHistory(accountKey);
        historyLine = SessionHistory.line(history.before(sessionStartMs));
        sessionBaseline = null;
        habits = Habits.draw(p.seedFor("habits"));
        pace = ApPace.draw(p.seedFor("pace")).forSession(random);
        spotSeed = p.seedFor("spots");
        watchdogs.reset(habits.getStuckAfterMs());
        reader = new SnapshotReader(itemManager, state);
        memory = new PlannerMemory();
        Arrays.stream(ApTask.values()).filter(x -> x.name().equals(state.getCurrentTask())).findFirst()
                .ifPresent(memory::setCurrentTask);
        HarlanClaim.load(state.getHarlanClaimMs(), ms -> {
            state.setHarlanClaimMs(ms);
            saveState();
        });
        parked.clear();
        parkedUntil.clear();
        earlyRetries.clear();
        parkCounts.clear();
        parkXp.clear();
        stepFails.clear();
        questGaveUp = false;
        questParks = 0;
        resetWaits();
        foodBlockedUntil = 0;
        warnedUnbuilt.clear();
        lastSnapshot = null;
        LiveRecorder.account(p.label());
        log.info("Account Starter: account {} loaded{}", p.label(), p.persistent() ? "" : " (session-only personality)");
        return true;
    }

    private void resetWaits() {
        questRetryAt = 0;
        questPending = false;
        lampsSetAside.clear();
        vouchersSetAside.clear();
        membersBlocked = false;
        harlanWaits.clear();
        harlanWaitUntil = 0;
        harlanWaitTasks = Collections.emptySet();
        questLatched = false;
        questGaveUpReason = null;
    }

    private void sampleXp(AccountSnapshot s) {
        Decision d = currentDecision;
        Skill skill = d == null || d.getTask() == null ? null : d.getTask().skill();
        if (skill == null) return;
        PanelModel.XpSample old = xpSample;
        if (old != null && old.getSkill() == skill) return;
        xpSample = new PanelModel.XpSample(skill, s.getXp().getOrDefault(skill, 0), System.currentTimeMillis());
    }

    public boolean isWalking() {
        Activity a = current;
        return a != null && a.walking();
    }

    public String walkingTo() {
        Activity a = current;
        return a == null ? null : a.walkingTo();
    }

    public boolean isStopping() {
        return stopping;
    }

    void onGameTick(GameTick e) {
        Watchdogs w = watchdogs;
        if (w != null && isRunning()) w.onGameTick(e);
        LiveRecorder.status(status);
    }

    private void onWatchdog(Outcome o) {
        if (o.getKind() == Outcome.Kind.CONTINUE) return;
        if (o.getKind() == Outcome.Kind.NATURAL_POINT) clearCurrent();
        settle(o, read());
    }

    private String activityKey() {
        Decision d = currentDecision;
        if (current == null || d == null) return null;
        return d.getTask() != null ? d.getTask().name() : d.getKind().name();
    }

    private boolean plan(AccountSnapshot s) {
        if (stopping) return false;
        waiting = false;
        retryParked();
        Choices base = choices();
        // activities see the plain choices; only the planner trains an alternative path's tasks instead of the Combat path's
        Choices c = LoopRules.withoutParked(base, getParked().keySet());
        Choices planned = LoopRules.withoutParked(base.withAlternatives(s.getProgress()), getParked().keySet());
        boolean skiller = base.getChosen().stream().noneMatch(t -> t.path() == ApPath.COMBAT);
        String questSkip = config.questOnly() || !s.isMudfootToDo() ? null : Planner.questSkipReason(base);
        if (questSkip != null && warnedUnbuilt.add(questSkip)) log.info("Account Starter: {}", questSkip);
        Decision d = config.questOnly()
                ? Planner.questOnly(s, config.questLampSkill() != QuestLampChoice.AUTO)
                : Planner.next(s, planned, config.pacing(), memory, habits.tuning(), System.currentTimeMillis(), random,
                        false, budget(s), this::bidPrice,
                        t -> LoopRules.tilesTo(s.getLocation(),
                                Spots.usable(t, s.getLevels(), skiller, Needs.edible(s))),
                        config.questLampSkill() != QuestLampChoice.AUTO);
        LiveRecorder.decision(d.getKind().name(), d.getTask() == null ? null : d.getTask().name(), d.getReason());
        lastObjective = d.getTask() != null ? d.getTask().name() : d.getKind().name();
        lastReason = d.getReason();
        if (d.getKind() != Decision.Kind.STOP) stopSeenTick = -1;
        switch (d.getKind()) {
            case WAIT:
                waiting = current == null;
                return current != null;
            case DONE:
                if (holdOn(retrySoon() || questWaiting())) return false;
                // a quest given up is not a full finish: no logout, and the reason says so
                if (questGaveUpReason != null && !config.questOnly()) {
                    stop(LoopRules.gaveUpFinish(questGaveUpReason) + (parked.isEmpty() ? "" : "; parked: " + parkedText()));
                    return false;
                }
                logOutIfWanted();
                if (!parked.isEmpty()) {
                    stop("finished what could be done; parked: " + parkedText() + membersNote());
                } else {
                    finished = true;
                    stop((config.questOnly() ? d.getReason() : "all chosen Adventure Path tasks done and claimed") + membersNote());
                }
                return false;
            case STOP:
                if (varbitStopFaded()) return false;
                if (holdOn(harlanWaiting(s, planned, d) || questWaiting())) return false;
                if (s.getProgress().isParticipating() && !s.getProgress().isIronman() && holdOn(retrySoon())) return false;
                stop(parked.isEmpty() ? d.getReason() : d.getReason() + "; parked: " + parkedText());
                return false;
            default:
                break;
        }
        if (current != null) {
            if (sameAs(d)) return true;
            abortCurrent();
        }
        Activity a = activityFor(d, s, c, planned);
        if (a == null) {
            String kind = d.getTask() != null ? (d.getTask().path() == ApPath.GATHERER ? "gathering" : "combat") : d.getKind().name();
            if (warnedUnbuilt.add(kind)) log.info("Account Starter: not built yet: {}", kind);
            if (d.getTask() == null) {
                stop("not built yet: " + kind);
            } else {
                parked.put(d.getTask(), "not built yet: " + kind);
            }
            return false;
        }
        if (stopping) {
            a.abort();
            return false;
        }
        current = a;
        currentDecision = d;
        stepBefore = s;
        recovering = false;
        lastExpected = lastObserved = lastRecovery = "-";
        status = a.describe();
        LiveRecorder.activity(a.describe());
        log.info("Account Starter: {} ({})", a.describe(), d.getReason());
        String task = d.getTask() != null ? d.getTask().name() : d.getKind().name();
        if (!task.equals(state.getCurrentTask())) {
            state.setCurrentTask(task);
            saveState();
        }
        return true;
    }

    private String membersNote() {
        return membersBlocked ? "; members rewards not claimed: check Jon by hand" : "";
    }

    private boolean holdOn(boolean waits) {
        if (waits) waiting = true;
        return waits;
    }

    /** c: the plain choices; planned: the alternative-path-aware ones the planner decided with. */
    Activity activityFor(Decision d, AccountSnapshot s, Choices c, Choices planned) {
        switch (d.getKind()) {
            case STARTER_KIT:
            case CLAIM_AT_JON:
                List<ApTask> unclaimed = s.getProgress().getTasks().entrySet().stream()
                        .filter(e -> e.getValue() == TaskState.DONE_UNCLAIMED).map(Map.Entry::getKey)
                        .collect(Collectors.toList());
                return new JonActivity(d.getKind(), unclaimed, store, accountKey, state, pace, random, config, burying(c),
                        usedLater(s, planned), () -> StepCheck.membersClaims(read()));
            case DO_TASK: {
                // an open bank (left by Jon's claim) is the kit's first: the focus waits for the next pause
                if (!d.getTask().alternative() && d.getTask() != lastFocused && !Rs2Player.isInCombat() && !Rs2Player.isMoving()
                        && !Rs2Bank.isOpen()) {
                    lastFocused = d.getTask();
                    return new FocusActivity(d.getTask(), habits.getCheckPathsChance(), pace, random);
                }
                Activity food = foodFirst(d.getTask(), s, c);
                if (food != null) return food;
                if (d.getTask().kind() != ApTask.Kind.LEVEL) {
                    return new PathActionActivity(d.getTask(), c, this::read, pace, random);
                }
                return d.getTask().path() == ApPath.GATHERER
                        ? new GatherActivity(d.getTask(), c, this::read, pace, random, habits, spotSeed)
                        : new CombatActivity(d.getTask(), c, this::read, pace, random, habits, spotSeed, sessionSpot, config.pickUpArrows());
            }
            case DO_QUEST: {
                boolean fighting = Rs2Player.isInCombat() || Rs2Player.getInteracting() != null || Rs2Dialogue.isInDialogue();
                if (!config.questOnly() && System.currentTimeMillis() >= foodBlockedUntil && MudfootActivity.foodRunWanted(state.getMudfootStep(), fighting, Rs2Bank.getBankLiveEpoch() > 0,
                        Needs.edible(s), Needs.bankedFood(s), NeedResolver.canCatchAndCook(s))) {
                    return new FoodRunActivity(ApTask.RANGED_5, c, this::read, pace, random, spotSeed, MudfootActivity.MIN_FOOD);
                }
                return new MudfootActivity(c, pace, random, config.questOnly(), state.getMudfootStep(), step -> {
                    state.setMudfootStep(step);
                    saveState();
                });
            }
            case USE_LAMP:
                if (s.carried(ApTask.LAMP_ID) > 0 && !s.getSetAside().contains(ApTask.LAMP_ID)
                        && Planner.lampSkill(planned, s.getLevels()).isPresent()) {
                    return new LampActivity(planned, ApTask.LAMP_ID, "Lamp of the Gatherer", lv -> config.lampSkill().resolve(planned, lv),
                            pace, random);
                }
                return new LampActivity(planned, ApTask.QUEST_LAMP_ID, "antique lamp", lv -> config.questLampSkill().resolve(planned, lv),
                        pace, random);
            case REDEEM_VOUCHER:
                return new VoucherActivity(d.getVoucher(), pace, random, burying(c));
            default:
                return null;
        }
    }

    private static Set<Integer> usedLater(AccountSnapshot s, Choices c) {
        Set<Integer> out = new HashSet<>();
        for (ApTask t : c.getChosen()) {
            if (s.getProgress().of(t) != TaskState.NOT_DONE) continue;
            Needs.forTask(t, s).forEach(n -> out.addAll(n.getAnyOf()));
            out.addAll(LoopRules.gearPicks(t, s, c));
        }
        out.removeAll(Needs.FOOD);
        return out;
    }

    private Activity foodFirst(ApTask task, AccountSnapshot s, Choices c) {
        if (!task.fights()) return null;
        for (Need n : Needs.forTask(task, s)) {
            if (n.getFree() != FreeSource.CATCH_AND_COOK) continue;
            Resolution r = NeedResolver.resolve(n, s, false, 0, id -> 0, 1);
            if (r.getKind() == Resolution.Kind.FREE) return new FoodRunActivity(task, c, this::read, pace, random, spotSeed);
        }
        return null;
    }

    private static boolean burying(Choices c) {
        return c.isBury() && XpGuard.allowed(Action.BURY, c.getProtectedSkills());
    }

    private int budget(AccountSnapshot s) {
        return Surplus.budget(config.coinBudget(), state.getCoinsSpent(), s.getCoins(), config.coinReserve());
    }

    private void settle(Outcome o, AccountSnapshot s) {
        LiveRecorder.outcome(o.getKind().name(), o.getReason());
        switch (o.getKind()) {
            case CONTINUE:
                return;
            case NATURAL_POINT:
                if (CombatActivity.OUT_OF_FOOD.equals(o.getReason())) wantsFood = true;
                if (o.isReplan()) clearCurrent();
                plan(s);
                return;
            case DONE: {
                log.info("Account Starter: done: {}", o.getReason());
                Decision d = currentDecision;
                boolean foodRun = current instanceof FoodRunActivity;
                boolean jonStalled = current instanceof JonActivity && ((JonActivity) current).isMembersStalled();
                clearCurrent();
                if (d == null || d.getTask() != null) {
                    lastStepKind = null;
                    return;
                }
                // a pre-quest food run changes little in the fingerprint and is not the step itself
                if (foodRun) {
                    // finished but still short (no spot, nothing caught): no repeat-stop for it, so hold food runs off instead
                    if (Needs.edible(read()) < MudfootActivity.MIN_FOOD) {
                        foodBlockedUntil = System.currentTimeMillis() + PARK_RETRY_MS + random.nextInt(PARK_RETRY_SPREAD_MS);
                    }
                    return;
                }
                // varbits can land a tick after the dialogue closes: give the expected change a moment before calling it a miss
                AccountSnapshot before = stepBefore;
                Global.sleepUntil(() -> StepCheck.mismatch(d, before, read()) == null, 1800);
                AccountSnapshot after = read();
                // Jon giving no members reward is not a failed step: stop asking for them, carry on with the rest
                boolean membersStall = d.getKind() == Decision.Kind.CLAIM_AT_JON
                        && (jonStalled || StepCheck.membersOnlyNoRise(before, after));
                if (membersStall && !membersBlocked) {
                    membersBlocked = true;
                    log.info("Account Starter: Jon gave no members reward; not asking again this session");
                }
                String bad = membersStall ? null : StepCheck.mismatch(d, before, after);
                if (bad != null && d.getKind() == Decision.Kind.REDEEM_VOUCHER && d.getVoucher() != null) {
                    log.info("Account Starter: voucher {} set aside for this session: {}", d.getVoucher(), bad);
                    vouchersSetAside.add(d.getVoucher());
                    return;
                }
                if (bad != null) {
                    int at = bad.indexOf("; observed ");
                    lastExpected = at < 0 ? bad : bad.substring(0, at);
                    lastObserved = at < 0 ? "-" : bad.substring(at + 2);
                    int fails = stepFails.merge(d.getKind(), 1, Integer::sum);
                    log.info("Account Starter: {} reported done but {}", d.getKind(), bad);
                    if (fails >= STEP_TRIES) {
                        stop(d.getKind() + " did not change anything " + STEP_TRIES + " times: " + bad);
                    } else {
                        recovering = true;
                        lastRecovery = "retry " + fails + "/" + STEP_TRIES;
                    }
                    return;
                }
                stepFails.remove(d.getKind());
                recovering = false;
                String fp = LoopRules.fingerprint(after);
                if (LoopRules.repeatsWithoutProgress(lastStepKind, lastStepFingerprint, d.getKind(), fp)) {
                    stop(d.getKind() == Decision.Kind.CLAIM_AT_JON
                            ? "Jon gave nothing twice; the rewards left may need a members world"
                            : d.getKind() + " finished twice without changing anything");
                    return;
                }
                lastStepKind = d.getKind();
                lastStepFingerprint = fp;
                return;
            }
            default:
                if (JonActivity.OPTED_OUT.equals(o.getReason()) || JonActivity.NOT_REJOINED.equals(o.getReason())) {
                    stop(o.getReason());
                    return;
                }
                if (current instanceof LampActivity) {
                    int lamp = ((LampActivity) current).getLampId();
                    log.info("Account Starter: lamp {} set aside for this session, carrying on: {}", lamp, o.getReason());
                    lampsSetAside.add(lamp);
                    clearCurrent();
                    return;
                }
                if (current instanceof FoodRunActivity) {
                    log.info("Account Starter: no food runs for a while: {}", o.getReason());
                    foodBlockedUntil = LoopRules.retryAtMs(o, System.currentTimeMillis(), random).orElse(Long.MAX_VALUE);
                    wantsFood = false;
                    clearCurrent();
                    return;
                }
                Decision d = currentDecision;
                clearCurrent();
                if (d != null && d.getTask() != null) {
                    log.info("Account Starter: parked {}: {}", d.getTask(), o.getReason());
                    parked.put(d.getTask(), o.getReason());
                    int xp = lastSnapshot == null || d.getTask().skill() == null ? 0 : lastSnapshot.getXp().getOrDefault(d.getTask().skill(), 0);
                    int parks = LoopRules.parkCount(parkCounts.getOrDefault(d.getTask(), 0), parkXp.getOrDefault(d.getTask(), 0), xp);
                    parkCounts.put(d.getTask(), parks);
                    parkXp.put(d.getTask(), xp);
                    // an UNAVAILABLE outcome has no retry time, and a task parked this often stays parked for the run
                    if (parks < LoopRules.MAX_PARKS) {
                        LoopRules.retryAtMs(o, System.currentTimeMillis(), random).ifPresent(t -> parkedUntil.put(d.getTask(), t));
                    }
                    lastRecovery = o.getKind() == Outcome.Kind.UNAVAILABLE ? "unavailable, no retry" : "parked, retry later";
                } else if (d != null && d.getKind() == Decision.Kind.DO_QUEST) {
                    if (++questParks < QUEST_TRIES) {
                        long delay = LoopRules.questRetryDelayMs(o.getReason(), HarlanClaim.minutesLeft(System.currentTimeMillis()), random);
                        questRetryAt = System.currentTimeMillis() + delay;
                        questLatched = true;
                        log.info("Account Starter: Mudfoot's Big Adventure parked, trying again in {} min: {}", delay / 60_000, o.getReason());
                    } else {
                        log.info("Account Starter: Mudfoot's Big Adventure set aside this session: {}", o.getReason());
                        questGaveUp = true;
                        questGaveUpReason = o.getReason();
                        if (config.questOnly()) stop(o.getReason());
                    }
                } else if (d != null && d.getKind() == Decision.Kind.REDEEM_VOUCHER && d.getVoucher() != null) {
                    log.info("Account Starter: voucher {} set aside for this session: {}", d.getVoucher(), o.getReason());
                    vouchersSetAside.add(d.getVoucher());
                } else if (d != null && stepFails.merge(d.getKind(), 1, Integer::sum) < STEP_TRIES) {
                    log.info("Account Starter: {} failed, trying again: {}", d.getKind(), o.getReason());
                } else {
                    stop(o.getReason());
                }
        }
    }

    private AccountSnapshot read() {
        AccountSnapshot base = reader.read(Rs2Bank.getBankLiveEpoch() > 0);
        questPending = base.isMudfootToDo() && (config.doMudfoot() || config.questOnly()) && !questGaveUp;
        AccountSnapshot s = base.toBuilder().setAside(Set.copyOf(lampsSetAside)).voucherSetAside(Set.copyOf(vouchersSetAside)).membersBlocked(membersBlocked)
                // a parked quest waits its turn: the planner carries on with other work meanwhile
                .mudfootToDo(questPending && System.currentTimeMillis() >= questRetryAt).questLatched(questLatched)
                .foodBlocked(System.currentTimeMillis() < foodBlockedUntil).shopsAllowed(config.buyAtVarrockShops()).optInAllowed(config.allowOptIn()).foodStock(habits.getFoodStock()).protectedSkills(choices().getProtectedSkills()).wantsFood(wantsFood).build();
        if (wantsFood && Needs.edible(s) > 0) wantsFood = false;
        lastSnapshot = s;
        return s;
    }

    /**
     * Not-participating and ironman come from varbits that can lag a login: seen once, hold off on a later tick before
     * stopping on it. True means do not stop (yet, or it faded).
     */
    private boolean varbitStopFaded() {
        Progress p = read().getProgress();
        boolean good = p.isParticipating() && !p.isIronman();
        if (good) {
            boolean faded = stopSeenTick >= 0;
            stopSeenTick = -1;
            return faded;
        }
        if (stopSeenTick < 0) stopSeenTick = tickNow;
        if (tickNow <= stopSeenTick) return true;
        stopSeenTick = -1;
        return false;
    }

    Choices choices() {
        if (config.questOnly()) return Choices.questOnly();
        return Choices.from(config.preset(),
                LoopRules.targets(config.attackTarget(), config.strengthTarget(), config.defenceTarget(),
                        config.rangedTarget(), config.magicTarget(), config.fishingTarget(),
                        config.woodcuttingTarget(), config.miningTarget()),
                config.buryBones(), config.cookFood(), config.cookFood());
    }

    private long guidePrice(long itemId) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> itemManager.getItemPrice((int) itemId)).orElse(0L);
    }

    private long bidPrice(long itemId) {
        return Surplus.buyPrice(guidePrice(itemId), habits.getGePremium(), 0);
    }

    private boolean sameAs(Decision d) {
        Decision c = currentDecision;
        return c != null && c.getKind() == d.getKind() && c.getTask() == d.getTask() && c.getVoucher() == d.getVoucher();
    }

    private String parkedText() {
        return getParked().entrySet().stream().map(e -> e.getKey().name() + ": " + e.getValue())
                .collect(Collectors.joining("; "));
    }

    private void clearCurrent() {
        current = null;
        currentDecision = null;
    }

    private void abortActivity() {
        Activity a = current;
        if (a != null) a.abort();
    }

    private void abortCurrent() {
        Activity a = current;
        clearCurrent();
        if (a != null) a.abort();
    }

    /** stop() on the script thread and shutdown() on the EDT can both save. */
    private synchronized void saveState() {
        if (state != null) state.setCombatSpot(sessionSpot.get());
        if (store != null && state != null) store.save(accountKey, state);
        saveHistory();
    }

    private String historyKey(String account) {
        return "history." + account;
    }

    private SessionHistory loadHistory(String account) {
        try {
            SessionHistory h = Microbot.getConfigManager() == null ? null
                    : Microbot.getConfigManager().getConfiguration(AccountStarterConfig.GROUP, historyKey(account), SessionHistory.class);
            return h != null && h.sessions != null ? h : new SessionHistory();
        } catch (Exception e) {
            return new SessionHistory();
        }
    }

    /** This session is saved as it goes, so a client crash still leaves it in the history. */
    private void saveHistory() {
        AccountSnapshot s = lastSnapshot;
        Map<ApTask, TaskState> base = sessionBaseline;
        if (history == null || base == null || s == null || s.getProgress() == null || Microbot.getConfigManager() == null) return;
        SessionHistory.Entry e = SessionHistory.Entry.of(sessionStartMs, System.currentTimeMillis(), base,
                s.getProgress().getTasks(), stopReason);
        if (!e.worthKeeping()) return;
        history.upsert(e);
        try {
            Microbot.getConfigManager().setConfiguration(AccountStarterConfig.GROUP, historyKey(accountKey), history);
        } catch (Exception ex) {
            log.warn("Account Starter: could not save the session history: {}", ex.toString());
        }
    }

    /** Runs before stop(): stopPlugin shuts this thread down, and the logout has to finish first. */
    private void logOutIfWanted() {
        if (config.logOutWhenDone()) log.info("Account Starter: logging out: {}", Rs2Player.logoutWithoutAutoLogin());
    }

    private void retryParked() {
        long now = System.currentTimeMillis();
        parkedUntil.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            log.info("Account Starter: trying parked {} again", e.getKey());
            parked.remove(e.getKey());
            return true;
        });
    }

    /**
     * Nothing else is left to do: try the parked tasks again in a minute or three instead of stopping on the first
     * park. Each task is brought forward EARLY_RETRIES times; after that the run stops as before.
     */
    private boolean retrySoon() {
        long now = System.currentTimeMillis();
        long soon = now + 60_000L + random.nextInt(120_000);
        boolean waiting = false;
        for (Map.Entry<ApTask, Long> e : parkedUntil.entrySet()) {
            // this runs every loop while waiting: only an entry beyond the whole window is brought forward
            if (e.getValue() > now + 180_000L) {
                if (earlyRetries.merge(e.getKey(), 1, Integer::sum) > EARLY_RETRIES) continue;
                e.setValue(soon);
                log.info("Account Starter: nothing else to do; trying parked {} again shortly", e.getKey());
            }
            waiting = true;
        }
        if (waiting) status = "nothing else to do; trying parked tasks again shortly";
        return waiting;
    }

    /** The quest was parked a few minutes ago and is still to do: wait for its retry instead of ending the run. */
    private boolean questWaiting() {
        long left = questRetryAt - System.currentTimeMillis();
        if (!questPending || left <= 0) return false;
        status = "waiting to try Mudfoot's Big Adventure again (" + (left / 60_000 + 1) + " min)";
        return true;
    }

    /**
     * The only thing in the way is Captain Harlan's 30-minute cooldown: wait it out, then plan again. Each blocked task
     * gets LoopRules.MAX_HARLAN_WAITS waits, so this can never go on forever.
     */
    private boolean harlanWaiting(AccountSnapshot s, Choices planned, Decision d) {
        long now = System.currentTimeMillis();
        Set<ApTask> blocked = d.getParked().keySet();
        if (now < harlanWaitUntil) {
            // re-checked every loop: a wait ends as soon as what it waits for has changed
            Progress p = s.getProgress();
            if (LoopRules.harlanWaitValid(p.isParticipating() && !p.isIronman(), questPending, harlanWaitTasks, blocked,
                    Planner.harlanBlocks(s, planned, config.pacing(), habits.tuning(), now, t -> 0))) {
                status = "waiting for Captain Harlan (" + HarlanClaim.minutesLeft(now) + " min)";
                return true;
            }
            log.info("Account Starter: the Captain Harlan wait no longer applies; planning again");
            harlanWaitUntil = 0;
        }
        if (questPending || HarlanClaim.ready(now) || !LoopRules.harlanWaitAllowed(blocked, harlanWaits)
                || !Planner.harlanBlocks(s, planned, config.pacing(), habits.tuning(), now, t -> 0)) {
            return false;
        }
        blocked.forEach(t -> harlanWaits.merge(t, 1, Integer::sum));
        harlanWaitTasks = EnumSet.copyOf(blocked);
        harlanWaitUntil = now + HarlanClaim.minutesLeft(now) * 60_000L + 5_000L;
        log.info("Account Starter: only Captain Harlan's cooldown is in the way; waiting {} min", HarlanClaim.minutesLeft(now));
        status = "waiting for Captain Harlan (" + HarlanClaim.minutesLeft(now) + " min)";
        return true;
    }

    private void stop(String reason) {
        if (stopping) return;
        stopping = true;
        status = reason;
        stopReason = reason;
        logPhaseIfChanged();
        log.info("Account Starter: stopping: {}", reason);
        abortCurrent();
        saveState();
        Microbot.stopPlugin(plugin);
    }

    /** Tells a waiting break handler it may go ahead; ignored when none has asked. */
    private void answerBreakRequest() {
        BreakPreparation.Handle prep = breakPrep;
        if (prep != null && prep.isRequested() && !BreakHandlerScript.isLockState()) prep.ready();
    }

    @Override
    public void shutdown() {
        stopping = true;
        if (stopReason == null) stopReason = "stopped";
        super.shutdown();
        abortCurrent();
        BreakHandlerScript.setLockState(false);
        // the antiban settings are global statics: put back what the player had, like irkedMLM
        AntiBan.restore();
        HarlanClaim.clearSaver();
        Kit.clearWallet();
        if (breakPrep != null) {
            breakPrep.close();
            breakPrep = null;
        }
        saveState();
    }

}
