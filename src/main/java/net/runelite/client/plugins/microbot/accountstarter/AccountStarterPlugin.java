package net.runelite.client.plugins.microbot.accountstarter;

import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.accountstarter.run.LiveRecorder;
import net.runelite.client.ui.overlay.OverlayManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.inject.Inject;

/** No @Subscribe handlers: they break for sideloaded plugins, so any event wiring is registered by hand. */
@PluginDescriptor(
        name = AccountStarterPlugin.PREFIX + "Account Starter",
        description = "Sets up a fresh F2P account through Adventure Paths and Mudfoot's Big Adventure. Quest-only mode for mains.",
        tags = {"account builder", "adventure paths", "f2p", "quest", "irked"},
        authors = {"irkedMATT"},
        version = AccountStarterPlugin.version,
        minClientVersion = "2.6.72",
        iconUrl = "https://chsami.github.io/Microbot-Hub/AccountStarterPlugin/assets/icon.png",
        cardUrl = "https://chsami.github.io/Microbot-Hub/AccountStarterPlugin/assets/card.png",
        enabledByDefault = PluginConstants.DEFAULT_ENABLED,
        isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class AccountStarterPlugin extends Plugin {
    static final String version = "1.0.7";
    static final String PREFIX = "<html>[<font color=#FF8FB1>irk</font>] ";

    @Inject
    private AccountStarterConfig config;
    @Inject
    private AccountStarterScript script;
    @Inject
    private ItemManager itemManager;
    @Inject
    private EventBus eventBus;
    @Inject
    private OverlayManager overlayManager;
    @Inject
    private AccountStarterOverlay overlay;
    private EventBus.Subscriber tickSubscriber;
    private final List<EventBus.Subscriber> liveSubscribers = new ArrayList<>();
    /** Set by start(); cleanUp() runs its steps only while it is set, so shutDown and a capped stop never undo twice. */
    private final AtomicBoolean started = new AtomicBoolean();

    @Provides
    AccountStarterConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(AccountStarterConfig.class);
    }

    @Override
    protected void startUp() {
        try {
            start();
        } catch (RuntimeException | Error e) {
            // a failed startUp gets no shutDown from the plugin manager: undo the script, antiban and break-handler changes here
            try {
                shutDown();
            } catch (RuntimeException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    private void start() {
        started.set(true);
        LiveRecorder.sync(config.liveTestRecording(), version, this::liveConfig);
        script.run(config, this, itemManager);
        overlayManager.add(overlay);
        tickSubscriber = eventBus.register(GameTick.class, script::onGameTick, 0f);
        liveSubscribers.add(eventBus.register(GameTick.class, e -> {
            // the toggle opens and closes the file at runtime
            LiveRecorder.sync(config.liveTestRecording(), version, this::liveConfig);
            LiveRecorder.onTick(e);
        }, 0f));
        liveSubscribers.add(eventBus.register(MenuOptionClicked.class, LiveRecorder::onClick, 0f));
        liveSubscribers.add(eventBus.register(ChatMessage.class, LiveRecorder::onChat, 0f));
        liveSubscribers.add(eventBus.register(VarbitChanged.class, LiveRecorder::onVarbit, 0f));
        liveSubscribers.add(eventBus.register(StatChanged.class, LiveRecorder::onStat, 0f));
        liveSubscribers.add(eventBus.register(ItemContainerChanged.class, LiveRecorder::onContainer, 0f));
        liveSubscribers.add(eventBus.register(WidgetLoaded.class, LiveRecorder::onWidget, 0f));
    }

    @Override
    protected void shutDown() {
        cleanUp();
    }

    /**
     * Everything shutDown undoes, at most once per start: also called by the script when the plugin manager never
     * confirms a stop, so the event handlers, overlay, recorder, break lock and antiban settings are not left behind.
     */
    void cleanUp() {
        if (!started.getAndSet(false)) return;
        if (tickSubscriber != null) {
            eventBus.unregister(tickSubscriber);
            tickSubscriber = null;
        }
        liveSubscribers.forEach(eventBus::unregister);
        liveSubscribers.clear();
        overlayManager.remove(overlay);
        script.shutdown();
        LiveRecorder.closeAndWait();
    }

    private Map<String, Object> liveConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("preset", config.preset().name());
        m.put("pacing", config.pacing().name());
        m.put("questOnly", config.questOnly());
        m.put("doMudfoot", config.doMudfoot());
        m.put("buryBones", config.buryBones());
        m.put("cookFood", config.cookFood());
        m.put("lampSkill", config.lampSkill().name());
        m.put("questLampSkill", config.questLampSkill().name());
        m.put("allowOptIn", config.allowOptIn());
        m.put("buyAtVarrockShops", config.buyAtVarrockShops());
        m.put("pickUpArrows", config.pickUpArrows());
        m.put("targets", config.attackTarget() + "/" + config.strengthTarget() + "/" + config.defenceTarget() + "/"
                + config.rangedTarget() + "/" + config.magicTarget() + "/" + config.fishingTarget() + "/"
                + config.woodcuttingTarget() + "/" + config.miningTarget());
        return m;
    }
}
