package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;

public final class Needs {
    // anchovies (319) left out: they heal 1
    public static final Set<Integer> FOOD = Set.of(333, 329, 315, 379, 2309, 325, 347);

    static final int MIN_ARROWS = 25;

    private Needs() {}

    public static int arrows(AccountSnapshot snap, int target) {
        return GearPlan.arrowsNeeded(GearPlan.xpHave(snap, Skill.RANGED), GearPlan.xpNeeded(snap, Skill.RANGED, target),
                GearPlan.ARROW_MISS_PICKUP);
    }

    public static List<Need> forTask(ApTask task, AccountSnapshot snap) {
        List<Need> out = new ArrayList<>();
        Map<Skill, Integer> lv = snap.getLevels();
        switch (task.skill()) {
            case FISHING:
                out.add(new Need("a small fishing net", Set.of(303), 1, FreeSource.FISHING_TUTOR, 303, "small fishing net"));
                break;
            case WOODCUTTING:
                out.add(new Need("an axe", set(GearPlan.ids(GearPlan.AXES, lv.getOrDefault(Skill.WOODCUTTING, 1))), 1,
                        FreeSource.WOODCUTTING_TUTOR, 1351, "bronze axe"));
                break;
            case MINING:
                out.add(new Need("a pickaxe", set(GearPlan.ids(GearPlan.PICKAXES, lv.getOrDefault(Skill.MINING, 1))), 1,
                        FreeSource.MINING_TUTOR, 1265, "bronze pickaxe"));
                break;
            case RANGED: {
                Set<Integer> bows = new HashSet<>(set(GearPlan.ids(GearPlan.SHORTBOWS, lv.getOrDefault(Skill.RANGED, 1))));
                boolean equip = task.kind() == ApTask.Kind.EQUIP;
                // the training bow only fires training arrows
                if (!equip) bows.add(GearPlan.TRAINING_BOW);
                out.add(new Need("a shortbow", bows, 1, harlan(snap), 841, "shortbow"));
                if (equip) {
                    out.add(new Need("iron arrows", Set.of(GearPlan.IRON_ARROWS), 1, null, 0, "iron arrows"));
                    break;
                }
                if (GearPlan.usesTrainingBow(snap)) {
                    // untradeable and not handed out: a few left still fight
                    out.add(new Need("training arrows", Set.of(GearPlan.TRAINING_ARROWS), 10, null, 0,
                            "training arrows", 10, 1));
                } else {
                    int need = arrows(snap, task.target());
                    int start = Math.min(need, Math.max(MIN_ARROWS, snap.owned(882) + snap.owned(884)));
                    out.add(new Need("arrows", Set.of(882, 884), need, arrowSource(snap), 882, "bronze arrows", start, 1));
                }
                break;
            }
            case MAGIC:
                if (task.kind() == ApTask.Kind.AUTOCAST) {
                    waterStrikeRunes(snap, out);
                    break;
                }
                runes(snap, lv.getOrDefault(Skill.MAGIC, 1), task.target(), out);
                break;
            default:
                break;
        }
        if (task.fights()) {
            int small = smallStock(snap.getFoodStock());
            // every combat spot hits 1 at most, so no target starts with food
            int min = snap.isWantsFood() ? small : 0;
            out.add(new Need("food", FOOD, small, FreeSource.CATCH_AND_COOK, 315, "shrimps", min, 0));
        }
        return Collections.unmodifiableList(out);
    }

    public static int smallStock(int foodStock) {
        return (foodStock + 1) / 2;
    }

    public static int bankedFood(AccountSnapshot s) {
        return FOOD.stream().filter(id -> s.getBank().getOrDefault(id, 0) > 0)
                .max(Comparator.comparingInt(id -> s.getBank().get(id))).orElse(0);
    }

    public static int edible(AccountSnapshot s) {
        return FOOD.stream().mapToInt(id -> s.getInventory().getOrDefault(id, 0) - s.getNotedInventory().getOrDefault(id, 0)).sum();
    }

    private static void runes(AccountSnapshot snap, int magic, int target, List<Need> out) {
        int xp = GearPlan.xpNeeded(snap, target);
        GearPlan.Magic m = GearPlan.magic(magic, GearPlan.ownedMap(snap), xp);
        int casts = GearPlan.casts(m.getSpell(), xp); // worst case: every cast splashes, so one trip never runs short
        int worn = m.getStaff();
        GearPlan.cost(m.getSpell()).forEach((rune, per) -> {
            int staff = GearPlan.staffFor(rune);
            if (staff != 0 && staff == worn) return;
            int start = Math.min(per * casts, Math.max(per * GearPlan.MIN_CASTS, snap.owned(rune)));
            out.add(new Need("runes", Set.of(rune), per * casts, runeSource(snap, rune), rune, runeName(rune), start, per));
        });
    }

    private static void waterStrikeRunes(AccountSnapshot snap, List<Need> out) {
        // the staff Kit will wear: only its rune is covered, a second staff owned does not help
        OptionalInt worn = GearPlan.bestStaff(snap);
        if (!worn.isPresent()) {
            // autocast needs any staff wielded; Harlan's pack includes one
            out.add(new Need("a staff", Set.of(GearPlan.STAFF, GearPlan.STAFF_AIR, GearPlan.STAFF_WATER, GearPlan.STAFF_EARTH,
                    GearPlan.STAFF_FIRE), 1, harlan(snap), GearPlan.STAFF, "staff"));
        }
        GearPlan.cost(Rs2CombatSpells.WATER_STRIKE).forEach((rune, per) -> {
            int staff = GearPlan.staffFor(rune);
            if (staff != 0 && worn.isPresent() && worn.getAsInt() == staff) return;
            int qty = per * GearPlan.MIN_CASTS;
            out.add(new Need("runes", Set.of(rune), qty, runeSource(snap, rune), rune, runeName(rune), qty, per));
        });
    }

    private static FreeSource arrowSource(AccountSnapshot snap) {
        if (snap.isHarlanReady()) return FreeSource.HARLAN;
        return snap.isShopsAllowed() && snap.getCoins() > 0 ? FreeSource.LOWE : null;
    }

    /** Harlan only hands out air and mind runes. */
    private static FreeSource runeSource(AccountSnapshot snap, int rune) {
        if ((rune == GearPlan.AIR || rune == GearPlan.MIND) && snap.isHarlanReady()) return FreeSource.HARLAN;
        return snap.isShopsAllowed() && snap.getCoins() >= shopPrice(rune) ? FreeSource.AUBURY : null;
    }

    public static int shopPrice(int itemId) {
        if (itemId == 882) return 1;
        return itemId == GearPlan.MIND ? 3 : 4;
    }

    private static FreeSource harlan(AccountSnapshot snap) {
        return snap.isHarlanReady() ? FreeSource.HARLAN : null;
    }

    private static String runeName(int id) {
        switch (id) {
            case GearPlan.AIR: return "air runes";
            case GearPlan.WATER: return "water runes";
            case GearPlan.EARTH: return "earth runes";
            case GearPlan.FIRE: return "fire runes";
            default: return "mind runes";
        }
    }

    private static Set<Integer> set(int[] ids) {
        return Arrays.stream(ids).boxed().collect(Collectors.toSet());
    }
}
