package net.runelite.client.plugins.microbot.automixology.data;

import net.runelite.api.gameval.ObjectID;
import net.runelite.api.gameval.VarbitID;

/**
 * An order's processing step and the station that does it. An order's modifier varbit holds
 * {@code ordinal() + 1}. The station's potion varbit holds the mix being processed (0 = empty).
 */
public enum Modifier
{
	HOMOGENOUS("Homogenous", "Agitator", ObjectID.MM_LAB_MACHINE_AGITATOR, VarbitID.MM_LAB_AGITATOR_POTION),
	CONCENTRATED("Concentrated", "Retort", ObjectID.MM_LAB_MACHINE_RETORT, VarbitID.MM_LAB_RETORT_POTION),
	CRYSTALISED("Crystalised", "Alembic", ObjectID.MM_LAB_MACHINE_ALEMBIC, VarbitID.MM_LAB_ALEMBIC_POTION);

	private static final Modifier[] VALUES = values();

	private final String displayName;
	private final String stationName;
	private final int stationObjectId;
	private final int stationPotionVarbit;

	Modifier(String displayName, String stationName, int stationObjectId, int stationPotionVarbit)
	{
		this.displayName = displayName;
		this.stationName = stationName;
		this.stationObjectId = stationObjectId;
		this.stationPotionVarbit = stationPotionVarbit;
	}

	public String displayName()
	{
		return displayName;
	}

	public String stationName()
	{
		return stationName;
	}

	public int stationObjectId()
	{
		return stationObjectId;
	}

	public int stationPotionVarbit()
	{
		return stationPotionVarbit;
	}

	/** An order modifier varbit value (1-3) to a modifier; null for 0 or unknown values. */
	public static Modifier fromVarbit(int value)
	{
		int i = value - 1;
		return i >= 0 && i < VALUES.length ? VALUES[i] : null;
	}
}
