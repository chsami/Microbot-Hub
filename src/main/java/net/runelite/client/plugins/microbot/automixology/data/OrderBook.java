package net.runelite.client.plugins.microbot.automixology.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The current orders plus which of them are fulfilled (processed at the right station).
 * Immutable: every change makes a new book, so the script thread can read one safely while the
 * client thread replaces it.
 */
public final class OrderBook
{
	public static final OrderBook EMPTY = new OrderBook(Collections.emptyList(), 0, 0);

	private final List<Order> orders;
	/** Bit i set = orders.get(i) fulfilled. */
	private final int fulfilledMask;
	/** Bumped whenever the order list itself changes (a hand-in, or the first read). */
	private final int epoch;

	private OrderBook(List<Order> orders, int fulfilledMask, int epoch)
	{
		this.orders = Collections.unmodifiableList(new ArrayList<>(orders));
		this.fulfilledMask = fulfilledMask;
		this.epoch = epoch;
	}

	public List<Order> orders()
	{
		return orders;
	}

	public int epoch()
	{
		return epoch;
	}

	public boolean isFulfilled(int listIndex)
	{
		return (fulfilledMask & (1 << listIndex)) != 0;
	}

	public boolean isEmpty()
	{
		return orders.isEmpty();
	}

	/** Orders not yet processed, in board order. */
	public List<Order> openOrders()
	{
		List<Order> open = new ArrayList<>(orders.size());
		for (int i = 0; i < orders.size(); i++)
		{
			if (!isFulfilled(i))
			{
				open.add(orders.get(i));
			}
		}
		return open;
	}

	public boolean allFulfilled()
	{
		return !orders.isEmpty() && openOrders().isEmpty();
	}

	/** A new book for a different set of orders (nothing fulfilled), or this one if they are the same. */
	public OrderBook withOrders(List<Order> newOrders)
	{
		if (newOrders.equals(orders))
		{
			return this;
		}
		return new OrderBook(newOrders, 0, epoch + 1);
	}

	/** Marks the first open order with this mix and modifier as fulfilled; this book if there is none. */
	public OrderBook withFulfilled(Mix mix, Modifier modifier)
	{
		for (int i = 0; i < orders.size(); i++)
		{
			Order o = orders.get(i);
			if (!isFulfilled(i) && o.mix() == mix && o.modifier() == modifier)
			{
				return new OrderBook(orders, fulfilledMask | (1 << i), epoch);
			}
		}
		return this;
	}

	/** Same orders, none fulfilled (after a hand-in that gave the same orders back). */
	public OrderBook withNoneFulfilled()
	{
		return fulfilledMask == 0 ? this : new OrderBook(orders, 0, epoch + 1);
	}
}
