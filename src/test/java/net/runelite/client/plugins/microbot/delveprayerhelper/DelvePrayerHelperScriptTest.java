package net.runelite.client.plugins.microbot.delveprayerhelper;

import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.delveprayerhelper.enums.DelvePrayerHelperProjectile;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class DelvePrayerHelperScriptTest {

    private static Rs2NpcCache cacheWith(Rs2NpcModel boss) {
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.where(any())).thenReturn(queryable);
        when(queryable.nearest()).thenReturn(boss);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        return cache;
    }

    private static Rs2NpcModel aliveBoss() {
        NPC npc = mock(NPC.class);
        when(npc.isDead()).thenReturn(false);
        Rs2NpcModel boss = mock(Rs2NpcModel.class);
        when(boss.getNpc()).thenReturn(npc);
        when(boss.getName()).thenReturn("Doom of Mokhaiotl");
        return boss;
    }

    private static Projectile projectile(DelvePrayerHelperProjectile style, int endCycle) {
        Projectile projectile = mock(Projectile.class);
        when(projectile.getId()).thenReturn(style.getProjectileID());
        when(projectile.getEndCycle()).thenReturn(endCycle);
        return projectile;
    }

    @Test
    void keepsFirstPrayerUntilItsImpactTickThenSwitchesToTheSecond() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        Rs2NpcCache cache = cacheWith(aliveBoss());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            script.onGameTick(100, 1000);
            script.track(projectile(DelvePrayerHelperProjectile.RANGE, 1070));
            script.track(projectile(DelvePrayerHelperProjectile.MAGE, 1100));

            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_RANGE, true));
            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_MAGIC), anyBoolean()), never());

            script.onGameTick(101, 1030);
            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_MAGIC), anyBoolean()), never());
            assertEquals("Protect from Missiles", script.getState().getDisplayName());

            script.onGameTick(102, 1060);
            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MAGIC, true));
            assertEquals("Protect from Magic", script.getState().getDisplayName());
        }
    }

    @Test
    void praysAgainstEachProjectileOfAThreeHitVolleyUntilItLands() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        Rs2NpcCache cache = cacheWith(aliveBoss());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            script.onGameTick(100, 1000);
            script.track(projectile(DelvePrayerHelperProjectile.RANGE, 1045));
            script.track(projectile(DelvePrayerHelperProjectile.MAGE, 1075));
            script.track(projectile(DelvePrayerHelperProjectile.MELEE, 1105));

            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_RANGE, true));
            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_MAGIC), anyBoolean()), never());
            assertEquals("Protect from Missiles", script.getState().getDisplayName());

            script.onGameTick(101, 1030);
            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MAGIC, true));
            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_MELEE), anyBoolean()), never());
            assertEquals("Protect from Magic", script.getState().getDisplayName());

            script.onGameTick(102, 1060);
            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MELEE, true));
            assertEquals("Protect from Melee", script.getState().getDisplayName());
        }
    }

    @Test
    void switchesTwoTicksBeforeImpactWhenTheNextTickStartsLate() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        Rs2NpcCache cache = cacheWith(aliveBoss());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            script.onGameTick(100, 1000);
            script.track(projectile(DelvePrayerHelperProjectile.MAGE, 1091));

            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_MAGIC), anyBoolean()), never());

            script.onGameTick(101, 1032);
            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MAGIC, true));
            assertEquals("Protect from Magic", script.getState().getDisplayName());
        }
    }

    @Test
    void praysAgainstProjectileFirstSeenOneTickBeforeImpact() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        Rs2NpcCache cache = cacheWith(aliveBoss());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            script.onGameTick(100, 1000);
            script.track(projectile(DelvePrayerHelperProjectile.MAGE, 1045));

            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MAGIC, true));
            assertEquals("Protect from Magic", script.getState().getDisplayName());
        }
    }

    @Test
    void ignoresProjectileLandingOnTheCurrentTick() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        Rs2NpcCache cache = cacheWith(aliveBoss());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            script.onGameTick(100, 1000);
            script.track(projectile(DelvePrayerHelperProjectile.MAGE, 1015));

            script.handleProjectiles();
            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_MAGIC), anyBoolean()), never());
            assertEquals("Off", script.getState().getDisplayName());
        }
    }

    @Test
    void tracksProjectilesThatLandOnTheSameCycle() {
        DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, mock(DelvePrayerHelperConfig.class));

        script.onGameTick(100, 1000);
        script.track(projectile(DelvePrayerHelperProjectile.RANGE, 1060));
        script.track(projectile(DelvePrayerHelperProjectile.MAGE, 1060));

        assertEquals(2, script.incomingProjectiles.size());
    }

    @Test
    void keepsProtectionPrayerUpWhileBossIsAliveAndNoTrackedProjectileIsIncoming() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        when(config.offensivePrayer()).thenReturn(true);
        when(config.noOffensivePrayerInShieldPhase()).thenReturn(true);
        Rs2NpcCache cache = cacheWith(aliveBoss());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            prayer.when(Rs2Prayer::getActiveProtectionPrayer).thenReturn(Rs2PrayerEnum.PROTECT_RANGE);
            prayer.when(Rs2Prayer::getBestRangePrayer).thenReturn(Rs2PrayerEnum.RIGOUR);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            script.handleProjectiles();

            prayer.verify(() -> Rs2Prayer.toggle(eq(Rs2PrayerEnum.PROTECT_RANGE), anyBoolean()), never());
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.RIGOUR, true));
            prayer.verify(Rs2Prayer::disableAllPrayers, never());
        }
    }

    @Test
    void reportsKeptProtectionPrayerUntilBossIsGone() {
        DelvePrayerHelperConfig config = mock(DelvePrayerHelperConfig.class);
        Rs2NpcCache aliveCache = cacheWith(aliveBoss());
        Rs2NpcCache emptyCache = cacheWith(null);
        Projectile range = mock(Projectile.class);
        when(range.getId()).thenReturn(DelvePrayerHelperProjectile.RANGE.getProjectileID());

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(Microbot::getRs2NpcCache).thenReturn(aliveCache);

            DelvePrayerHelperScript script = new DelvePrayerHelperScript(null, config);
            assertEquals("Off", script.getState().getDisplayName());

            script.switchPrayer(range);
            script.handleProjectiles();
            assertEquals("Protect from Missiles", script.getState().getDisplayName());

            microbot.when(Microbot::getRs2NpcCache).thenReturn(emptyCache);
            script.handleProjectiles();
            assertEquals("Off", script.getState().getDisplayName());
        }
    }
}
