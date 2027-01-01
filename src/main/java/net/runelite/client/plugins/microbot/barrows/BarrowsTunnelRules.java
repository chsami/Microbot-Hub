package net.runelite.client.plugins.microbot.barrows;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Pure decision helpers for Barrows tunnel combat and Ferox restock.
 * Kept free of client calls so unit tests can lock the rules.
 */
final class BarrowsTunnelRules {

    /** Approximate center of Ferox enclave / pool area (matches prior script check). */
    static final WorldPoint FEROX_CENTER = new WorldPoint(3130, 3631, 0);
    /** Walk target for the Pool of Refreshment (avoids pathing near the CW portal). */
    static final WorldPoint FEROX_POOL_POINT = new WorldPoint(3128, 3637, 0);
    static final int FEROX_ENCLAVE_RADIUS = 40;
    static final int FEROX_REFRESHMENT_POOL_ID = 39651;
    static final long ATTACK_REJECTION_WINDOW_MS = 6000;
    static final long ATTACK_REJECTION_COOLDOWN_MS = 20000;
    static final int PROTECT_FROM_MELEE_LEVEL = 43;

    private BarrowsTunnelRules() {
    }

    static boolean isBarrowsBrotherName(String name) {
        if (name == null) {
            return false;
        }
        return name.contains("Dharok") || name.contains("Guthan") || name.contains("Karil")
                || name.contains("Torag") || name.contains("Verac") || name.contains("Ahrim");
    }

    static boolean isTunnelRpMonsterName(String name) {
        if (name == null || isBarrowsBrotherName(name)) {
            return false;
        }
        return name.equals("Skeleton")
                || name.contains("Bloodworm")
                || name.contains("Crypt rat")
                || name.contains("Crypt spider")
                || name.contains("Giant crypt");
    }

    /**
     * Door-spawn crypt trash that can lock the player in single-way combat.
     * Includes Skeleton — excluding it left the script attacking a hallway target
     * while a door-spawn skeleton held combat priority.
     */
    static boolean isCombatLockAggressorName(String name) {
        return isTunnelRpMonsterName(name);
    }

    /**
     * @param interactingWithCurrentTarget player is already attacking the chosen target
     * @param aggressorPresent a nearby crypt trash NPC has the player as its interacting target
     */
    static boolean shouldRetargetToCombatLock(
            boolean interactingWithCurrentTarget,
            boolean aggressorPresent) {
        return aggressorPresent && !interactingWithCurrentTarget;
    }

    static boolean wantsAnotherTunnelKill(boolean needsMoreRewardPotential, int roomKills, int maxRoomKills) {
        return needsMoreRewardPotential && roomKills < maxRoomKills;
    }

    static boolean shouldProtectFromTunnelMonster(boolean brotherPresent, int prayerLevel) {
        return !brotherPresent && prayerLevel >= PROTECT_FROM_MELEE_LEVEL;
    }

    static boolean canDrinkRestoreForTunnelMonster(String restoreName, int restoreCount, int minRestores) {
        if (restoreName == null) {
            return false;
        }
        boolean lastDose = !restoreName.contains("(") || restoreName.endsWith("(1)");
        return !lastDose || restoreCount > minRestores;
    }

    static <T> T pickRestoreForTunnelMonster(
            List<T> restores,
            Function<T, String> name,
            int restoreCount,
            int minRestores) {
        for (T restore : restores) {
            if (canDrinkRestoreForTunnelMonster(name.apply(restore), restoreCount, minRestores)) {
                return restore;
            }
        }
        return null;
    }

    static boolean shouldPauseWalkForTunnelProtection(
            boolean aggressorPresent,
            boolean protectionOn,
            boolean canTurnOn) {
        return aggressorPresent ? !protectionOn && canTurnOn : protectionOn;
    }

    static boolean hasEatOption(String[] inventoryActions) {
        if (inventoryActions == null) {
            return false;
        }
        for (String action : inventoryActions) {
            if ("Eat".equalsIgnoreCase(action)) {
                return true;
            }
        }
        return false;
    }

    static boolean isChestAlreadyOpen(String[] chestActions) {
        if (chestActions == null) {
            return false;
        }
        boolean hasSearch = false;
        for (String action : chestActions) {
            if ("Open".equalsIgnoreCase(action)) {
                return false;
            }
            if ("Search".equalsIgnoreCase(action)) {
                hasSearch = true;
            }
        }
        return hasSearch;
    }

    static boolean isAttackRejectedMessage(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase();
        return lower.contains("already under attack") || lower.contains("can't reach that");
    }

    static boolean isRejectionForAttack(long attackClickMs, long nowMs) {
        return attackClickMs > 0 && nowMs - attackClickMs <= ATTACK_REJECTION_WINDOW_MS;
    }

    static boolean isAttackRejectionActive(Long rejectedUntilMs, long nowMs) {
        return rejectedUntilMs != null && nowMs < rejectedUntilMs;
    }

    static <T> T pickCombatLockAggressor(
            List<T> aggressors,
            Predicate<T> alreadyFighting,
            Predicate<T> attackRejected,
            Predicate<T> reachable,
            ToIntFunction<T> distance,
            int maxDistance) {
        if (aggressors == null) {
            return null;
        }
        T best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (T aggressor : aggressors) {
            if (aggressor == null || attackRejected.test(aggressor)) {
                continue;
            }
            if (alreadyFighting.test(aggressor)) {
                return aggressor;
            }
            int dist = distance.applyAsInt(aggressor);
            if (dist > maxDistance) {
                continue;
            }
            if (dist < bestDistance && reachable.test(aggressor)) {
                bestDistance = dist;
                best = aggressor;
            }
        }
        return best;
    }

    static boolean shouldReplanChestWalk(WalkerState result) {
        return result == null || result == WalkerState.EXIT || result == WalkerState.UNREACHABLE;
    }

    static boolean isAtFeroxEnclave(WorldPoint loc) {
        if (loc == null) {
            return false;
        }
        return loc.distanceTo(FEROX_CENTER) < FEROX_ENCLAVE_RADIUS;
    }

    static final int MAX_MISSING_LOCATION_WAITS = 5;

    static boolean isOnCryptPlane(WorldPoint loc) {
        return loc != null && loc.getPlane() == 3;
    }

    static boolean isOffCryptPlane(WorldPoint loc) {
        return loc != null && loc.getPlane() != 3;
    }

    static boolean isOutsideTunnelRows(WorldPoint loc) {
        return loc != null && (loc.getY() < 9600 || loc.getY() > 9730);
    }

    /** When true, restock must use {@code BankLocation.FEROX_ENCLAVE} — never nearest-bank. */
    static boolean shouldForceFeroxBank(WorldPoint loc) {
        return isAtFeroxEnclave(loc);
    }
}
