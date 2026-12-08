package net.runelite.client.plugins.microbot.accountstarter.run;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.antiban.enums.Activity;
import net.runelite.client.plugins.microbot.util.antiban.enums.ActivityIntensity;

/**
 * Rs2Antiban for the places this plugin only waits (a fight, a gather). Modest on purpose: nothing here sleeps or pauses
 * the script, and the mouse only wanders off in a quiet moment, rarely.
 */
@Slf4j
public final class AntiBan {
    /** A wander off screen at most this often, and then only on a small roll. */
    private static final long ROAM_GAP_MS = 60_000;
    private static final double ROAM_CHANCE = 0.005;

    /** Runtime flags of the panel that are not the player's settings. */
    private static final Set<String> RUNTIME = Set.of("actionCooldownActive", "microBreakActive", "overwriteScriptSettings");

    private static Map<Field, Object> saved;
    private static long lastRoamAt;
    private static Activity applied;
    /** True from setup() (when it applied settings) until restore(); the script thread may still call in after restore. */
    private static volatile boolean active;

    private AntiBan() {}

    /** At script start. The player's own Antiban panel wins when "Overwrite script settings" is on. */
    public static void setup() {
        applied = null;
        active = false;
        lastRoamAt = System.currentTimeMillis();
        if (Rs2AntibanSettings.overwriteScriptSettings) {
            log.info("Account Starter antiban left as you set it (Overwrite script settings is on)");
            return;
        }
        if (saved == null) saved = snapshot();
        Rs2Antiban.resetAntibanSettings();
        Rs2AntibanSettings.usePlayStyle = true;
        Rs2AntibanSettings.naturalMouse = true;
        Rs2AntibanSettings.simulateMistakes = true;
        Rs2AntibanSettings.simulateFatigue = true;
        Rs2AntibanSettings.behavioralVariability = true;
        Rs2AntibanSettings.nonLinearIntervals = true;
        Rs2AntibanSettings.contextualVariability = true;
        // the global off-screen fires on any cooldown (banking, walking); wandering off is idle() only, in a fight or a gather
        Rs2AntibanSettings.moveMouseOffScreen = false;
        Rs2AntibanSettings.moveMouseOffScreenChance = 0.0;
        Rs2AntibanSettings.moveMouseRandomly = true;
        Rs2AntibanSettings.moveMouseRandomlyChance = 0.15;
        Rs2AntibanSettings.actionCooldownChance = 0.15;
        // the plugin has its own break handling; a micro break could stop it mid-fight
        Rs2AntibanSettings.takeMicroBreaks = false;
        active = true;
        log.info("Account Starter antiban configured, actionCooldownChance={}", Rs2AntibanSettings.actionCooldownChance);
    }

    /** At script stop: the global statics go back to what the player had set before {@link #setup()}. */
    public static void restore() {
        active = false;
        applied = null;
        Map<Field, Object> mine = saved;
        saved = null;
        if (mine == null) return; // setup() never touched the panel, so there is nothing of ours to undo
        // force: clears the client's activity and play style even if the player switched Overwrite on since
        Rs2Antiban.resetAntibanSettings(true);
        for (Map.Entry<Field, Object> e : mine.entrySet()) {
            try {
                e.getKey().set(null, e.getValue());
            } catch (IllegalAccessException ex) {
                log.debug("Antiban setting {} not restored: {}", e.getKey().getName(), ex.getMessage());
            }
        }
    }

    /** Every plain setting on the antiban panel (switches, chances, durations), by field. */
    private static Map<Field, Object> snapshot() {
        Map<Field, Object> out = new HashMap<>();
        for (Field f : Rs2AntibanSettings.class.getDeclaredFields()) {
            int m = f.getModifiers();
            boolean plain = f.getType() == boolean.class || f.getType() == int.class || f.getType() == double.class;
            if (!Modifier.isStatic(m) || Modifier.isFinal(m) || !Modifier.isPublic(m) || !plain || RUNTIME.contains(f.getName())) continue;
            try {
                out.put(f, f.get(null));
            } catch (IllegalAccessException e) {
                log.debug("Antiban setting {} not saved: {}", f.getName(), e.getMessage());
            }
        }
        return out;
    }

    /** In a fight that is going on: busy intensity, and now and then the mouse leaves the game for a moment. */
    static void fighting() {
        idle(Activity.GENERAL_COMBAT, ActivityIntensity.MODERATE);
    }

    static void gathering(Skill skill) {
        idle(skill == Skill.FISHING ? Activity.GENERAL_FISHING
                : skill == Skill.WOODCUTTING ? Activity.GENERAL_WOODCUTTING : Activity.GENERAL_MINING, ActivityIntensity.LOW);
    }

    /** After an action went off (a kill, a gather started): the usual chance of a short pause. */
    static void afterAction() {
        // applied == null: no activity yet, and actionCooldown() would latch the play style from the default EXTREME intensity
        if (!active || applied == null || Rs2AntibanSettings.overwriteScriptSettings) return;
        try {
            Rs2Antiban.actionCooldown();
        } catch (IllegalArgumentException e) {
            log.warn("Account Starter antiban cooldown skipped: {}", e.getMessage());
        }
    }

    private static void idle(Activity activity, ActivityIntensity intensity) {
        if (!active || Rs2AntibanSettings.overwriteScriptSettings) return;
        if (applied != activity) {
            applied = activity;
            Rs2Antiban.setActivity(activity);
            Rs2Antiban.setActivityIntensity(intensity);
        }
        long now = System.currentTimeMillis();
        if (roamDue(now, lastRoamAt, Math.random())) {
            lastRoamAt = now;
            Rs2Antiban.moveMouseOffScreen();
        }
    }

    static boolean roamDue(long now, long lastAt, double roll) {
        return now - lastAt >= ROAM_GAP_MS && roll < ROAM_CHANCE;
    }
}
