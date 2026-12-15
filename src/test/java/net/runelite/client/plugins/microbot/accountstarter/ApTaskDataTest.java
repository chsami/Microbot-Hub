package net.runelite.client.plugins.microbot.accountstarter;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Gson;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.RewardItem;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ApTaskDataTest {

    @Test
    void everyJsonTaskMatchesItsEnum() throws IOException {
        // the research data lives outside the plugin folder, so a clean plugin branch skips this check
        assumeTrue(Files.exists(Paths.get("docs/adventurepaths/adventure_paths.json")));
        JsonObject paths = new Gson().fromJson(new String(Files.readAllBytes(
                Paths.get("docs/adventurepaths/adventure_paths.json"))), JsonObject.class).getAsJsonObject("paths");
        int seen = 0;
        for (String key : new String[]{"combat", "gatherer"}) {
            for (JsonElement el : paths.getAsJsonObject(key).getAsJsonArray("tasks")) {
                JsonObject t = el.getAsJsonObject();
                Skill skill = Skill.valueOf(t.get("skill").getAsString().toUpperCase());
                int level = t.get("level").getAsInt();
                ApTask task = ApTask.valueOf(skill.name() + "_" + level);
                JsonObject vb = t.getAsJsonObject("varbits");
                assertEquals(skill, task.skill(), task.name());
                assertEquals(level, task.target(), task.name());
                assertEquals(vb.get("completed").getAsInt(), task.doneVarbit(), task.name());
                assertEquals(vb.get("reward_f2p").getAsInt(), task.f2pVarbit(), task.name());
                assertEquals(vb.get("reward_p2p").getAsInt(), task.p2pVarbit(), task.name());
                assertEquals(key.equals("combat") ? ApPath.COMBAT : ApPath.GATHERER, task.path(), task.name());
                List<RewardItem> expected = rewards(t.getAsJsonArray("reward_free"));
                // The JSON lacks the Defence 20 reward: it is a Mithril chainbody.
                if (task == ApTask.DEFENCE_20) {
                    expected = Arrays.asList(new RewardItem(1109, 1));
                }
                assertEquals(expected, task.f2pRewards(), task.name());
                seen++;
            }
        }
        assertEquals(18, seen);
    }

    private static List<RewardItem> rewards(JsonArray arr) {
        List<RewardItem> out = new ArrayList<>();
        for (JsonElement e : arr) {
            out.add(new RewardItem(e.getAsJsonObject().get("id").getAsInt(), e.getAsJsonObject().get("qty").getAsInt()));
        }
        return out;
    }

    @Test
    void shape() {
        assertEquals(27, ApTask.values().length);
        assertEquals(Arrays.asList(ApTask.ATTACK_5, ApTask.ATTACK_10, ApTask.ATTACK_20), ApTask.of(Skill.ATTACK));
        assertEquals(13, ApTask.MAGIC_5.focusIndex());
        assertEquals(3, ApTask.MINING_5.focusIndex());
        assertEquals(1, ApTask.ATTACK_5.focusIndex());
        assertEquals(15, ApTask.MAGIC_20.focusIndex());
        assertEquals(10231, ApPath.GATHERER.doneVarbit());
        assertEquals(10229, ApPath.COMBAT.f2pVarbit());
        assertEquals(15, ApTask.of(ApPath.COMBAT).size());
        assertEquals(3, ApTask.of(ApPath.GATHERER).size());
    }

    @Test
    void alternativePathTasks() {
                assertEquals(Arrays.asList(ApTask.WARRIOR_ATTACK_5), ApTask.alternative(Skill.ATTACK));
        assertEquals(Arrays.asList(ApTask.WIZARD_MAGIC_5, ApTask.WIZARD_WATER_STRIKE, ApTask.WIZARD_MAGIC_10), ApTask.alternative(Skill.MAGIC));
        assertEquals(6253, ApTask.WARRIOR_ATTACK_5.f2pVarbit());
        assertEquals(10475, ApTask.WARRIOR_ATTACK_5.p2pVarbit());
        assertEquals(2634, ApTask.WARRIOR_ATTACK_5.doneVarbit());
        assertEquals(10477, ApTask.WARRIOR_STRENGTH_5.f2pVarbit());
        assertEquals(10478, ApTask.WARRIOR_STRENGTH_5.p2pVarbit());
        assertEquals(ApTask.Kind.AUTOCAST, ApTask.WIZARD_WATER_STRIKE.kind());
        assertEquals(ApTask.Kind.EQUIP, ApTask.RANGER_IRON_ARROWS.kind());
        assertEquals(ApTask.Kind.LEVEL, ApTask.WIZARD_MAGIC_5.kind());
        assertEquals(10517, ApPath.WARRIOR.selectorVarbit());
        assertEquals(10519, ApPath.RANGER.selectorVarbit());
        assertEquals(0, ApPath.COMBAT.selectorVarbit());
        assertTrue(ApPath.WIZARD.alternative());
        assertFalse(ApPath.GATHERER.alternative());
        assertEquals(java.util.Set.of(24130, 24859, 24860, 24861), ApTask.STARTER_KIT_IDS);
        assertEquals(Skill.MAGIC, ApTask.WIZARD_WATER_STRIKE.skill());
        assertEquals(Skill.RANGED, ApTask.RANGER_IRON_ARROWS.skill());
    }
}
