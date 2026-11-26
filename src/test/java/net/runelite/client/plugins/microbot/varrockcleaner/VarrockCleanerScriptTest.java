package net.runelite.client.plugins.microbot.varrockcleaner;

import net.runelite.api.ChatMessageType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VarrockCleanerScriptTest {

    private static final String KIT_MESSAGE = "You will need a full archaeology kit to clean your finds. Leather gloves and boots, rock pick, trowel and specimen brush. You can find them on the tool rack.";

    @Test
    void missingRockPickIsReported() {
        Set<String> worn = new HashSet<>(Arrays.asList("Leather gloves", "Leather boots"));
        Set<String> carried = new HashSet<>(Arrays.asList("Trowel", "Specimen brush", "Antique lamp"));

        List<String> missing = VarrockCleanerScript.missingKit(worn::contains, carried::contains);

        assertEquals(List.of("Rock pick"), missing);
        assertTrue(VarrockCleanerScript.missingKitReason(missing).contains("Rock pick"));
    }

    @Test
    void fullKitHasNothingMissing() {
        Set<String> worn = new HashSet<>(Arrays.asList("Leather gloves", "Leather boots"));
        Set<String> carried = new HashSet<>(Arrays.asList("Rock pick", "Trowel", "Specimen brush"));

        assertTrue(VarrockCleanerScript.missingKit(worn::contains, carried::contains).isEmpty());
    }

    @Test
    void unwornGlovesAndBootsAreReported() {
        Set<String> carried = new HashSet<>(Arrays.asList("Rock pick", "Trowel", "Specimen brush", "Leather gloves", "Leather boots"));

        List<String> missing = VarrockCleanerScript.missingKit(name -> false, carried::contains);

        assertEquals(List.of("Leather gloves", "Leather boots"), missing);
    }

    @Test
    void kitRefusalGameMessageIsDetected() {
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, KIT_MESSAGE));
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.MESBOX, KIT_MESSAGE));
    }

    @Test
    void otherMessagesAreNotKitRefusals() {
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, "You clean the find with your brush."));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.PUBLICCHAT, KIT_MESSAGE));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, null));
    }

    @Test
    void itemsThePlayerBroughtAreKept() {
        int staffOfAir = 1381;
        int hammer = 2347;
        int bones = 526;
        Set<Integer> starting = new HashSet<>(Arrays.asList(staffOfAir, hammer));

        assertTrue(VarrockCleanerScript.keepsItem(staffOfAir, "Staff of air", starting));
        assertTrue(VarrockCleanerScript.keepsItem(hammer, "Hammer", starting));
        assertTrue(VarrockCleanerScript.keepsItem(675, "Rock pick", starting));
        assertTrue(VarrockCleanerScript.keepsItem(4447, "Antique lamp", starting));
        assertFalse(VarrockCleanerScript.keepsItem(bones, "Bones", starting));
    }

    @Test
    void cleanedJunkIsDroppedWithoutSnapshot() {
        assertFalse(VarrockCleanerScript.keepsItem(526, "Bones", null));
        assertTrue(VarrockCleanerScript.keepsItem(676, "Trowel", null));
    }
}
