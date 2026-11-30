package net.runelite.client.plugins.microbot.delveprayerhelper.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Getter
public enum DelvePrayerHelperState {
    IDLE("Off"),
    PRAY_MELEE("Protect from Melee"),
    PRAY_MAGE("Protect from Magic"),
    PRAY_RANGE("Protect from Missiles");

    private final String displayName;
}
