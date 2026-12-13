package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.Value;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;

/** What must hold when the bank closes. Pure: built from the needs, the gear picks, the extras and what to keep. */
@Value
public class Loadout {
    /** Never banked: the lamps and the starter kit. (Combat path voucher is banked until redeemed.) */
    public static final Set<Integer> NEVER_DEPOSIT = new HashSet<>(Set.of(ApTask.LAMP_ID, ApTask.QUEST_LAMP_ID));

    static {
        NEVER_DEPOSIT.addAll(ApTask.STARTER_KIT_IDS);
    }

    List<Need> needs;
    /** GearPlan's picks to wear. */
    List<Integer> picks;
    List<Integer> extras;
    /** Canonical ids the deposit leaves alone. */
    Set<Integer> wanted;
    /** Worn items taken off for this skill (metal lowers ranged and magic accuracy). */
    Set<Integer> takeOff;
    boolean burying;

    public static Loadout forTask(ApTask task, AccountSnapshot s, Choices c, List<Need> needs, List<Integer> extras, Set<Integer> keep) {
        List<Integer> picks = LoopRules.gearPicks(task, s, c);
        boolean burying = c.isBury() && XpGuard.allowed(Action.BURY, c.getProtectedSkills());
        Set<Integer> wanted = new HashSet<>(keep);
        wanted.addAll(extras);
        wanted.addAll(NEVER_DEPOSIT);
        wanted.addAll(picks);
        if (burying) wanted.addAll(LootRules.BONES);
        needs.forEach(n -> wanted.addAll(n.getAnyOf()));
        return new Loadout(new ArrayList<>(needs), picks, new ArrayList<>(extras), wanted, GearPlan.takeOff(task.skill()), burying);
    }

    /** Ids are canonical, so a noted item matches by its unnoted id. */
    public static boolean deposits(int id, boolean noted, Set<Integer> keep, boolean burying) {
        if (NEVER_DEPOSIT.contains(id)) return false;
        if (burying && LootRules.BONES.contains(id)) return false;
        return noted || !keep.contains(id);
    }
}
