package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.inventory.InteractOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Clean-room 4-layer humanization & antipattern engine bundled into every generated JAR.
 * Controlled by a single clean dropdown (Natural / Light / AFK Relaxed / Off):
 *  1. Skill-matched native Rs2Antiban + NaturalMouse setup.
 *  2. Recording-calibrated log-normal reaction variance + subtle session mood/fatigue drift.
 *  3. Context-aware off-screen NaturalMouse parking during long multi-tick waits + rare camera framing.
 *  4. Walkable arrival tile jitter, session-rotated InteractOrder drops, and BreakHandler combat locking.
 */
public final class GeneratedHumanizer
{
    private static final Logger log = LoggerFactory.getLogger(GeneratedHumanizer.class);
    private static final InteractOrder[] DROP_ORDERS = {
            InteractOrder.EFFICIENT_ROW,
            InteractOrder.COLUMN,
            InteractOrder.ZIGZAG,
            InteractOrder.EFFICIENT_COLUMN,
            InteractOrder.STANDARD
    };

    private final GeneratedConfigTemplate config;
    private GeneratedBlueprintModels.Rhythm rhythm = new GeneratedBlueprintModels.Rhythm();

    private double sessionSpeedMultiplier = 1.0;
    private InteractOrder sessionDropOrder = InteractOrder.EFFICIENT_ROW;
    private long sessionStartedAtMs;
    private long idleStretchStartedAtMs;
    private boolean parkedThisIdleStretch;
    private long nextCameraNudgeAtMs;
    private boolean antibanActivated;

    public GeneratedHumanizer(GeneratedConfigTemplate config)
    {
        this.config = config;
    }

    public void start(GeneratedBlueprintModels.Blueprint blueprint)
    {
        this.rhythm = (blueprint != null && blueprint.rhythm != null)
                ? blueprint.rhythm
                : new GeneratedBlueprintModels.Rhythm();
        this.sessionStartedAtMs = System.currentTimeMillis();
        // Per-login subtle mood variance (+/- 10%) so sessions never produce identical timing histograms
        this.sessionSpeedMultiplier = 0.90 + ThreadLocalRandom.current().nextDouble() * 0.22;
        this.sessionDropOrder = DROP_ORDERS[ThreadLocalRandom.current().nextInt(DROP_ORDERS.length)];
        this.idleStretchStartedAtMs = 0L;
        this.parkedThisIdleStretch = false;
        this.nextCameraNudgeAtMs = sessionStartedAtMs + ThreadLocalRandom.current().nextLong(140_000L, 320_000L);

        applyNativeAntibanSetup();
    }

    public void shutdown()
    {
        setCombatBreakLock(false);
        if (antibanActivated)
        {
            antibanActivated = false;
            try
            {
                Rs2Antiban.resetAntibanSettings();
                Rs2Antiban.deactivateAntiban();
            }
            catch (Exception ignored)
            {
            }
        }
    }

    public String getStatusLabel()
    {
        GeneratedHumanizationLevel lvl = level();
        if (lvl == GeneratedHumanizationLevel.OFF)
        {
            return "Off";
        }
        return lvl.name().charAt(0) + lvl.name().substring(1).toLowerCase(Locale.ROOT).replace('_', ' ')
                + (parkedThisIdleStretch ? " (AFK)" : " (Active)");
    }

    /** Called before a new active input to reset idle parking latch. */
    public void onActiveInput()
    {
        idleStretchStartedAtMs = 0L;
        parkedThisIdleStretch = false;
        // Keep active cooldowns disabled so steps stay responsive while NaturalMouse handles motion curves
        if (level() != GeneratedHumanizationLevel.OFF)
        {
            Rs2AntibanSettings.actionCooldownChance = 0.0;
            Rs2AntibanSettings.actionCooldownActive = false;
        }
    }

    /** Recording-calibrated human delay between steps with natural Gaussian variance & gentle session fatigue. */
    public void sleepAfterStep(int stepBaseMs, boolean isBankStep)
    {
        GeneratedHumanizationLevel lvl = level();
        if (lvl == GeneratedHumanizationLevel.OFF)
        {
            Global.sleep(Math.max(80, stepBaseMs / 2));
            return;
        }

        int base = isBankStep ? rhythm.meanBankDelayMs : Math.max(stepBaseMs, rhythm.meanReactionMs);
        double std = Math.max(55.0, rhythm.stdReactionMs);

        // Gentle fatigue factor: slowly adds up to +12% over 2 hours
        double hours = Math.min(2.0, Math.max(0.0, (System.currentTimeMillis() - sessionStartedAtMs) / 3_600_000.0));
        double fatigue = 1.0 + hours * 0.06;

        double sample = (base + ThreadLocalRandom.current().nextGaussian() * std)
                * lvl.getDelayScale()
                * sessionSpeedMultiplier
                * fatigue;

        int clamped = (int) Math.round(Math.max(130.0, Math.min(2400.0, sample)));
        Global.sleep(clamped);
    }

    /**
     * Called inside multi-tick wait loops (chopping, mining, Make-All, combat).
     * Smoothly parks the cursor off-screen via NaturalMouse after a realistic linger so the mouse
     * doesn't freeze on a single pixel for 45 seconds.
     */
    public void onIdleWaitTick()
    {
        GeneratedHumanizationLevel lvl = level();
        if (lvl == GeneratedHumanizationLevel.OFF)
        {
            return;
        }
        long now = System.currentTimeMillis();
        if (idleStretchStartedAtMs == 0L)
        {
            idleStretchStartedAtMs = now;
            parkedThisIdleStretch = false;
            return;
        }

        // Linger 750-1900ms after initiating action before moving cursor off-screen
        long lingerMs = 750L + (long) (sessionSpeedMultiplier * 700L);
        if (!parkedThisIdleStretch && (now - idleStretchStartedAtMs) >= lingerMs)
        {
            parkedThisIdleStretch = true;
            double chance = Math.min(0.92, rhythm.offscreenParkChance * lvl.getOffscreenScale());
            if (ThreadLocalRandom.current().nextDouble() < chance)
            {
                try
                {
                    if (Microbot.getNaturalMouse() != null)
                    {
                        Microbot.getNaturalMouse().moveOffScreen();
                    }
                }
                catch (Exception ignored)
                {
                }
            }
        }

        // Occasional subtle camera pitch/yaw framing drift every ~3-5 minutes
        if (now >= nextCameraNudgeAtMs)
        {
            nextCameraNudgeAtMs = now + ThreadLocalRandom.current().nextLong(170_000L, 340_000L);
            if (ThreadLocalRandom.current().nextDouble() < 0.45)
            {
                try
                {
                    int curYaw = Rs2Camera.getYaw();
                    int delta = ThreadLocalRandom.current().nextInt(-85, 86);
                    int targetPitch = Math.max(180, Math.min(380,
                            rhythm.preferredCameraPitch + ThreadLocalRandom.current().nextInt(-30, 31)));
                    Rs2Camera.setAngle((curYaw + delta) & 2047, targetPitch);
                }
                catch (Exception ignored)
                {
                }
            }
        }
    }

    /**
     * Randomizes a walk destination within a walkable radius (verified against collision flags)
     * so the player doesn't land on the exact same pixel/tile every trip.
     */
    public WorldPoint jitterWalkableTile(WorldPoint target)
    {
        if (target == null)
        {
            return null;
        }
        int radius = Math.min(level().getTileJitterRadius(), Math.max(0, rhythm.tileJitterRadius));
        if (radius <= 0)
        {
            return target;
        }

        for (int attempt = 0; attempt < 6; attempt++)
        {
            int dx = ThreadLocalRandom.current().nextInt(-radius, radius + 1);
            int dy = ThreadLocalRandom.current().nextInt(-radius, radius + 1);
            if (dx == 0 && dy == 0) continue;
            WorldPoint candidate = new WorldPoint(target.getX() + dx, target.getY() + dy, target.getPlane());
            if (isWalkableOrOutOfScene(candidate))
            {
                return candidate;
            }
        }
        return target;
    }

    public InteractOrder sessionInteractOrder()
    {
        if (level() == GeneratedHumanizationLevel.OFF || !rhythm.randomizeDropOrder)
        {
            return InteractOrder.STANDARD;
        }
        return sessionDropOrder;
    }

    public void setCombatBreakLock(boolean lock)
    {
        if (!rhythm.coordinateBreakHandler)
        {
            return;
        }
        try
        {
            BreakHandlerScript.setLockState(lock);
        }
        catch (Throwable ignored)
        {
        }
    }

    public void waitIfMicrobotBreakActive(GeneratedScriptTemplate script)
    {
        setCombatBreakLock(false);
        try
        {
            while (script.isRunning() && BreakHandlerScript.isBreakActive())
            {
                Global.sleep(600);
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    private void applyNativeAntibanSetup()
    {
        GeneratedHumanizationLevel lvl = level();
        if (lvl == GeneratedHumanizationLevel.OFF)
        {
            return;
        }
        try
        {
            Rs2Antiban.activateAntiban();
            Rs2Antiban.resetAntibanSettings();
            applySkillTemplate(rhythm.primarySkill);
            Rs2AntibanSettings.antibanEnabled = true;
            Rs2AntibanSettings.naturalMouse = true;
            Rs2AntibanSettings.behavioralVariability = true;
            Rs2AntibanSettings.nonLinearIntervals = true;
            Rs2AntibanSettings.contextualVariability = true;
            Rs2AntibanSettings.simulateAttentionSpan = true;
            Rs2AntibanSettings.moveMouseOffScreen = (lvl != GeneratedHumanizationLevel.LIGHT);
            Rs2AntibanSettings.actionCooldownChance = 0.0;
            Rs2AntibanSettings.actionCooldownActive = false;
            antibanActivated = true;
        }
        catch (Throwable ex)
        {
            log.debug("Could not apply native Rs2Antiban template: {}", ex.getMessage());
        }
    }

    private static void applySkillTemplate(String skill)
    {
        if (skill == null || skill.isEmpty() || Rs2Antiban.antibanSetupTemplates == null)
        {
            if (Rs2Antiban.antibanSetupTemplates != null)
            {
                Rs2Antiban.antibanSetupTemplates.applyGeneralBasicSetup();
            }
            return;
        }
        switch (skill.trim().toUpperCase(Locale.ROOT))
        {
            case "WOODCUTTING": Rs2Antiban.antibanSetupTemplates.applyWoodcuttingSetup(); break;
            case "MINING": Rs2Antiban.antibanSetupTemplates.applyMiningSetup(); break;
            case "FISHING": Rs2Antiban.antibanSetupTemplates.applyFishingSetup(); break;
            case "COOKING": Rs2Antiban.antibanSetupTemplates.applyCookingSetup(); break;
            case "FIREMAKING": Rs2Antiban.antibanSetupTemplates.applyFiremakingSetup(); break;
            case "HERBLORE": Rs2Antiban.antibanSetupTemplates.applyHerbloreSetup(); break;
            case "CRAFTING": Rs2Antiban.antibanSetupTemplates.applyCraftingSetup(); break;
            case "FLETCHING": Rs2Antiban.antibanSetupTemplates.applyFletchingSetup(); break;
            case "SMITHING": Rs2Antiban.antibanSetupTemplates.applySmithingSetup(); break;
            case "THIEVING": Rs2Antiban.antibanSetupTemplates.applyThievingSetup(); break;
            case "AGILITY": Rs2Antiban.antibanSetupTemplates.applyAgilitySetup(); break;
            case "RUNECRAFT": Rs2Antiban.antibanSetupTemplates.applyRunecraftingSetup(); break;
            case "HUNTER": Rs2Antiban.antibanSetupTemplates.applyHunterSetup(); break;
            case "FARMING": Rs2Antiban.antibanSetupTemplates.applyFarmingSetup(); break;
            case "CONSTRUCTION": Rs2Antiban.antibanSetupTemplates.applyConstructionSetup(); break;
            case "SLAYER": Rs2Antiban.antibanSetupTemplates.applySlayerSetup(); break;
            case "ATTACK":
            case "STRENGTH":
            case "DEFENCE":
            case "RANGED":
            case "MAGIC":
            case "HITPOINTS":
                Rs2Antiban.antibanSetupTemplates.applyCombatSetup();
                break;
            default:
                Rs2Antiban.antibanSetupTemplates.applyGeneralBasicSetup();
                break;
        }
    }

    private static boolean isWalkableOrOutOfScene(WorldPoint pt)
    {
        Client client = Microbot.getClient();
        if (client == null) return true;
        return Boolean.TRUE.equals(Microbot.getClientThread().runOnClientThreadOptional(() ->
        {
            WorldView wv = client.getTopLevelWorldView();
            if (wv == null || wv.getPlane() != pt.getPlane()) return true;
            LocalPoint lp = LocalPoint.fromWorld(wv, pt);
            if (lp == null) return true;
            int sx = lp.getSceneX();
            int sy = lp.getSceneY();
            CollisionData[] maps = wv.getCollisionMaps();
            if (maps == null || pt.getPlane() >= maps.length || maps[pt.getPlane()] == null) return true;
            int[][] flags = maps[pt.getPlane()].getFlags();
            if (sx < 0 || sy < 0 || sx >= flags.length || sy >= flags[sx].length) return true;
            return (flags[sx][sy] & CollisionDataFlag.BLOCK_MOVEMENT_FULL) == 0;
        }).orElse(true));
    }

    private GeneratedHumanizationLevel level()
    {
        if (config == null || config.humanLikeBehavior())
        {
            return GeneratedHumanizationLevel.NATURAL;
        }
        return GeneratedHumanizationLevel.OFF;
    }
}
