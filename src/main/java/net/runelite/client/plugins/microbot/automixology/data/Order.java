package net.runelite.client.plugins.microbot.automixology.data;

import java.util.Objects;

/** One of the three potion orders on the board (idx 0-2). Immutable. */
public final class Order
{
	private final int idx;
	private final Mix mix;
	private final Modifier modifier;

	public Order(int idx, Mix mix, Modifier modifier)
	{
		this.idx = idx;
		this.mix = Objects.requireNonNull(mix);
		this.modifier = Objects.requireNonNull(modifier);
	}

	public int idx()
	{
		return idx;
	}

	public Mix mix()
	{
		return mix;
	}

	public Modifier modifier()
	{
		return modifier;
	}

	@Override
	public boolean equals(Object o)
	{
		if (this == o)
		{
			return true;
		}
		if (!(o instanceof Order))
		{
			return false;
		}
		Order other = (Order) o;
		return idx == other.idx && mix == other.mix && modifier == other.modifier;
	}

	@Override
	public int hashCode()
	{
		return Objects.hash(idx, mix, modifier);
	}

	@Override
	public String toString()
	{
		return modifier.displayName() + " " + mix.displayName() + " (" + mix.code() + ")";
	}
}
