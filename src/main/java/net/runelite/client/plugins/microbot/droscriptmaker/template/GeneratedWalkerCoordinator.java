package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.lang.reflect.Method;
import java.util.Locale;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Clean-room dual-mode travel coordinator bundled into every generated JAR.
 * Automatically delegates long routes to [Dro] Efficient Walker when installed & enabled
 * (submitting once and polling navigation phase cleanly), with transparent Rs2Walker fallback.
 */
public final class GeneratedWalkerCoordinator
{
    private static final Logger log = LoggerFactory.getLogger(GeneratedWalkerCoordinator.class);
    private static final String EFFICIENT_WALKER_CLASS =
            "net.runelite.client.plugins.microbot.droefficientwalker.EfficientWalkerPlugin";

    private final GeneratedScriptTemplate script;
    private final GeneratedConfigTemplate config;

    private volatile Object walkerInstance;
    private volatile Method walkToMethod;
    private volatile Method resolveMethod;
    private volatile Method navPhaseMethod;
    private volatile Method statusMethod;
    private volatile Method cancelMethod;
    private volatile boolean attemptedAutoStart;
    private volatile String activeModeLabel = "Rs2Walker";

    public GeneratedWalkerCoordinator(GeneratedScriptTemplate script, GeneratedConfigTemplate config)
    {
        this.script = script;
        this.config = config;
    }

    public String getWalkerModeLabel()
    {
        return activeModeLabel;
    }

    public boolean walkTo(WorldPoint target, int arrivalRadius)
    {
        if (target == null || !script.isRunning())
        {
            return false;
        }
        int radius = Math.max(1, arrivalRadius);
        WorldPoint cur = Rs2Player.getWorldLocation();
        if (isWithin(cur, target, radius))
        {
            return true;
        }

        // Prefer [Dro] Efficient Walker when enabled and installed
        if (config.useEfficientWalker() && ensureEfficientWalker())
        {
            activeModeLabel = "Efficient Walker";
            boolean ok = walkViaEfficientWalker(target, radius);
            if (ok)
            {
                return true;
            }
            if (!script.isRunning())
            {
                return false;
            }
            log.debug("Efficient Walker did not complete route to {}; falling back to Rs2Walker.", target);
        }

        activeModeLabel = "Rs2Walker";
        Rs2Walker.walkTo(target, radius);
        WorldPoint after = Rs2Player.getWorldLocation();
        return isWithin(after, target, radius + 3);
    }

    public boolean walkToBankAndOpen(String bankLocationName)
    {
        if (Rs2Bank.isOpen())
        {
            return true;
        }
        BankLocation resolved = parseBankLocation(bankLocationName);
        if (resolved == null)
        {
            resolved = Rs2Bank.getNearestBank();
        }
        if (resolved != null && resolved.getWorldPoint() != null)
        {
            WorldPoint bankTile = resolved.getWorldPoint();
            WorldPoint cur = Rs2Player.getWorldLocation();
            if (cur == null || cur.getPlane() != bankTile.getPlane() || cur.distanceTo(bankTile) > 10)
            {
                walkTo(bankTile, 5);
            }
            if (!script.isRunning())
            {
                return false;
            }
            if (Rs2Bank.openBank())
            {
                Global.sleepUntil(Rs2Bank::isOpen, 5000);
                if (Rs2Bank.isOpen())
                {
                    return true;
                }
            }
            return Rs2Bank.walkToBankAndUseBank(resolved);
        }
        return Rs2Bank.walkToBankAndUseBank();
    }

    public void cancelActiveRoute()
    {
        Object w = walkerInstance;
        Method c = cancelMethod;
        if (w != null && c != null)
        {
            try
            {
                c.invoke(w);
            }
            catch (Exception ignored)
            {
            }
        }
    }

    private boolean walkViaEfficientWalker(WorldPoint rawTarget, int radius)
    {
        Object w = walkerInstance;
        Method walk = walkToMethod;
        if (w == null || walk == null)
        {
            return false;
        }
        WorldPoint target = rawTarget;
        if (resolveMethod != null)
        {
            try
            {
                WorldPoint resolved = (WorldPoint) resolveMethod.invoke(w, rawTarget);
                if (resolved != null) target = resolved;
            }
            catch (Exception ignored)
            {
            }
        }

        try
        {
            Object accepted = walk.invoke(w, target);
            if (Boolean.FALSE.equals(accepted))
            {
                return false;
            }
        }
        catch (Exception ex)
        {
            clearHandles();
            return false;
        }

        long lastMoveAt = System.currentTimeMillis();
        WorldPoint lastPos = Rs2Player.getWorldLocation();
        long hardDeadline = System.currentTimeMillis() + 180_000L;

        while (script.isRunning() && System.currentTimeMillis() < hardDeadline)
        {
            if (Microbot.pauseAllScripts.get())
            {
                Global.sleep(300);
                lastMoveAt = System.currentTimeMillis();
                continue;
            }

            WorldPoint here = Rs2Player.getWorldLocation();
            if (isWithin(here, target, radius))
            {
                cancelActiveRoute();
                return true;
            }
            if (here != null && !here.equals(lastPos))
            {
                lastPos = here;
                lastMoveAt = System.currentTimeMillis();
            }

            String phase = readPhase(w);
            if (phase != null)
            {
                if (phase.startsWith("BANK_") || phase.startsWith("PAUSED_"))
                {
                    // Efficient Walker is legitimately withdrawing a transport/teleport; keep waiting cleanly.
                    lastMoveAt = System.currentTimeMillis();
                    Global.sleep(350);
                    continue;
                }
                if ("ARRIVED".equalsIgnoreCase(phase))
                {
                    return isWithin(Rs2Player.getWorldLocation(), target, Math.max(radius, 3));
                }
                if ("BLOCKED".equalsIgnoreCase(phase) || "CANCELLED".equalsIgnoreCase(phase) || "IDLE".equalsIgnoreCase(phase))
                {
                    return isWithin(Rs2Player.getWorldLocation(), target, Math.max(radius, 3));
                }
            }

            // Stall guard (25s without tile progress or bank phase)
            if (System.currentTimeMillis() - lastMoveAt > 25_000L)
            {
                cancelActiveRoute();
                return false;
            }
            Global.sleep(300);
        }
        cancelActiveRoute();
        return false;
    }

    private String readPhase(Object w)
    {
        try
        {
            if (navPhaseMethod != null)
            {
                Object v = navPhaseMethod.invoke(w);
                return v == null ? null : String.valueOf(v);
            }
            if (statusMethod != null)
            {
                Object v = statusMethod.invoke(w);
                return v == null ? null : String.valueOf(v);
            }
        }
        catch (Exception ignored)
        {
        }
        return null;
    }

    private boolean ensureEfficientWalker()
    {
        if (walkerInstance != null && walkToMethod != null)
        {
            return true;
        }
        PluginManager pm = Microbot.getPluginManager();
        if (pm == null)
        {
            return false;
        }
        Plugin ewPlugin = null;
        for (Plugin p : pm.getPlugins())
        {
            if (EFFICIENT_WALKER_CLASS.equals(p.getClass().getName()))
            {
                ewPlugin = p;
                break;
            }
        }
        if (ewPlugin == null)
        {
            return false;
        }
        if (!pm.isPluginEnabled(ewPlugin))
        {
            if (!attemptedAutoStart)
            {
                attemptedAutoStart = true;
                try
                {
                    Microbot.startPlugin(ewPlugin);
                    Global.sleep(400);
                }
                catch (Exception ignored)
                {
                    return false;
                }
            }
            if (!pm.isPluginEnabled(ewPlugin))
            {
                return false;
            }
        }
        try
        {
            Object w = ewPlugin.getClass().getMethod("getWalker").invoke(ewPlugin);
            if (w == null) return false;
            Class<?> cls = w.getClass();
            walkToMethod = cls.getMethod("walkTo", WorldPoint.class);
            statusMethod = cls.getMethod("getStatus");
            cancelMethod = cls.getMethod("cancel");
            try { resolveMethod = cls.getMethod("resolveDestination", WorldPoint.class); } catch (NoSuchMethodException ignored) {}
            try { navPhaseMethod = cls.getMethod("getNavigationPhase"); } catch (NoSuchMethodException ignored) {}
            walkerInstance = w;
            return true;
        }
        catch (Exception ex)
        {
            clearHandles();
            return false;
        }
    }

    private void clearHandles()
    {
        walkerInstance = null;
        walkToMethod = null;
        resolveMethod = null;
        navPhaseMethod = null;
        statusMethod = null;
        cancelMethod = null;
    }

    public static BankLocation parseBankLocation(String raw)
    {
        if (raw == null || raw.trim().isEmpty() || "NEAREST".equalsIgnoreCase(raw.trim()))
        {
            return null;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        try
        {
            return BankLocation.valueOf(norm);
        }
        catch (IllegalArgumentException ignored)
        {
            return null;
        }
    }

    private static boolean isWithin(WorldPoint a, WorldPoint b, int radius)
    {
        return a != null && b != null && a.getPlane() == b.getPlane() && a.distanceTo(b) <= radius;
    }
}
