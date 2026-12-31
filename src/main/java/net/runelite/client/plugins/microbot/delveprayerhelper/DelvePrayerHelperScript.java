package net.runelite.client.plugins.microbot.delveprayerhelper;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Projectile;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.delveprayerhelper.enums.DelvePrayerHelperState;
import net.runelite.client.plugins.microbot.delveprayerhelper.enums.DelvePrayerHelperProjectile;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;

import javax.inject.Inject;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Slf4j
public class DelvePrayerHelperScript extends Script {

    private final DelvePrayerHelperPlugin plugin;
	private final DelvePrayerHelperConfig config;

    private DelvePrayerHelperState state = DelvePrayerHelperState.IDLE;

    private static final int CYCLES_PER_TICK = 30;
    private static final int CLICK_CONFIRM_TICKS = 2;

    final Map<Projectile, Integer> incomingProjectiles = new ConcurrentHashMap<>();

    private final Map<Rs2PrayerEnum, Integer> lastClickTicks = new EnumMap<>(Rs2PrayerEnum.class);

    private volatile int tickCount = -1;
    private volatile int tickStartCycle;

	@Inject
	public DelvePrayerHelperScript(DelvePrayerHelperPlugin plugin, DelvePrayerHelperConfig config) {
		this.plugin = plugin;
		this.config = config;
	}

    public boolean run() {
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;

                handleProjectiles();

            } catch (Exception ex) {
                log.trace("Exception in main loop: ", ex);
            }
        }, 0, 50, TimeUnit.MILLISECONDS);
        return true;
    }

    void onGameTick(int tickCount, int gameCycle) {
        this.tickCount = tickCount;
        tickStartCycle = gameCycle;
        incomingProjectiles.keySet().removeIf(p -> p.getEndCycle() < gameCycle);
    }

    void track(Projectile projectile) {
        if (tickCount < 0) {
            return;
        }
        incomingProjectiles.computeIfAbsent(projectile, p -> tickCount + Math.floorDiv(p.getEndCycle() - tickStartCycle, CYCLES_PER_TICK));
    }

    void handleProjectiles() {
        Rs2NpcModel boss = Microbot.getRs2NpcCache().query().where(n -> n.getName() != null && n.getName().contains("Doom of Mokhaiotl")).nearest();

        int currentTick = tickCount;
        incomingProjectiles.values().removeIf(impactTick -> impactTick < currentTick);

        boolean bossAlive = boss != null && !boss.getNpc().isDead();

        if (!bossAlive) {
            Rs2Prayer.disableAllPrayers();

            state = DelvePrayerHelperState.IDLE;

            Microbot.status = state.toString();

            return;
        }

        updateState();

        if (incomingProjectiles.isEmpty()) {
            toggleOffensivePrayer();
            return;
        }

        // Find soonest impact
        Map.Entry<Projectile, Integer> next = incomingProjectiles.entrySet().stream()
                .filter(e -> e.getValue() > currentTick)
                .min(Map.Entry.<Projectile, Integer>comparingByValue().thenComparingInt(e -> e.getKey().getEndCycle()))
                .orElse(null);

        if (next == null) {
            return;
        }

        if (next.getValue() - currentTick <= 2)  {
            switchPrayer(next.getKey());
        }
    }

    void switchPrayer(Projectile projectile) {
        if (projectile.getId() == DelvePrayerHelperProjectile.MELEE.getProjectileID()) {
            setPrayer(Rs2PrayerEnum.PROTECT_MELEE, true);
        }
        else if (projectile.getId() == DelvePrayerHelperProjectile.MAGE.getProjectileID()) {
            setPrayer(Rs2PrayerEnum.PROTECT_MAGIC, true);
        }
        else if (projectile.getId() == DelvePrayerHelperProjectile.RANGE.getProjectileID()) {
            setPrayer(Rs2PrayerEnum.PROTECT_RANGE, true);
        }

        toggleOffensivePrayer();
    }

    private void setPrayer(Rs2PrayerEnum prayer, boolean on) {
        if (Rs2Prayer.isPrayerActive(prayer) == on) {
            return;
        }

        int currentTick = tickCount;
        Integer lastClickTick = lastClickTicks.get(prayer);
        if (lastClickTick != null && currentTick >= lastClickTick && currentTick - lastClickTick < CLICK_CONFIRM_TICKS) {
            return;
        }

        lastClickTicks.put(prayer, currentTick);
        Rs2Prayer.toggle(prayer);
    }

    private void updateState() {
        Rs2PrayerEnum active = Rs2Prayer.getActiveProtectionPrayer();
        if (active == Rs2PrayerEnum.PROTECT_MELEE) {
            state = DelvePrayerHelperState.PRAY_MELEE;
        }
        else if (active == Rs2PrayerEnum.PROTECT_MAGIC) {
            state = DelvePrayerHelperState.PRAY_MAGE;
        }
        else if (active == Rs2PrayerEnum.PROTECT_RANGE) {
            state = DelvePrayerHelperState.PRAY_RANGE;
        }
        else {
            state = DelvePrayerHelperState.IDLE;
        }

        Microbot.status = state.toString();
    }

    private void toggleOffensivePrayer() {
        if(config.offensivePrayer()) {
            var doom = Microbot.getRs2NpcCache().query().where(n -> n.getName() != null && n.getName().contains("Doom of Mokhaiotl")).nearest();
            boolean shielded = doom != null && doom.getName().contains("(Shielded)");
            setPrayer(Rs2Prayer.getBestRangePrayer(), !config.noOffensivePrayerInShieldPhase() || !shielded);
        }
    }

    public DelvePrayerHelperState getState() {
        return state;
    }

    public boolean isOffensivePrayerOn() {
        return Rs2Prayer.isPrayerActive(Rs2Prayer.getBestRangePrayer());
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }
}