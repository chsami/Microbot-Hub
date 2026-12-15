package net.runelite.client.plugins.microbot.herbsweep.data;

import net.runelite.api.gameval.ItemID;

/**
 * Potions made from a finished potion (wiki). Two shapes:
 * <ul>
 *     <li>{@link Shape#PER_DOSE}: any dose works and takes {@code amount} secondaries per dose
 *     (stamina, extended antifire, divines, anti-venom...).</li>
 *     <li>{@link Shape#FOUR_DOSE}: only the 4-dose base, {@code amount} secondaries per potion
 *     (super antifire, anti-venom+). Super combat also needs the other two 4-dose supers.</li>
 * </ul>
 * Listed in the order the sweep runs them.
 */
public enum Upgrade
{
	STAMINA("Stamina potion", 77, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE2ENERGY, ItemID._2DOSE2ENERGY, ItemID._3DOSE2ENERGY, ItemID._4DOSE2ENERGY),
		ItemID._4DOSESTAMINA, ItemID.AMYLASE),
	EXTENDED_STAMINA("Extended stamina", 85, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSESTAMINA, ItemID._2DOSESTAMINA, ItemID._3DOSESTAMINA, ItemID._4DOSESTAMINA),
		ItemID._4DOSE2STAMINA, ItemID.MARLIN_SCALES),
	SUPER_ANTIFIRE("Super antifire", 92, Shape.FOUR_DOSE, 1,
		doses(-1, -1, -1, ItemID._4DOSE1ANTIDRAGON),
		ItemID._4DOSE3ANTIDRAGON, ItemID.CRUSHED_DRAGON_BONES),
	EXTENDED_ANTIFIRE("Extended antifire", 84, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE1ANTIDRAGON, ItemID._2DOSE1ANTIDRAGON, ItemID._3DOSE1ANTIDRAGON, ItemID._4DOSE1ANTIDRAGON),
		ItemID._4DOSE2ANTIDRAGON, ItemID.LAVA_SHARD),
	EXTENDED_SUPER_ANTIFIRE("Extended super antifire", 98, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE3ANTIDRAGON, ItemID._2DOSE3ANTIDRAGON, ItemID._3DOSE3ANTIDRAGON, ItemID._4DOSE3ANTIDRAGON),
		ItemID._4DOSE4ANTIDRAGON, ItemID.LAVA_SHARD),
	ANTI_VENOM("Anti-venom", 87, Shape.PER_DOSE, 5,
		doses(ItemID.ANTIDOTE__1, ItemID.ANTIDOTE__2, ItemID.ANTIDOTE__3, ItemID.ANTIDOTE__4),
		ItemID.ANTIVENOM4, ItemID.SNAKEBOSS_SCALE),
	ANTI_VENOM_PLUS("Anti-venom+", 94, Shape.FOUR_DOSE, 1,
		doses(-1, -1, -1, ItemID.ANTIVENOM4),
		ItemID.ANTIVENOM_4, ItemID.TORSTOL, ItemID.TORSTOLVIAL),
	EXTENDED_ANTI_VENOM_PLUS("Extended anti-venom+", 94, Shape.PER_DOSE, 1,
		doses(ItemID.ANTIVENOM_1, ItemID.ANTIVENOM_2, ItemID.ANTIVENOM_3, ItemID.ANTIVENOM_4),
		ItemID.EXTENDED_ANTIVENOM_4, ItemID.ARAXYTE_VENOM_SACK),
	SUPER_COMBAT("Super combat", 90, Shape.FOUR_DOSE, 1,
		doses(-1, -1, -1, ItemID._4DOSE2ATTACK),
		ItemID._4DOSE2COMBAT, ItemID.TORSTOL, ItemID.TORSTOLVIAL),
	DIVINE_SUPER_ATTACK("Divine super attack", 70, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE2ATTACK, ItemID._2DOSE2ATTACK, ItemID._3DOSE2ATTACK, ItemID._4DOSE2ATTACK),
		ItemID._4DOSEDIVINEATTACK, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_SUPER_STRENGTH("Divine super strength", 70, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE2STRENGTH, ItemID._2DOSE2STRENGTH, ItemID._3DOSE2STRENGTH, ItemID._4DOSE2STRENGTH),
		ItemID._4DOSEDIVINESTRENGTH, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_SUPER_DEFENCE("Divine super defence", 70, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE2DEFENSE, ItemID._2DOSE2DEFENSE, ItemID._3DOSE2DEFENSE, ItemID._4DOSE2DEFENSE),
		ItemID._4DOSEDIVINEDEFENCE, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_RANGING("Divine ranging", 74, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSERANGERSPOTION, ItemID._2DOSERANGERSPOTION, ItemID._3DOSERANGERSPOTION, ItemID._4DOSERANGERSPOTION),
		ItemID._4DOSEDIVINERANGE, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_MAGIC("Divine magic", 78, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE1MAGIC, ItemID._2DOSE1MAGIC, ItemID._3DOSE1MAGIC, ItemID._4DOSE1MAGIC),
		ItemID._4DOSEDIVINEMAGIC, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_BASTION("Divine bastion", 86, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSEBASTION, ItemID._2DOSEBASTION, ItemID._3DOSEBASTION, ItemID._4DOSEBASTION),
		ItemID._4DOSEDIVINEBASTION, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_BATTLEMAGE("Divine battlemage", 86, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSEBATTLEMAGE, ItemID._2DOSEBATTLEMAGE, ItemID._3DOSEBATTLEMAGE, ItemID._4DOSEBATTLEMAGE),
		ItemID._4DOSEDIVINEBATTLEMAGE, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED),
	DIVINE_SUPER_COMBAT("Divine super combat", 97, Shape.PER_DOSE, 1,
		doses(ItemID._1DOSE2COMBAT, ItemID._2DOSE2COMBAT, ItemID._3DOSE2COMBAT, ItemID._4DOSE2COMBAT),
		ItemID._4DOSEDIVINECOMBAT, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED);

	public enum Shape
	{
		PER_DOSE,
		FOUR_DOSE
	}

	/** Super combat's other two bases (super attack(4) is its {@code baseByDose[3]}). */
	public static final int[] SUPER_COMBAT_EXTRA_BASES = {ItemID._4DOSE2STRENGTH, ItemID._4DOSE2DEFENSE};

	public final String displayName;
	public final int level;
	public final Shape shape;
	/** Secondaries per dose (PER_DOSE) or per potion (FOUR_DOSE). */
	public final int amount;
	/** Base potion by dose: index 0 = (1) ... index 3 = (4); -1 where the dose can't be used. */
	public final int[] baseByDose;
	public final int iconId;
	/** Accepted secondaries, preferred first. */
	public final int[] secondaryIds;

	Upgrade(String displayName, int level, Shape shape, int amount, int[] baseByDose, int iconId, int... secondaryIds)
	{
		this.displayName = displayName;
		this.level = level;
		this.shape = shape;
		this.amount = amount;
		this.baseByDose = baseByDose;
		this.iconId = iconId;
		this.secondaryIds = secondaryIds;
	}

	private static int[] doses(int one, int two, int three, int four)
	{
		return new int[]{one, two, three, four};
	}
}
