package net.runelite.client.plugins.microbot.accountstarter.run;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.RuneLite;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.util.Text;

/**
 * Temporary live-test recorder: one JSONL file per session under .runelite/accountstarter/live, written on one
 * background thread. Static on purpose so the script and the plugin's hand-registered handlers need one call each;
 * every entry point is a no-op while the toggle is off and none may throw into the game.
 */
@Slf4j
public final class LiveRecorder {
    private static final Gson GSON = new Gson();
    private static final int KEEP_FILES = 30;
    // shortcut: a session file stops growing at this size, raise it if a long session needs more
    private static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final int SAMPLE_EVERY = 10;

    private static volatile ExecutorService io;
    private static volatile Path file;
    private static final AtomicLong bytes = new AtomicLong();
    private static final long FAILURE_LOG_GAP_MS = 60_000;
    private static volatile int tick;
    private static volatile String accountLabel;
    private static volatile String lastDecision;
    private static volatile String lastStatus;
    private static volatile String lastClickTarget = "";
    private static volatile boolean failureLogged;
    private static volatile long lastFailureAt;
    // written by the client thread, cleared from sync()/startUp
    private static final Map<Skill, Integer> xp = new ConcurrentHashMap<>();
    private static final Map<String, Map<Integer, Integer>> containers = new ConcurrentHashMap<>();
    private static final DialogueWatch dialogue = new DialogueWatch();

    private LiveRecorder() {
    }

    public static boolean on() {
        return io != null;
    }

    /**
     * Opens or closes the session file to match the toggle; cheap when nothing changes. Runs on the client thread, so it
     * never blocks: the folder setup is the IO thread's first job, and closing does not wait for the writes.
     */
    public static synchronized void sync(boolean wanted, String version, Supplier<Map<String, Object>> config) {
        if (wanted == on()) return;
        if (!wanted) {
            close();
            return;
        }
        Path dir = RuneLite.RUNELITE_DIR.toPath().resolve("accountstarter").resolve("live");
        file = dir.resolve(fileName(System.currentTimeMillis()));
        bytes.set(0);
        tick = 0;
        lastDecision = lastStatus = null;
        lastClickTarget = "";
        failureLogged = false;
        lastFailureAt = 0;
        xp.clear();
        containers.clear();
        dialogue.reset();
        ExecutorService e = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "accountstarter-live-recorder");
            t.setDaemon(true);
            return t;
        });
        io = e;
        e.execute(() -> {
            try {
                Files.createDirectories(dir);
                prune(dir);
            } catch (IOException | RuntimeException ex) {
                failed(ex);
            }
        });
        emit("session", "phase", "open", "version", version, "config", config.get());
        if (accountLabel != null) emit("session", "phase", "account", "account", accountLabel);
        log.info("[AS-REC] recording live test data to {}", file);
    }

    /** Stops recording without waiting; queued lines still get written by the IO thread. */
    public static synchronized void close() {
        detach();
    }

    /** For the plugin's shutDown: closes, then gives the queued lines a moment to reach the file. */
    public static void closeAndWait() {
        ExecutorService e = detach();
        if (e == null) return;
        try {
            e.awaitTermination(1, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static synchronized ExecutorService detach() {
        ExecutorService e = io;
        if (e == null) return null;
        emit("session", "phase", "close");
        io = null;
        e.shutdown();
        accountLabel = null;
        dialogue.reset();
        log.info("[AS-REC] live recording closed");
        return e;
    }

    static String fileName(long millis) {
        return new SimpleDateFormat("yyyyMMdd-HHmmssSSS").format(new Date(millis)) + ".jsonl";
    }

    // ---- script hooks (script thread) ----

    public static void account(String label) {
        accountLabel = label;
        if (on()) emit("session", "phase", "account", "account", label);
    }

    public static void decision(String kind, String task, String reason) {
        if (!on()) return;
        String key = kind + "|" + task + "|" + reason;
        if (key.equals(lastDecision)) return;
        lastDecision = key;
        emit("decision", "decision", kind, "task", task, "reason", reason);
        log.info("[AS-PLAN] {} {} ({})", kind, task, reason);
    }

    public static void activity(String describe) {
        if (!on()) return;
        emit("activity", "describe", describe);
        log.info("[AS-ACT] {}", describe);
    }

    /** A structured {@link Events} event, same fields as its log line. */
    public static void event(String event, Map<String, String> fields) {
        if (!on()) return;
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("event", event);
        // the record's own t, tick and kind must not be overwritten by an event field of the same name
        fields.forEach((k, v) -> f.put(k.equals("t") || k.equals("tick") || k.equals("kind") ? "f_" + k : k, v));
        emit("event", f.entrySet().stream().flatMap(e -> Stream.of(e.getKey(), e.getValue())).toArray());
    }

    public static void status(String status) {
        if (!on() || Objects.equals(status, lastStatus)) return;
        lastStatus = status;
        emit("status", "status", status);
    }

    // ---- event handlers (client thread; only cheap event fields, never throw) ----

    public static void onClick(MenuOptionClicked e) {
        if (!on()) return;
        try {
            String action = e.getMenuAction() == null ? null : e.getMenuAction().name();
            String target = clickTarget(action, e.getMenuTarget() == null ? "" : Text.removeTags(e.getMenuTarget()));
            String option = e.getMenuOption() == null ? "" : Text.removeTags(e.getMenuOption());
            lastClickTarget = target;
            emit("click", "option", option, "target", target, "id", e.getId(),
                    "action", action, "param0", e.getParam0(), "param1", e.getParam1());
            log.info("[AS-{}] {} {}", tagFor(target), option, target);
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    public static void onChat(ChatMessage e) {
        if (!on() || !gameChat(e.getType())) return;
        try {
            if (e.getName() != null && !e.getName().isEmpty()) Events.player(Text.removeTags(e.getName()));
            emit("chat", "type", e.getType().name(), "text", Text.removeTags(e.getMessage()));
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    /** Game text only: other players' public, private and clan chat stays off disk. */
    static boolean gameChat(net.runelite.api.ChatMessageType t) {
        switch (t) {
            case GAMEMESSAGE: case SPAM: case ENGINE: case MESBOX: case DIALOG: case CONSOLE: case ITEM_EXAMINE: case NPC_EXAMINE: case OBJECT_EXAMINE:
                return true;
            default:
                return false;
        }
    }

    public static void onVarbit(VarbitChanged e) {
        if (!on()) return;
        try {
            if (e.getVarbitId() > 0 && tracked(e.getVarbitId())) {
                emit("varbit", "id", e.getVarbitId(), "value", e.getValue());
                if (e.getVarbitId() == VarbitID.MBA || e.getVarbitId() == VarbitID.MBA_LAMPS) {
                    log.info("[AS-QUEST] varbit {} = {}", e.getVarbitId(), e.getValue());
                }
            } else if (e.getVarbitId() == -1 && e.getVarpId() == VarPlayerID.FOLLOWER_NPC) {
                emit("varbit", "varp", "FOLLOWER_NPC", "value", e.getValue() >>> 16);
            } else if (e.getVarbitId() == -1 && e.getVarpId() == VarPlayerID.COM_MODE) {
                emit("varbit", "varp", "COM_MODE", "value", e.getValue());
            }
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    public static void onStat(StatChanged e) {
        if (!on()) return;
        try {
            Integer old = xp.put(e.getSkill(), e.getXp());
            if (old != null && e.getXp() != old) {
                emit("xp", "skill", e.getSkill().name(), "delta", e.getXp() - old, "xp", e.getXp(), "level", e.getLevel());
            }
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    public static void onContainer(ItemContainerChanged e) {
        if (!on()) return;
        try {
            String name = e.getContainerId() == InventoryID.INV ? "inv" : e.getContainerId() == InventoryID.WORN ? "worn" : null;
            if (name == null) return;
            Map<Integer, Integer> now = new HashMap<>();
            for (Item i : e.getItemContainer().getItems()) {
                if (i.getId() > 0) now.merge(i.getId(), i.getQuantity(), Integer::sum);
            }
            Map<Integer, Integer> d = diff(containers.getOrDefault(name, Collections.emptyMap()), now);
            containers.put(name, now);
            if (!d.isEmpty()) emit("container", "container", name, "changes", d);
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    public static void onWidget(WidgetLoaded e) {
        if (!on()) return;
        try {
            emit("widget", "group", e.getGroupId());
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    public static void onTick(GameTick e) {
        if (!on()) return;
        try {
            int n = ++tick;
            Client c = Microbot.getClient();
            Player me = c == null ? null : c.getLocalPlayer();
            // NPCs and game text often say our own name
            if (me != null) Events.player(me.getName());
            if (Rs2Dialogue.isInDialogue()) {
                String question = Events.redact(Rs2Dialogue.getQuestion());
                List<String> options = Rs2Dialogue.getDialogueOptions().stream()
                        .map(w -> Events.redact(Text.removeTags(w.getText()))).collect(Collectors.toList());
                String text = Events.redact(Rs2Dialogue.getDialogueText());
                if (dialogue.changed(question, options, text)) {
                    emit("dialogue", "question", question, "options", options, "text", text);
                    String tag = tagFor(lastClickTarget);
                    if (!"CLICK".equals(tag)) log.info("[AS-{}] dialogue {} {} {}", tag, question, options, text);
                }
            } else {
                dialogue.changed(null, Collections.emptyList(), "");
            }
            if (n % SAMPLE_EVERY == 0) sample();
        } catch (RuntimeException ex) {
            failed(ex);
        }
    }

    private static void sample() {
        Client c = Microbot.getClient();
        Player p = c == null ? null : c.getLocalPlayer();
        if (p == null) return;
        WorldPoint at = p.getWorldLocation();
        if (at == null) return;
        Actor target = p.getInteracting();
        Object[] who = actor(target);
        emit("sample", "x", at.getX(), "y", at.getY(), "plane", at.getPlane(), "hp", c.getBoostedSkillLevel(Skill.HITPOINTS),
                "run", c.getEnergy() / 100, "anim", p.getAnimation(), "interacting", who[0], "interactingId", who[1],
                "interactingName", who[2]);
    }

    // ---- pure helpers (unit tested) ----

    /** {type, npc id, npc name}: a player is only "player", its name is remembered for redaction and never written. */
    static Object[] actor(Actor a) {
        if (a instanceof NPC) return new Object[]{"npc", ((NPC) a).getId(), a.getName()};
        if (a instanceof Player) {
            Events.player(a.getName());
            return new Object[]{"player", null, null};
        }
        return new Object[]{a == null ? null : "other", null, null};
    }

    /** A click on a player (any menu action naming PLAYER) records "&lt;player&gt;", never the name. */
    static String clickTarget(String action, String target) {
        if (action == null || !action.contains("PLAYER")) return target;
        Events.player(target);
        return "<player>";
    }

    /** Free text in a record, nested lists included, goes through {@link Events#redact} before it is serialised. */
    static Object scrub(Object v) {
        if (v instanceof String) return Events.redact((String) v);
        if (v instanceof List) return ((List<?>) v).stream().map(LiveRecorder::scrub).collect(Collectors.toList());
        return v;
    }

    static String line(long t, int tick, String kind, Map<String, Object> fields) {
        JsonObject o = new JsonObject();
        o.addProperty("t", t);
        o.addProperty("tick", tick);
        o.addProperty("kind", kind);
        fields.forEach((k, v) -> o.add(k, GSON.toJsonTree(v)));
        return GSON.toJson(o);
    }

    /** id to quantity change, only for ids whose quantity differs. */
    static Map<Integer, Integer> diff(Map<Integer, Integer> before, Map<Integer, Integer> after) {
        Map<Integer, Integer> out = new LinkedHashMap<>();
        after.forEach((id, q) -> {
            int d = q - before.getOrDefault(id, 0);
            if (d != 0) out.put(id, d);
        });
        before.forEach((id, q) -> {
            if (!after.containsKey(id)) out.put(id, -q);
        });
        return out;
    }

    /** The varbits the plugin cares about: Adventure Path state, Mudfoot's Big Adventure, autocast. */
    static boolean tracked(int id) {
        return in(id, 9324, 9341) || in(id, 10158, 10233) || in(id, 10475, 10519)
                || id == 2634 || id == 6253 // Warrior Attack 5 (done, F2P): not in the consecutive ranges
                || id == VarbitID.MBA || id == VarbitID.MBA_LAMPS
                || id == VarbitID.AUTOCAST_SPELL || id == VarbitID.AUTOCAST_DEFMODE;
    }

    private static boolean in(int id, int lo, int hi) {
        return id >= lo && id <= hi;
    }

    private static String tagFor(String target) {
        String t = target == null ? "" : target.toLowerCase();
        if (t.contains("jon")) return "JON";
        if (t.contains("lamp")) return "LAMP";
        if (t.contains("mudfoot") || t.contains("harlan") || t.contains("outlaw")) return "QUEST";
        return "CLICK";
    }

    /** Reports a dialogue once per change; a closed dialogue resets it so the same text counts again when reopened. */
    static final class DialogueWatch {
        private volatile String last = "";

        void reset() {
            last = "";
        }

        boolean changed(String question, List<String> options, String text) {
            String key = (question == null ? "" : question) + "|" + String.join("/", options) + "|" + (text == null ? "" : text);
            if (key.equals("||")) {
                last = "";
                return false;
            }
            if (key.equals(last)) return false;
            last = key;
            return true;
        }
    }

    // ---- writing ----

    private static void emit(String kind, Object... kv) {
        ExecutorService e = io;
        Path f = file;
        if (e == null || f == null || bytes.get() > MAX_BYTES) return;
        try {
            Map<String, Object> fields = new LinkedHashMap<>();
            for (int i = 0; i + 1 < kv.length; i += 2) fields.put((String) kv[i], scrub(kv[i + 1]));
            String s = line(System.currentTimeMillis(), tick, kind, fields) + "\n";
            bytes.addAndGet(s.getBytes(StandardCharsets.UTF_8).length);
            e.execute(() -> {
                try {
                    Files.write(f, s.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException | RuntimeException ex) {
                    failed(ex);
                }
            });
        } catch (RuntimeException ex) {
            // closed while writing; the file is just short
        }
    }

    private static void failed(Exception ex) {
        long now = System.currentTimeMillis();
        if (failureLogged && now - lastFailureAt < FAILURE_LOG_GAP_MS) return;
        failureLogged = true;
        lastFailureAt = now;
        log.warn("[AS-REC] recording failed (logged at most once a minute): {}", ex.toString());
    }

    private static void prune(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> all = s.filter(p -> p.toString().endsWith(".jsonl")).sorted().collect(Collectors.toCollection(ArrayList::new));
            for (int i = 0; i < all.size() - KEEP_FILES + 1; i++) Files.deleteIfExists(all.get(i));
        }
    }
}
