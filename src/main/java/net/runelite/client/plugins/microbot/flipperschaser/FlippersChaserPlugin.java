package net.runelite.client.plugins.microbot.flipperschaser;


import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.PlayerDespawned;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.NpcLootReceived;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.ui.overlay.OverlayManager;

import javax.inject.Inject;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;


@PluginDescriptor(
        name = PluginDescriptor.Bttqjs + "Flippers Chaser",
        description = "Automates obtaining Flippers from Mogres",
        tags = {"service", "automation", "combat", "microbot"},
        authors = {"Bttqjs"},
        version = FlippersChaserPlugin.version,
        minClientVersion = "2.0.7",
        cardUrl = "https://chsami.github.io/Microbot-Hub/FlippersChaserPlugin/assets/card.jpg",
        iconUrl = "https://chsami.github.io/Microbot-Hub/FlippersChaserPlugin/assets/icon.jpg",
        enabledByDefault = PluginConstants.DEFAULT_ENABLED,
        isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class FlippersChaserPlugin extends Plugin {
    public static final String version = "1.0.3";

    @Inject
    private Client client;

    @Inject
    private OverlayManager overlayManager;

    @Inject
    public FlippersChaserConfig config;

    @Inject
    private FlippersChaserScript script;

    private FlippersChaserOverlay overlay;
    private volatile NPC mogre;
    private volatile boolean flippersObtained;

    @Provides
    FlippersChaserConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(FlippersChaserConfig.class);
    }

    @Override
    protected void startUp() throws Exception {
        log.info("Flippers Chaser started!");
        overlay = new FlippersChaserOverlay(this);
        overlayManager.add(overlay);
        mogre = null;
        flippersObtained = false;
        script.run(this);
    }

    @Override
    protected void shutDown() throws Exception {
        log.info("Flippers Chaser stopped!");
        script.shutdown();
        overlayManager.remove(overlay);
    }

    NPC getMogre() {
        return mogre;
    }

    boolean isFlippersObtained() {
        return flippersObtained;
    }

    void stop() {
        Microbot.stopPlugin(this);
    }

    @Subscribe
    public void onNpcSpawned(NpcSpawned event) {
        NPC npc = event.getNpc();
        if ("Mogre".equals(npc.getName())) {
            mogre = npc;
        }
    }

    @Subscribe
    public void onNpcDespawned(NpcDespawned event) {
        if (event.getNpc() == mogre) {
            mogre = null;
        }
    }

    @Subscribe
    public void onChatMessage(ChatMessage event) {
        if (event.getType() == ChatMessageType.GAMEMESSAGE || event.getType() == ChatMessageType.DIALOG) {
            script.onGameMessage(event.getMessage());
        }
    }

    @Subscribe
    public void onNpcLootReceived(NpcLootReceived event) {
        for (ItemStack item : event.getItems()) {
            if (item.getId() == ItemID.MUDSKIPPER_FLIPPERS) {
                flippersObtained = true;
                break;
            }
        }
    }

    boolean handleSuccess() {
        if (config.useDiscordWebhook()) {
            sendDiscordNotification(true);
        }
        return teleportHome();
    }

    void handleFailure() {
        if (config.useDiscordWebhook()) {
            sendDiscordNotification(false);
        }
        logOut();
    }

    private boolean teleportHome() {
        return Rs2Inventory.hasItem(ItemID.POH_TABLET_TELEPORTTOHOUSE)
                && Rs2Inventory.interact(ItemID.POH_TABLET_TELEPORTTOHOUSE, "Break");
    }

    void logOut() {
        Rs2Player.logout();
    }

    private void sendDiscordNotification(boolean success) {
        String url = config.discordWebhookUrl();
        DiscordWebhook webhook = new DiscordWebhook(url);
        if (success) {
            webhook.addEmbed(new DiscordWebhook.EmbedObject()
                .setTitle("[Success]")
                .setDescription(client.getLocalPlayer().getName() + " has obtained Flippers successfully!")
                .setColor("#B4E380"));
        } else {
            webhook.addEmbed(new DiscordWebhook.EmbedObject()
                .setTitle("[Failure]")
                .setDescription(client.getLocalPlayer().getName() + " has no food in inventory, logging out.")
                .setColor("#FF4C4C"));
        }
        webhook.execute();
    }

    @Subscribe
    public void onPlayerDespawned(PlayerDespawned event) {
        Player localPlayer = client.getLocalPlayer();
        if (localPlayer != null && event.getPlayer() == localPlayer) {
            handleFailure();
        }
    }

    // Nested DiscordWebhook class for simplicity
    private static class DiscordWebhook {
        private final String webhookUrl;
        private final StringBuilder json;

        public DiscordWebhook(String webhookUrl) {
            this.webhookUrl = webhookUrl;
            this.json = new StringBuilder();
            this.json.append("{\"embeds\":[");
        }

        public void addEmbed(EmbedObject embed) {
            if (json.length() > 11) {
                json.append(",");
            }
            json.append(embed.toJson());
        }

        public void execute() {
            try {
                json.append("]}");
                byte[] postData = json.toString().getBytes(StandardCharsets.UTF_8);
                URL url = new URL(webhookUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setDoOutput(true);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Content-Length", String.valueOf(postData.length));
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(postData);
                }
                conn.getInputStream(); // Ensure the request is sent
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        public static class EmbedObject {
            private final StringBuilder json;

            public EmbedObject() {
                this.json = new StringBuilder();
                this.json.append("{");
            }

            public EmbedObject setTitle(String title) {
                appendComma();
                json.append("\"title\":\"").append(title).append("\"");
                return this;
            }

            public EmbedObject setDescription(String description) {
                appendComma();
                json.append("\"description\":\"").append(description).append("\"");
                return this;
            }

            public EmbedObject setColor(String color) {
                appendComma();
                json.append("\"color\":\"").append(Integer.parseInt(color.substring(1), 16)).append("\"");
                return this;
            }

            private void appendComma() {
                if (json.length() > 1 && json.charAt(json.length() - 1) != '{') {
                    json.append(",");
                }
            }

            public String toJson() {
                return json.append("}").toString();
            }
        }
    }
}
