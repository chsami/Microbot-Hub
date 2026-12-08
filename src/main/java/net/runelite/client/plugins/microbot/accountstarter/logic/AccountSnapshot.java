package net.runelite.client.plugins.microbot.accountstarter.logic;

import lombok.Builder;
import lombok.Value;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

@Value
@Builder(toBuilder = true)
public class AccountSnapshot {
    boolean loggedIn;
    @Builder.Default Map<Skill, Integer> levels = Collections.emptyMap();
    @Builder.Default Map<Skill, Integer> xp = Collections.emptyMap();
    @Builder.Default Map<Integer, Integer> inventory = Collections.emptyMap();
    @Builder.Default Map<Integer, Integer> equipment = Collections.emptyMap();
    @Builder.Default Map<Integer, Integer> bank = Collections.emptyMap();
    /** Null reads as UNKNOWN; the builder's bankKnown(boolean) sets REMEMBERED or UNKNOWN. */
    BankView bankView;
    int freeSlots;
    int coins;
    Progress progress;
    /** Account credit varp (Rs2Player.isMember). Can read 0 right after login: trust it only once settled. */
    boolean members;
    /** Logged in to a members world (the world list, not getWorldType()). */
    boolean membersWorld;
    /** 0 until the Account Summary has loaded it. */
    WorldPoint location;
    boolean starterKitClaimed;
    boolean mudfootToDo;
    /** Mudfoot's Big Adventure progress varbit (VarbitID.MBA). */
    int questStage;
    /** A failed Jon claim is parked for a while: the planner trains instead of going back to him. */
    boolean claimParked;
    /** The quest was parked for a retry this session: it stays due whatever Ranged and Magic tasks are left. */
    boolean questLatched;
    boolean harlanReady;
    boolean shopsAllowed;
    /** The Rejoin Adventure Paths setting: an opted-out account goes to Jon instead of stopping. */
    boolean optInAllowed;
    /** By unnoted id; already counted in inventory, but noted items cannot be eaten, worn or used. */
    @Builder.Default Map<Integer, Integer> notedInventory = Collections.emptyMap();
    @Builder.Default int foodStock = 10;
    boolean foodBlocked;
    boolean wantsFood;
    @Builder.Default Set<Skill> protectedSkills = Collections.emptySet();
    /** Item ids (lamps) that failed this session: the planner stops choosing them until restart. */
    @Builder.Default Set<Integer> setAside = Collections.emptySet();
    /** Voucher rewards whose redemption failed this session: the planner tries the next one. */
    @Builder.Default Set<net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward> voucherSetAside = Collections.emptySet();
    /** Jon gave no members reward this session: members rewards no longer count as pending, so the run can finish. */
    boolean membersBlocked;
    /** The task the game has in focus; the planner keeps it rather than clicking through the panel to change it. */
    net.runelite.client.plugins.microbot.accountstarter.model.ApTask gameFocus;

    public BankView getBankView() {
        return bankView == null ? BankView.UNKNOWN : bankView;
    }

    public boolean isBankKnown() {
        return getBankView() != BankView.UNKNOWN;
    }

    public static class AccountSnapshotBuilder {
        public AccountSnapshotBuilder bankKnown(boolean known) {
            return bankView(known ? BankView.REMEMBERED : BankView.UNKNOWN);
        }
    }

    public int owned(int itemId) {
        return inventory.getOrDefault(itemId, 0) + equipment.getOrDefault(itemId, 0) + bank.getOrDefault(itemId, 0);
    }

    public int carried(int itemId) {
        return inventory.getOrDefault(itemId, 0) - notedInventory.getOrDefault(itemId, 0) + equipment.getOrDefault(itemId, 0);
    }

    public int totalLevel() {
        return levels.values().stream().mapToInt(Integer::intValue).sum();
    }
}
