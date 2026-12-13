package net.runelite.client.plugins.microbot.accountstarter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Skill;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.events.GameTick;
import net.runelite.client.RuneLite;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.statemachine.StateMachineScript;
import net.runelite.client.plugins.microbot.statemachine.Transition;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.breakhandler.BreakPreparation;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Completion;
import net.runelite.client.plugins.microbot.accountstarter.logic.ConfigCheck;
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
import net.runelite.client.plugins.microbot.accountstarter.logic.Recovery;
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
import net.runelite.client.plugins.microbot.accountstarter.run.Activity;
import net.runelite.client.plugins.microbot.accountstarter.run.Attackers;
import net.runelite.client.plugins.microbot.accountstarter.run.BreakLock;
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
import net.runelite.client.plugins.microbot.accountstarter.run.Events;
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
    private static final int MAX_LOOP_ERRORS = 20;
    private static final long ERROR_LOG_GAP_MS = 60_000L;
    /** stopPlugin is fire-and-forget on the EDT: ask again this often while the loop still runs. */
    static final long STOP_RETRY_MS = 30_000L;
    private static final int MAX_STOP_RETRY_LOGS = 5;
    /** Stop requests, the first included, before the loop is cancelled here instead of asking again. */
    static final int MAX_STOP_REQUESTS = 10;
    static final String STOP_UNCONFIRMED = "stop not confirmed by the plugin manager";
    /** Shared across runs: a shutdown's late restore must not undo a newer run's "off". */
    private static final RetaliateRestore RETALIATE = new RetaliateRestore();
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
    /** Every recovery budget and park of this account's run; replaced on a new run or account, nowhere else. */
    private volatile Recovery recovery = new Recovery();
    private final Set<String> warnedUnbuilt = new HashSet<>();
    private volatile Activity current;
    private volatile Watchdogs watchdogs;
    @Getter
    private volatile Decision currentDecision;
    @Getter
    private volatile AccountSnapshot lastSnapshot;
    private final Map<ApTask, Integer> harlanWaits = new EnumMap<>(ApTask.class);
    private long harlanWaitUntil;
    private Set<ApTask> harlanWaitTasks = Collections.emptySet();
    private final AtomicReference<String> sessionSpot = new AtomicReference<>();
    @Getter
    private volatile long sessionStartMs;
    private int firstTick;
    private ApTask lastFocused;
    @Getter
    private volatile String status = "";
    /** stopPlugin toggles on the EDT later, so the loop must not plan once this is set. */
    private volatile boolean stopping;
    /** When stop() last asked the plugin manager to stop this plugin; 0 when it has not. */
    private volatile long stopAskedMs;
    private int stopRetries;
    /** The break lock was on before this run (another script's): not ours to release. */
    private volatile boolean lockForeign;
    /** Auto retaliate before this run first turned it off; null while untouched. */
    private volatile Boolean retaliateWasOn;
    private volatile int runGeneration;
    private int loopErrors;
    private BreakPreparation.Handle breakPrep;
    private SessionHistory history;
    /** Task states when this session first read them; the history entry counts against these. */
    private Map<ApTask, TaskState> sessionBaseline;
    @Getter
    private volatile String stopReason;
    /** How the run ended, null while it runs; the panel and the final stop line read it. */
    @Getter
    private volatile Completion completion;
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
    private volatile int tickNow;
    /** Game tick the not-participating varbit was first seen on, or -1. */
    private int stopSeenTick = -1;
    /** Snapshot from when the running step started; the step's expected change is checked against it. */
    private volatile AccountSnapshot stepBefore;
    private Phase lastPhase = Phase.STARTING;
    private volatile String lastObjective = "-";
    private volatile String lastReason = "-";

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
        recovery = new Recovery();
        warnedUnbuilt.clear();
        current = null;
        currentDecision = null;
        lastSnapshot = null;
        sessionStartMs = System.currentTimeMillis();
        firstTick = -1;
        setup = new SessionSetup(new Random());
        lastFocused = null;
        status = "starting";
        waiting = false;
        stopSeenTick = -1;
        stepBefore = null;
        lastPhase = Phase.STARTING;
        lastObjective = lastReason = "-";
        stopping = false;
        stopAskedMs = 0;
        stopRetries = 0;
        retaliateWasOn = null;
        runGeneration = RETALIATE.begin();
        // the last run's restore is still owed and its thread now stands down: this run puts retaliate back instead
        if (RETALIATE.inherit()) retaliateWasOn = true;
        loopErrors = 0;
        lastErrorLogMs = 0;
        settled = false;
        finished = false;
        resetWaits();
        sessionSpot.set(null);
        xpSample = null;
        history = null;
        historyLine = null;
        sessionBaseline = null;
        stopReason = null;
        completion = null;
        watchdogs = new Watchdogs(config, this::abortActivity);
        // a lock already on belongs to another script: releasing it would let a break start in the middle of its work
        lockForeign = BreakLock.begin();
        if (lockForeign) log.info("Account Starter: another script holds the break lock; leaving it alone");
        if (breakPrep != null) breakPrep.close();
        breakPrep = BreakPreparation.register("irked-accountstarter");
        AntiBan.setup();
        ConfigCheck.Result check = configCheck();
        Events.emit("config", "blocked", check.blocked(), "errors", String.join(" | ", check.getErrors()),
                "notes", String.join(" | ", check.getNotes()));
        log.info("Account Starter {} started", AccountStarterPlugin.version);
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::loop, 0, 300, TimeUnit.MILLISECONDS);
        return true;
    }

    public Map<ApTask, String> getParked() {
        return recovery.parked();
    }

    private void loop() {
        try {
            if (stopping) {
                retryStop();
                return;
            }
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
            if (loopErrors >= MAX_LOOP_ERRORS) stop(Completion.FAILED, MAX_LOOP_ERRORS + " loop errors in a row, last: " + e);
        }
    }

    /** What the player set, checked against what the plugin can do; cheap, so the panel asks every frame. */
    public ConfigCheck.Result configCheck() {
        return ConfigCheck.check(choices(), config.preset(), config.questOnly(), config.doMudfoot(), config.lampSkill(),
                config.questLampSkill(), config.buyAtVarrockShops(), config.coinBudget());
    }

    private void tick() {
        if (stopping) return;
        ConfigCheck.Result check = configCheck();
        if (check.blocked()) {
            stop(Completion.BLOCKED, check.getErrors().get(0));
            return;
        }
        if (!Microbot.isLoggedIn()) {
            watchdogs.paused();
            // a scene load or world hop is not a logout: pause, keep the settle, XP baseline and watchdogs
            if (LoopRules.briefOutage(Microbot.getClient().getGameState())) return;
            settled = false;
            firstTick = -1;
            watchdogs.disarm();
            String why = setup.whileLoggedOut();
            if (why != null) stop(Completion.STOPPED, why);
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
        boolean backFromLogout = setup.backFromLogout();
        if (backFromLogout) {
            log.info("Account Starter: back in game; re-planning from the game's state");
            abortActivity();
        }
        int now = Microbot.getClientThread().invoke(() -> {
            return Microbot.getClient().getTickCount();
        });
        tickNow = now;
        if (firstTick < 0) firstTick = now;
        AccountSnapshot s = read();
        // the logout costs the objective nothing: its budgets carry on as they were
        if (backFromLogout) settle(Outcome.cancelled("logged out"), s);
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
            // one hit back gives combat XP that cannot be taken away
            if (Attackers.touchesCombat(protectedNow)) {
                // the player's own setting, put back at shutdown
                if (retaliateWasOn == null) retaliateWasOn = retaliateOn(Microbot.getVarbitPlayerValue(VarPlayerID.OPTION_NODEF));
                if (!Rs2Combat.setAutoRetaliate(false)) {
                    stop(Completion.FAILED, "could not turn auto retaliate off");
                    return;
                }
            }
        } else if (Attackers.touchesCombat(protectedNow) && retaliateOn(Microbot.getVarbitPlayerValue(VarPlayerID.OPTION_NODEF))) {
            // an earlier run's late restore, or the player, turned it back on: they want it on again at the end
            log.info("Account Starter: auto retaliate is on while combat XP is protected; turning it off again");
            retaliateWasOn = true;
            if (!Rs2Combat.setAutoRetaliate(false)) {
                stop(Completion.FAILED, "could not turn auto retaliate off");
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

    public String getRecoveryStatus() {
        return recovery.getLastRecovery();
    }

    public String getPhase() {
        return derivePhase().name();
    }

    private Phase derivePhase() {
        Decision d = currentDecision;
        Activity a = current;
        return Phase.of(stopping, finished, settled, a == null || d == null ? null : d.getKind(),
                a instanceof FoodRunActivity, waiting, recovery.isRecovering());
    }

    /** One line per phase change, never per tick. */
    private synchronized void logPhase(Phase from, Phase to) {
        lastPhase = to;
        Recovery r = recovery;
        String blocker = r.parked().isEmpty() ? (stopReason == null ? "-" : stopReason) : r.parkedText();
        String line = String.format("[AS] %s -> %s objective=%s reason=%s expected=%s observed=%s recovery=%s blocker=%s",
                from, to, lastObjective, lastReason, r.getLastExpected(), r.getLastObserved(), r.getLastRecovery(), blocker);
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
        recovery = new Recovery();
        resetWaits();
        warnedUnbuilt.clear();
        lastSnapshot = null;
        LiveRecorder.account(p.label());
        log.info("Account Starter: account {} loaded{}", p.label(), p.persistent() ? "" : " (session-only personality)");
        return true;
    }

    private void resetWaits() {
        harlanWaits.clear();
        harlanWaitUntil = 0;
        harlanWaitTasks = Collections.emptySet();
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
        if (o.getCause() == Outcome.Cause.WAITING) return;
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
        Recovery r = recovery;
        r.retryParked(System.currentTimeMillis());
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
                if (r.getQuestGaveUpReason() != null && !config.questOnly()) {
                    stop(Completion.BLOCKED, LoopRules.gaveUpFinish(r.getQuestGaveUpReason()) + (r.parked().isEmpty() ? "" : "; parked: " + r.parkedText()));
                    return false;
                }
                logOutIfWanted();
                if (!r.parked().isEmpty()) {
                    stop(Completion.BLOCKED, "finished what could be done; parked: " + r.parkedText() + membersNote() + r.claimNote());
                } else {
                    finished = true;
                    stop(Completion.FINISHED, (config.questOnly() ? d.getReason() : "all chosen Adventure Path tasks done and claimed") + membersNote() + r.claimNote());
                }
                return false;
            case STOP:
                if (varbitStopFaded()) return false;
                if (holdOn(harlanWaiting(s, planned, d) || questWaiting())) return false;
                if (s.getProgress().isParticipating() && !s.getProgress().isIronman() && holdOn(retrySoon())) return false;
                stop(r.parked().isEmpty() ? Completion.STOPPED : Completion.BLOCKED, (r.parked().isEmpty() ? d.getReason() : d.getReason() + "; parked: " + r.parkedText()) + r.claimNote());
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
                stop(Completion.FAILED, "not built yet: " + kind);
            } else {
                r.parkUnbuilt(d.getTask(), "not built yet: " + kind);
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
        r.newAttempt();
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
        return recovery.isMembersBlocked() ? "; members rewards not claimed: check Jon by hand" : "";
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
                if (!config.questOnly() && !recovery.foodBlocked(System.currentTimeMillis()) && MudfootActivity.foodRunWanted(MudfootActivity.stepOrdinal(s.getQuestStage(), state.getMudfootStep()), fighting, Rs2Bank.getBankLiveEpoch() > 0,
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

    /** Recovery decides; this only carries out its verdict. */
    private void settle(Outcome o, AccountSnapshot s) {
        Activity a = current;
        Decision d = currentDecision;
        String objective = objectiveOf(d);
        boolean expectedWait = o.getCause() == Outcome.Cause.WAITING;
        if (!expectedWait) {
            Events.emit("outcome", "kind", o.getKind(), "cause", o.getCause(), "objective", objective, "reason", o.getReason());
        }
        Map<ApTask, String> parkedBefore = expectedWait ? null : new EnumMap<>(ApTask.class);
        if (parkedBefore != null) parkedBefore.putAll(recovery.parked());
        String recoveryBefore = recovery.getLastRecovery();
        Recovery.Source source = a instanceof LampActivity ? Recovery.Source.LAMP
                : a instanceof FoodRunActivity ? Recovery.Source.FOOD_RUN : Recovery.Source.OTHER;
        AccountSnapshot after = s;
        if (o.getCause() == Outcome.Cause.COMPLETED) {
            clearCurrent();
            if (Recovery.checksStep(d, source)) {
                // varbits can land a tick after the dialogue closes: give the expected change a moment before calling it a miss
                AccountSnapshot before = stepBefore;
                Global.sleepUntil(() -> StepCheck.mismatch(d, before, read()) == null, 1800);
            }
            after = read();
        }
        Recovery.Attempt attempt = new Recovery.Attempt(d, source, a instanceof LampActivity ? ((LampActivity) a).getLampId() : 0,
                a instanceof JonActivity && ((JonActivity) a).isMembersStalled(), stepBefore, after, config.questOnly());
        Recovery.Settled v = recovery.settle(attempt, o, System.currentTimeMillis(), random);
        if (!expectedWait) settledEvents(o, d, objective, v, parkedBefore, recoveryBefore);
        switch (v.getVerdict()) {
            case PLAN:
                plan(s);
                return;
            case REPLAN:
                clearCurrent();
                plan(s);
                return;
            case CLEAR:
                clearCurrent();
                return;
            case STOP:
                stop(Completion.forCause(o.getCause()), v.getReason());
                return;
            default:
        }
    }

    private static String objectiveOf(Decision d) {
        return d == null ? "-" : d.getTask() != null ? d.getTask().name() : d.getKind().name();
    }

    /** One line each for what Recovery decided: the verdict, a new park, a finished task, a Jon claim. */
    private void settledEvents(Outcome o, Decision d, String objective, Recovery.Settled v, Map<ApTask, String> parkedBefore,
                               String recoveryBefore) {
        if (v.getVerdict() != Recovery.Verdict.KEEP) {
            Events.emit("verdict", "verdict", v.getVerdict(), "objective", objective, "reason", v.getReason());
        }
        recovery.parked().forEach((t, why) -> {
            if (!why.equals(parkedBefore.get(t))) Events.emit("park", "objective", t.name(), "reason", why);
        });
        String lr = recovery.getLastRecovery();
        if (d != null && d.getKind() == Decision.Kind.CLAIM_AT_JON && "claim parked".equals(lr) && !lr.equals(recoveryBefore)) {
            Events.emit("park", "objective", objective, "reason", o.getReason());
        }
        if (o.getCause() == Outcome.Cause.COMPLETED && d != null && d.getTask() != null) Events.emit("task_done", "task", objective);
        if (d != null && d.getKind() == Decision.Kind.CLAIM_AT_JON && o.getCause() != Outcome.Cause.PROGRESS) {
            String result = o.getCause() != Outcome.Cause.COMPLETED ? o.getCause().name().toLowerCase(java.util.Locale.ENGLISH)
                    : v.getVerdict() == Recovery.Verdict.STOP ? "failed" : recovery.isRecovering() ? "retry" : "ok";
            Events.emit("claim", "result", result);
        }
    }

    private AccountSnapshot read() {
        AccountSnapshot base = reader.read(Rs2Bank.getBankLiveEpoch() > 0);
        AccountSnapshot s = recovery.overlay(base, System.currentTimeMillis(), config.doMudfoot() || config.questOnly()).toBuilder()
                .shopsAllowed(config.buyAtVarrockShops()).optInAllowed(config.allowOptIn()).foodStock(habits.getFoodStock())
                .protectedSkills(choices().getProtectedSkills()).build();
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

    /** Nothing else is left to do: parked work is tried again shortly instead of stopping (Recovery.retrySoon). */
    private boolean retrySoon() {
        boolean waits = recovery.retrySoon(System.currentTimeMillis(), random);
        if (waits) status = "nothing else to do; trying parked tasks again shortly";
        return waits;
    }

    /** The quest was parked a few minutes ago and is still to do: wait for its retry instead of ending the run. */
    private boolean questWaiting() {
        long left = recovery.questWaitMs(System.currentTimeMillis());
        if (left <= 0) return false;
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
            if (LoopRules.harlanWaitValid(p.isParticipating() && !p.isIronman(), recovery.isQuestPending(), harlanWaitTasks, blocked,
                    Planner.harlanBlocks(s, planned, config.pacing(), habits.tuning(), now, t -> 0))) {
                status = "waiting for Captain Harlan (" + HarlanClaim.minutesLeft(now) + " min)";
                return true;
            }
            log.info("Account Starter: the Captain Harlan wait no longer applies; planning again");
            harlanWaitUntil = 0;
        }
        if (recovery.isQuestPending() || HarlanClaim.ready(now) || !LoopRules.harlanWaitAllowed(blocked, harlanWaits)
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

    private void stop(Completion how, String reason) {
        if (stopping) return;
        stopping = true;
        status = reason;
        stopReason = reason;
        completion = how;
        // before the phase line: the summariser ends a session on the first of the two
        Events.emit("stop", "state", how, "reason", reason);
        logPhaseIfChanged();
        log.info("Account Starter: stopping: {}", reason);
        abortCurrent();
        saveState();
        stopAskedMs = System.currentTimeMillis();
        Microbot.stopPlugin(plugin);
    }

    /** The loop still firing after stop() means the plugin manager has not stopped the plugin: ask again. */
    private void retryStop() {
        long asked = stopAskedMs;
        long now = System.currentTimeMillis();
        if (asked == 0 || !stopRetryDue(now, asked)) return;
        if (!mayAskAgain(stopRetries)) {
            // the plugin manager never stopped us: end the loop here rather than ask forever
            stopAskedMs = 0;
            stopReason = stopReason + " (" + STOP_UNCONFIRMED + ")";
            status = stopReason;
            log.warn("Account Starter: {} after {} requests; cancelling the script loop", STOP_UNCONFIRMED, MAX_STOP_REQUESTS);
            Events.emit("stop", "state", completion, "reason", STOP_UNCONFIRMED);
            // the plugin's own cleanup, not just the loop: event handlers, overlay and recorder go too
            plugin.cleanUp();
            return;
        }
        stopAskedMs = now;
        if (++stopRetries <= MAX_STOP_RETRY_LOGS) {
            log.warn("Account Starter: still running {} s after stopping ({}); asking the plugin manager again",
                    (now - asked) / 1000, stopReason);
        }
        Microbot.stopPlugin(plugin);
    }

    static boolean stopRetryDue(long now, long askedMs) {
        return now - askedMs >= STOP_RETRY_MS;
    }

    /** stop() made the first request; {@code retries} more have been made since. */
    static boolean mayAskAgain(int retries) {
        return 1 + retries < MAX_STOP_REQUESTS;
    }

    /** OPTION_NODEF is 0 while auto retaliate is on. */
    static boolean retaliateOn(int optionNodef) {
        return optionNodef == 0;
    }

    /** shutdown() runs on the EDT, and the tab switch and click wait on the game: their own thread does it. */
    private static void restoreRetaliate(int generation, Plugin self) {
        Thread t = new Thread(() -> {
            if (!RETALIATE.claim(generation)) {
                log.info("Account Starter: a newer run started; it puts auto retaliate back instead");
                return;
            }
            // shortcut: RETALIATE is per classloader, so after a jar hot-swap only this plugin-manager check sees the new
            // run, and a run starting after it can still race; upgrade with a client-side owner-token API for retaliate
            if (anotherRunLive(Microbot.getPluginManager().getPlugins(), self,
                    p -> Microbot.getPluginManager().isPluginActive(p) || Microbot.getPluginManager().isPluginEnabled(p))) {
                log.info("Account Starter: another Account Starter is running; it owns auto retaliate now");
                return;
            }
            if (!Microbot.isLoggedIn()) {
                log.warn("Account Starter: logged out, so auto retaliate stays off; turn it back on in the Combat tab");
                return;
            }
            if (Rs2Combat.setAutoRetaliate(true)) {
                log.info("Account Starter: auto retaliate turned back on");
            } else {
                log.warn("Account Starter: could not turn auto retaliate back on; turn it on in the Combat tab");
            }
        }, "irked-accountstarter-retaliate");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Another Account Starter instance, from any classloader, that is on or about to start. Matched by class name,
     * since a hot-swapped jar's class is a different Class object.
     */
    static boolean anotherRunLive(Collection<Plugin> plugins, Plugin self, Predicate<Plugin> live) {
        for (Plugin p : plugins) {
            if (p != self && p.getClass().getSimpleName().equals(AccountStarterPlugin.class.getSimpleName()) && live.test(p)) {
                return true;
            }
        }
        return false;
    }

    /** Tells a waiting break handler it may go ahead; ignored when none has asked. */
    private void answerBreakRequest() {
        BreakPreparation.Handle prep = breakPrep;
        if (prep != null && prep.isRequested() && !BreakHandlerScript.isLockState()) prep.ready();
    }

    @Override
    public void shutdown() {
        if (!stopping && stopReason == null) {
            completion = Completion.CANCELLED;
            Events.emit("stop", "state", Completion.CANCELLED, "reason", "stopped by the player");
        }
        stopping = true;
        if (stopReason == null) stopReason = "stopped";
        super.shutdown();
        abortCurrent();
        // releases only a lock this run took, before returning; a lock another script held at start (lockForeign) stays on
        BreakLock.end();
        Boolean wasOn = retaliateWasOn;
        retaliateWasOn = null;
        if (Boolean.TRUE.equals(wasOn)) {
            RETALIATE.owe();
            restoreRetaliate(runGeneration, plugin);
        }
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

    /**
     * Who puts auto retaliate back after a run turned it off: the shutdown's own thread, unless a newer run has started
     * by then; that run takes the duty over, so a late restore never lands on top of its "off".
     */
    static final class RetaliateRestore {
        private final AtomicInteger runs = new AtomicInteger();
        private final AtomicBoolean owed = new AtomicBoolean();

        /** A new run: its generation. */
        int begin() {
            return runs.incrementAndGet();
        }

        /** True once, when an earlier run's restore was still owed: the calling run now owes it. */
        boolean inherit() {
            return owed.getAndSet(false);
        }

        void owe() {
            owed.set(true);
        }

        /** The restore thread's go-ahead: only while no newer run has started, and only once. */
        boolean claim(int generation) {
            return runs.get() == generation && owed.compareAndSet(true, false);
        }
    }
}
