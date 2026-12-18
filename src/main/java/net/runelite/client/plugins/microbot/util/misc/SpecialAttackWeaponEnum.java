package net.runelite.client.plugins.microbot.util.misc;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum SpecialAttackWeaponEnum {
    CRIMSON_KISTEN("crimson kisten", 500, true),
    DRAGON_DAGGER("dragon dagger", 250, false),
    DRAGON_CLAWS("dragon claws", 500, true),
    DRAGON_WARHAMMER("dragon warhammer", 500, false),
    ARMADYL_GODSWORD("armadyl godsword", 500, true),
    BANDOS_GODSWORD("bandos godsword", 500, true),
    SARADOMIN_GODSWORD("saradomin godsword", 500, true),
    ZAMORAK_GODSWORD("zamorak godsword", 500, true),
    VOIDWAKER("voidwaker", 500, false),
    TOXIC_BLOWPIPE("toxic blowpipe", 500, true),
    ARMADYL_CROSSBOW("armadyl crossbow", 400, false),
    DRAGON_CROSSBOW("dragon crossbow", 600, false);

    private final String name;
    private final int energyRequired;
    private final boolean is2H;

    @Override
    public String toString() {
        return name;
    }
}
