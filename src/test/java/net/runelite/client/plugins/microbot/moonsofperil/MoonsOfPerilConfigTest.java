package net.runelite.client.plugins.microbot.moonsofperil;

import net.runelite.client.config.ConfigItem;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class MoonsOfPerilConfigTest {

    private static ConfigItem item(String method) throws NoSuchMethodException {
        return MoonsOfPerilConfig.class.getMethod(method).getAnnotation(ConfigItem.class);
    }

    @Test
    void everySettingHasItsOwnKey() {
        List<String> keys = Arrays.stream(MoonsOfPerilConfig.class.getDeclaredMethods())
                .map(m -> m.getAnnotation(ConfigItem.class))
                .filter(a -> a != null)
                .map(ConfigItem::keyName)
                .collect(Collectors.toList());
        Map<String, Long> counts = keys.stream()
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        counts.forEach((key, count) -> assertEquals(1L, count, key));
    }

    @Test
    void bossTogglesKeepTheirSavedKeys() throws NoSuchMethodException {
        assertEquals("enableEclipse", item("enableEclipse").keyName());
        assertEquals("enableBlood", item("enableBlood").keyName());
        assertEquals("enableBlue", item("enableBlue").keyName());
    }

    @Test
    void extraOptionsDoNotShareBossToggleKeys() throws NoSuchMethodException {
        assertEquals("eclipseCloneRandomDelay", item("enableEclipseRandomDelay").keyName());
        assertEquals("bloodDisableGroundCancelClick", item("DisableGroundCancelClick").keyName());
        assertFalse(item("enableEclipseRandomDelay").description().contains("skip Eclipse Moon runs"));
    }
}
