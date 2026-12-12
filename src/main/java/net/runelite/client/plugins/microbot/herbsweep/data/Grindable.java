package net.runelite.client.plugins.microbot.herbsweep.data;

import net.runelite.api.gameval.ItemID;

/** Secondaries made with a pestle and mortar. {@code defaultOn} = cheap enough to grind unasked. */
public enum Grindable
{
	UNICORN_HORN("Unicorn horn", ItemID.UNICORN_HORN, ItemID.UNICORN_HORN_DUST, true),
	CHOCOLATE_BAR("Chocolate bar", ItemID.CHOCOLATE_BAR, ItemID.CHOCOLATE_DUST, true),
	DESERT_GOAT_HORN("Desert goat horn", ItemID.DESERT_GOAT_HORN, ItemID.GROUND_DESERT_GOAT_HORN, true),
	KEBBIT_TEETH("Kebbit teeth", ItemID.HUNTINGBEAST_SABRETEETH, ItemID.HUNTINGBEAST_SABRETEETH_DUST, true),
	BLUE_DRAGON_SCALE("Blue dragon scale", ItemID.BLUE_DRAGON_SCALE, ItemID.DRAGON_SCALE_DUST, true),
	/** Empty nests only (5075): seed, ring and egg nests share the name and are never touched. */
	BIRD_NEST("Bird nest (empty)", ItemID.BIRD_NEST_EMPTY, ItemID.CRUSHED_BIRD_NEST, true),
	LAVA_SCALE("Lava scale", ItemID.LAVA_SCALE, ItemID.LAVA_SHARD, false),
	SUPERIOR_DRAGON_BONES("Superior dragon bones", ItemID.DRAGON_BONES_SUPERIOR, ItemID.CRUSHED_DRAGON_BONES, false),
	CRYSTAL_SHARD("Crystal shard", ItemID.PRIF_CRYSTAL_SHARD, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED, false);

	public final String displayName;
	public final int rawId;
	public final int productId;
	public final boolean defaultOn;

	Grindable(String displayName, int rawId, int productId, boolean defaultOn)
	{
		this.displayName = displayName;
		this.rawId = rawId;
		this.productId = productId;
		this.defaultOn = defaultOn;
	}
}
