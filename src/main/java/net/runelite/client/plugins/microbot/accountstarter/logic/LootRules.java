package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.Set;
import net.runelite.api.gameval.ItemID;

public final class LootRules {
    public static final Set<Integer> BONES = Set.of(ItemID.BONES, ItemID.BIG_BONES);

    /** F2P runes: air, water, earth, fire, mind, body, chaos, nature, law, cosmic, death. */
    public static final Set<Integer> RUNES = Set.of(556, 555, 557, 554, 558, 559, 562, 561, 563, 564, 560);

    private LootRules() {}

    public static boolean take(int itemId, int quantity, Choices c, boolean ownArrow) {
        if (quantity <= 0) return false;
        if (ownArrow || itemId == ItemID.COINS || RUNES.contains(itemId)) return true;
        return BONES.contains(itemId) && c.isBury() && XpGuard.allowed(Action.BURY, c.getProtectedSkills());
    }
}
