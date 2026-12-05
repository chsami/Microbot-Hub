package net.runelite.client.plugins.microbot.edgevillejewelryalcher;

import lombok.extern.slf4j.Slf4j;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

import javax.inject.Inject;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.text.NumberFormat;
import java.util.Locale;

@Slf4j
public class EdgevilleJewelryAlcherOverlay extends OverlayPanel {

    private static final Color TITLE_COLOR = new Color(184, 247, 4);
    private static final Color PROFIT_POSITIVE_COLOR = new Color(90, 220, 120);
    private static final Color PROFIT_WARNING_COLOR = new Color(255, 200, 70);
    private static final Color PROFIT_NEGATIVE_COLOR = new Color(240, 100, 100);

    private final EdgevilleJewelryAlcherPlugin plugin;
    private final EdgevilleJewelryAlcherConfig config;
    private long lastErrorLogMs;

    @Inject
    public EdgevilleJewelryAlcherOverlay(
            EdgevilleJewelryAlcherPlugin plugin,
            EdgevilleJewelryAlcherConfig config) {
        super(plugin);
        this.plugin = plugin;
        this.config = config;
        setPosition(OverlayPosition.TOP_LEFT);
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        try {
            EdgevilleJewelryAlcherScript script = plugin.getScript();
            if (script == null) {
                return super.render(graphics);
            }

            panelComponent.setPreferredSize(new Dimension(285, 0));

            panelComponent.getChildren().add(TitleComponent.builder()
                    .text("Edgeville Jewelry & Alch v" + EdgevilleJewelryAlcherPlugin.version)
                    .color(TITLE_COLOR)
                    .build());

            long runtimeMs = script.getRuntimeMs();
            int craftingXp = script.getCraftingXpGained();
            int magicXp = script.getMagicXpGained();
            long profit = script.getEstimatedProfitGp();
            boolean pricingReady = script.isPricingCalculated();
            int maxAllowedGemPrice = script.getMaxAllowedGemPrice();
            int projectedProfitPerUnit = script.getProjectedProfitPerUnit();
            ProfitTarget effectiveTarget = script.getActiveProfitTarget() != null
                    ? script.getActiveProfitTarget()
                    : config.profitTarget();

            addLine("State:", String.valueOf(script.getCurrentState()), Color.CYAN);
            addLine("Status:", truncate(script.getStatusDetail(), 34), Color.WHITE);
            addLine("Target:", config.jewelryType().getDisplayName() + (config.alchFinished() ? " (Alch)" : " (GE)"), Color.LIGHT_GRAY);
            addLine("Profit Target:", effectiveTarget.toString(), Color.WHITE);

            if (pricingReady) {
                Color capColor = maxAllowedGemPrice > 1 ? PROFIT_WARNING_COLOR : PROFIT_NEGATIVE_COLOR;
                addLine("Max Gem Bid:", formatNumber(maxAllowedGemPrice) + " gp", capColor);

                Color unitColor = projectedProfitPerUnit >= effectiveTarget.getMinProfitGp()
                        ? PROFIT_POSITIVE_COLOR
                        : (projectedProfitPerUnit > 0 ? PROFIT_WARNING_COLOR : PROFIT_NEGATIVE_COLOR);
                String unitPrefix = projectedProfitPerUnit >= 0 ? "+" : "";
                addLine("Est. Profit/Item:", unitPrefix + formatNumber(projectedProfitPerUnit) + " gp", unitColor);
            } else {
                addLine("Max Gem Bid:", "-- gp", Color.GRAY);
                addLine("Est. Profit/Item:", "-- gp", Color.GRAY);
            }

            addLine("Runtime:", formatDuration(runtimeMs), Color.WHITE);
            addLine("Cycles / Crafted:", formatNumber(script.getCyclesCompleted()) + " / " + formatNumber(script.getAmuletsCrafted()), Color.WHITE);
            addLine("Strung / Alched:", formatNumber(script.getAmuletsStrung()) + " / " + formatNumber(script.getAmuletsAlched()), Color.WHITE);
            addLine("Crafting XP:", formatNumber(craftingXp) + " (" + formatShort(perHour(craftingXp, runtimeMs)) + "/hr)", Color.ORANGE);
            addLine("Magic XP:", formatNumber(magicXp) + " (" + formatShort(perHour(magicXp, runtimeMs)) + "/hr)", new Color(130, 190, 255));

            Color profitColor = profit >= 0 ? PROFIT_POSITIVE_COLOR : PROFIT_NEGATIVE_COLOR;
            String profitPrefix = profit > 0 ? "+" : "";
            addLine("Est. Profit:", profitPrefix + formatShort(profit) + " gp (" + formatShort(perHour(profit, runtimeMs)) + "/hr)", profitColor);
        } catch (Exception ex) {
            long now = System.currentTimeMillis();
            if (now - lastErrorLogMs > 10_000L) {
                lastErrorLogMs = now;
                log.warn("Overlay render error: {}", ex.getMessage(), ex);
            }
        }
        return super.render(graphics);
    }

    private void addLine(String left, String right, Color rightColor) {
        panelComponent.getChildren().add(LineComponent.builder()
                .left(left)
                .right(right)
                .rightColor(rightColor)
                .build());
    }

    private static String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen - 3) + "...";
    }

    private static long perHour(long amount, long runtimeMs) {
        if (runtimeMs < 1_000L || amount == 0L) {
            return 0L;
        }
        return (amount * 3_600_000L) / runtimeMs;
    }

    private static String formatDuration(long ms) {
        long totalSeconds = Math.max(0L, ms / 1_000L);
        long hours = totalSeconds / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private static String formatNumber(long value) {
        return NumberFormat.getIntegerInstance(Locale.US).format(value);
    }

    private static String formatShort(long value) {
        long abs = Math.abs(value);
        String sign = value < 0 ? "-" : "";
        if (abs >= 1_000_000L) {
            return String.format(Locale.US, "%s%.2fM", sign, abs / 1_000_000.0);
        }
        if (abs >= 1_000L) {
            return String.format(Locale.US, "%s%.1fK", sign, abs / 1_000.0);
        }
        return sign + abs;
    }
}
