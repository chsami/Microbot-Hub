package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.Builder;
import lombok.Value;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;

public final class PanelModel {
    private static final int MAX_PARKED_ROWS = 3;
    static final long ETA_MIN_MS = 60_000L;
    static final String DONE_TEXT = "All chosen tasks done";
    static final String IDLE_TEXT = "Waiting for the game to load";
    public static final String BREAK = "Break: ";

    private PanelModel() {}

    public enum Status { ACTIVE, AWAY, RECOVERING, IDLE }

    @Value
    public static class XpSample {
        Skill skill;
        int xp;
        long atMs;
    }

    @Value
    @Builder
    public static class Live {
        String activity;
        boolean settled;
        boolean walking;
        String walkingTo;
        boolean finished;
        boolean stopped;
        XpSample sample;
        long nowMs;
        long sessionMs;
        String phase;
        /** Recovery.lastRecovery; "-" or null when nothing is being retried. */
        String recovery;
        /** How the run ended; null while it runs. */
        Completion completion;
        String stopReason;
        /** ConfigCheck notes: what the settings will do that the player may not expect. */
        List<String> notes;
    }

    @Value
    @Builder
    public static class View {
        String time;
        String activity;
        Status status;
        String heroValue;
        String heroTarget;
        String heroLabel;
        String eta;
        String etaLabel;
        double meterPct;
        List<String> parked;
        int moreParked;
        String footer;
        String compact;
        String variant;
        String phase;
        /** "a achieved \u00b7 c claimed of n", null without progress. */
        String counts;
        String next;
        String supplies;
        /** The objective the planner is on: a task, or the kind of step. */
        String objective;
        /** The next chosen task still to do after the current one. */
        String upNext;
        /** Chosen skills with their current level and the highest chosen target: "Attack 12/40 · Magic 5/20". */
        String goals;
        /** "c claimed · o outstanding", null without progress. */
        String rewards;
        String recovery;
        /** "Finished: reason", null while the run goes on. */
        String ending;
        /** ConfigCheck notes, shown as rows; empty when there are none. */
        List<String> notes;
    }

    public static View from(AccountSnapshot s, Choices choices, Decision current, Map<ApTask, String> parked, Live live) {
        ApTask task = current == null ? null : current.getTask();
        Progress p = s == null ? null : s.getProgress();
        Choices c = p == null ? choices : choices.withAlternatives(p);
        int chosen = c.getChosen().size();
        long done = p == null ? 0 : c.getChosen().stream().filter(t -> p.of(t) != TaskState.NOT_DONE).count();

        Map<ApTask, String> allParked = new EnumMap<>(ApTask.class);
        if (current != null && current.getParked() != null) allParked.putAll(current.getParked());
        allParked.putAll(parked);
        allParked.values().removeIf(Planner.MELEE_FIRST::equals);
        List<String> rows = allParked.entrySet().stream()
                .map(e -> name(e.getKey()) + ": " + shortReason(e.getValue())).collect(Collectors.toList());

        Status status = status(current, live, allParked.isEmpty());
        String doing = statusText(live, status, rows);
        List<String> left = !rows.isEmpty() && rows.get(0).equals(doing) ? rows.subList(1, rows.size()) : rows;
        List<String> shown = left.stream().limit(status == Status.RECOVERING ? MAX_PARKED_ROWS : 1).collect(Collectors.toList());
        View.ViewBuilder v = View.builder()
                .time(hoursMinutes(live.getSessionMs()))
                .activity(doing)
                .status(status)
                .parked(Collections.unmodifiableList(shown))
                .moreParked(left.size() - shown.size())
                .variant(variant(c))
                .phase(live.getPhase())
                .counts(counts(c, p))
                .next(next(task, s))
                .supplies(supplies(s))
                .objective(objective(current))
                .upNext(upNext(c, p, task))
                .goals(goals(c, s))
                .rewards(rewards(c, p))
                .recovery(live.getRecovery() == null || "-".equals(live.getRecovery()) ? null : live.getRecovery())
                .ending(ending(live))
                .notes(live.getNotes() == null ? Collections.emptyList() : live.getNotes())
                .footer(footer(task == null ? null : done + " of " + chosen + " tasks", p));
        String head = doing;
        String tail = "";
        if (task != null && s != null) {
            Skill skill = task.skill();
            int level = s.getLevels().getOrDefault(skill, 1);
            int xp = s.getXp().getOrDefault(skill, 0);
            int to = Experience.getXpForLevel(task.target());
            int from = previousTier(task).map(Experience::getXpForLevel).orElse(0);
            XpSample sm = live.getSample();
            String eta = sm == null || sm.getSkill() != skill ? null
                    : eta(to - xp, xp - sm.getXp(), live.getNowMs() - sm.getAtMs());
            tail = eta == null ? "" : " · " + eta;
            v.heroValue(String.valueOf(level))
                    .heroTarget("/" + task.target())
                    .heroLabel(skill(skill) + " level")
                    .eta(eta == null ? "-" : eta)
                    .etaLabel(level >= task.target() ? "target reached" : compact(Math.max(0, to - xp)) + " xp left")
                    .meterPct(to <= from ? 100 : Math.max(0, Math.min(100, (xp - from) * 100.0 / (to - from))));
            if (status != Status.RECOVERING) head = skill(skill) + " " + level + "/" + task.target();
        } else if (p != null) {
            v.heroValue(String.valueOf(done))
                    .heroTarget("/" + chosen)
                    .heroLabel("tasks done")
                    .meterPct(chosen == 0 ? 100 : done * 100.0 / chosen);
        }
        if (status != Status.RECOVERING && !allParked.isEmpty()) tail += " · " + allParked.size() + " parked";
        return v.compact(head + tail).build();
    }

    static String variant(Choices c) {
        String v = c.getChosen().stream().map(ApTask::path).distinct()
                .sorted(Comparator.comparing((ApPath x) -> x == ApPath.GATHERER).thenComparing(Comparator.naturalOrder()))
                .map(x -> x.name().charAt(0) + x.name().substring(1).toLowerCase(Locale.ENGLISH))
                .collect(Collectors.joining(" + "));
        return v.isEmpty() ? null : v;
    }

    static String counts(Choices c, Progress p) {
        if (p == null || c.getChosen().isEmpty()) return null;
        long achieved = c.getChosen().stream().filter(t -> p.of(t) != TaskState.NOT_DONE).count();
        long claimed = c.getChosen().stream().filter(t -> p.of(t) == TaskState.CLAIMED).count();
        return achieved + " achieved \u00b7 " + claimed + " claimed of " + c.getChosen().size();
    }

    static String objective(Decision d) {
        if (d == null) return null;
        if (d.getTask() != null) return name(d.getTask());
        switch (d.getKind()) {
            case CLAIM_AT_JON: return "Claim at Jon";
            case STARTER_KIT: return "Starter kit";
            case USE_LAMP: return "Use a lamp";
            case REDEEM_VOUCHER: return "Redeem the voucher";
            case DO_QUEST: return "Mudfoot's Big Adventure";
            default: return null;
        }
    }

    static String upNext(Choices c, Progress p, ApTask current) {
        if (p == null) return null;
        return c.getChosen().stream().filter(t -> t != current && p.of(t) == TaskState.NOT_DONE).findFirst()
                .map(PanelModel::name).orElse(null);
    }

    static String goals(Choices c, AccountSnapshot s) {
        if (s == null) return null;
        Map<Skill, Integer> top = new EnumMap<>(Skill.class);
        c.getChosen().stream().filter(t -> t.kind() == ApTask.Kind.LEVEL).forEach(t -> top.merge(t.skill(), t.target(), Math::max));
        if (top.isEmpty()) return null;
        return top.entrySet().stream()
                .map(e -> skill(e.getKey()) + " " + s.getLevels().getOrDefault(e.getKey(), 1) + "/" + e.getValue())
                .collect(Collectors.joining(" · "));
    }

    static String rewards(Choices c, Progress p) {
        if (p == null || c.getChosen().isEmpty()) return null;
        long claimed = c.getChosen().stream().filter(t -> p.of(t) == TaskState.CLAIMED).count();
        return claimed + " claimed · " + (c.getChosen().size() - claimed) + " outstanding";
    }

    static String ending(Live live) {
        if (live.getCompletion() == null) return null;
        String why = live.getStopReason();
        return live.getCompletion().label() + (why == null || why.isEmpty() ? "" : ": " + why);
    }

    static String next(ApTask task, AccountSnapshot s) {
        if (task != null) return name(task) + " -> reward at Jon";
        Progress p = s == null ? null : s.getProgress();
        // the Planner's rule: the voucher is only still to redeem while it is held (or the bank is unchecked)
        if (p == null || !ObjectiveState.voucherPending(p) || (s.owned(ApTask.VOUCHER_ID) <= 0 && s.isBankKnown())) return null;
        return Arrays.stream(VoucherReward.values()).filter(v -> !p.getVoucherClaimed().contains(v)).findFirst()
                .map(v -> "voucher: " + v.npcName()).orElse(null);
    }

    /** Food eaten, arrows and strike casts the carried runes pay for (a worn staff stands in for its rune). */
    static String supplies(AccountSnapshot s) {
        if (s == null) return null;
        List<String> out = new ArrayList<>();
        int food = Needs.edible(s);
        if (food > 0) out.add("food " + food);
        int arrows = s.carried(GearPlan.BRONZE_ARROWS) + s.carried(GearPlan.IRON_ARROWS) + s.carried(GearPlan.TRAINING_ARROWS);
        if (arrows > 0) out.add("arrows " + arrows);
        int casts = Integer.MAX_VALUE;
        for (Map.Entry<Integer, Integer> e : GearPlan.cost(GearPlan.magic(s.getLevels().getOrDefault(Skill.MAGIC, 1),
                GearPlan.ownedMap(s), 0).getSpell()).entrySet()) {
            int staff = GearPlan.staffFor(e.getKey());
            if (staff != 0 && s.getEquipment().containsKey(staff)) continue;
            casts = Math.min(casts, s.carried(e.getKey()) / e.getValue());
        }
        if (casts > 0 && casts != Integer.MAX_VALUE) out.add("casts " + casts);
        return out.isEmpty() ? null : String.join(" \u00b7 ", out);
    }

    static Status status(Decision current, Live live, boolean nothingParked) {
        if (live.isStopped() && !live.isFinished()) return Status.RECOVERING;
        if (live.isFinished()) return Status.ACTIVE;
        if (onBreak(live)) return Status.AWAY;
        if (!live.isSettled()) return Status.IDLE;
        if (current == null && !nothingParked) return Status.RECOVERING;
        if (current != null && current.getKind() == Decision.Kind.STOP) return Status.RECOVERING;
        if (live.isWalking()) return Status.AWAY;
        if (current == null) return Status.IDLE;
        switch (current.getKind()) {
            case DO_TASK:
                String a = live.getActivity() == null ? "" : live.getActivity().toLowerCase(Locale.ENGLISH);
                return a.contains("grand exchange") || a.contains("bank") ? Status.AWAY : Status.ACTIVE;
            case DO_QUEST:
                return Status.ACTIVE;
            case CLAIM_AT_JON:
            case STARTER_KIT:
            case USE_LAMP:
            case REDEEM_VOUCHER:
                return Status.AWAY;
            default:
                return Status.IDLE;
        }
    }

    static String shortReason(String reason) {
        if (reason == null) return "";
        return reason.replaceFirst("^need (\\d+) coins for (?:an? )?(.+)$", "$1 gp for $2");
    }

    static String statusText(Live live, Status status, List<String> parkedRows) {
        String activity = live.getActivity() == null || live.getActivity().isEmpty() ? "-" : live.getActivity();
        if (live.isFinished()) return DONE_TEXT;
        if (live.isStopped() || onBreak(live)) return activity;
        if (!live.isSettled()) return IDLE_TEXT;
        if (status == Status.RECOVERING && !parkedRows.isEmpty()) return parkedRows.get(0);
        if (live.isWalking()) return live.getWalkingTo() == null ? "Walking" : "Walking to " + live.getWalkingTo();
        return activity;
    }

    private static boolean onBreak(Live live) {
        return !live.isStopped() && live.getActivity() != null && live.getActivity().startsWith(BREAK);
    }

    public static String eta(long xpLeft, long gained, long elapsedMs) {
        if (xpLeft <= 0 || gained < 1 || elapsedMs < ETA_MIN_MS) return null;
        long minutes = Math.max(1, (long) Math.ceil(xpLeft * (double) elapsedMs / gained / 60_000.0));
        if (minutes > 9 * 60) return "~9h+";
        return minutes < 60 ? "~" + minutes + "m" : "~" + (minutes / 60) + "h " + (minutes % 60) + "m";
    }

    static Optional<Integer> previousTier(ApTask task) {
        return ApTask.of(task.skill()).stream().map(ApTask::target).filter(t -> t < task.target()).max(Integer::compare);
    }

    static String footer(String tasks, Progress p) {
        long waiting = p == null ? 0 : p.getTasks().values().stream().filter(x -> x == TaskState.DONE_UNCLAIMED).count();
        String rewards = waiting == 0 ? null : waiting + (waiting == 1 ? " reward" : " rewards") + " for Jon";
        if (tasks == null) return rewards;
        return rewards == null ? tasks : tasks + " · " + rewards;
    }

    public static String compact(long n) {
        if (n < 10_000) return String.format(Locale.ENGLISH, "%,d", n);
        if (n < 1_000_000) return String.format(Locale.ENGLISH, "%.1fK", n / 1_000.0);
        return String.format(Locale.ENGLISH, "%.2fM", n / 1_000_000.0);
    }

    public static String hoursMinutes(long ms) {
        long m = Math.max(0, ms) / 60_000;
        return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
    }

    public static String name(ApTask t) {
        return skill(t.skill()) + " " + t.target();
    }

    private static String skill(Skill s) {
        return s.getName();
    }
}
