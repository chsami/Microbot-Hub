package net.runelite.client.plugins.microbot.droscriptmaker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.UserInstructionAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.SettingsBlueprintAssembler;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingDiscovery;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class UserInstructionAnalyzerTest
{
    @Test
    void parsesComplexCombatLootFoodDropAndBankPrompt()
    {
        String prompt = "call it Lumby Cow Slayer, only kill cows, don't cook, "
                + "loot feathers, cowhides and drops over 5k, drop bones and burnt chicken, "
                + "eat lobster below 60%, drink prayer potions, bank at grand exchange, stop after 12 loops";

        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(prompt);

        assertFalse(intent.isEmpty());
        assertEquals("Lumby Cow Slayer", intent.scriptName);
        assertEquals(List.of("Cow"), intent.onlyKillTargets);
        assertEquals(Boolean.TRUE, intent.skipCooking);
        assertEquals(Boolean.TRUE, intent.enableLooting);
        assertTrue(intent.lootItems.contains("Feather"));
        assertTrue(intent.lootItems.contains("Cowhide"));
        assertEquals(Integer.valueOf(5000), intent.minLootGeValue);
        assertTrue(intent.dropItems.contains("Bones"));
        assertTrue(intent.dropItems.contains("Burnt chicken"));
        assertEquals(Boolean.TRUE, intent.enableAutoEat);
        assertEquals("Lobster", intent.foodName);
        assertEquals(Integer.valueOf(60), intent.eatAtHpPercent);
        assertEquals(Boolean.TRUE, intent.enableAutoPrayer);
        assertEquals("Prayer potion", intent.prayerPotionName);
        assertEquals(BankLocation.GRAND_EXCHANGE, intent.bankLocation);
        assertEquals(Boolean.FALSE, intent.useNearestBank);
        assertEquals(Integer.valueOf(12), intent.loopLimit);
        assertFalse(intent.summaryNotes.isEmpty());

        UserInstructionAnalyzer.ParsedIntent ferox = UserInstructionAnalyzer.parse("bank at ferox enclave");
        assertNotNull(ferox.bankLocation);
        assertTrue(ferox.bankLocation.name().contains("FEROX"));

        UserInstructionAnalyzer.ParsedIntent lumby = UserInstructionAnalyzer.parse("bank at lumbridge");
        assertNotNull(lumby.bankLocation);
        assertTrue(lumby.bankLocation.name().contains("LUMBRIDGE"));
    }

    @Test
    void appliesOnlyKillAndSkipCookingFiltersAndRecomputesWorkBounds()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.COMBAT_LOOT_BANK;

        ScriptStep chicken = attackStep("Chicken", 3233, 3296);
        ScriptStep cookUse = new ScriptStep();
        cookUse.type = StepActionType.USE_ITEM_ON_OBJECT;
        cookUse.targetName = "Cooking pot";
        cookUse.secondaryItemName = "Raw chicken";
        cookUse.worldX = 3225;
        cookUse.worldY = 3290;
        ScriptStep cow = attackStep("Cow", 3258, 3270);
        ScriptStep calf = attackStep("Cow calf", 3260, 3272);
        bp.steps.add(chicken);
        bp.steps.add(cookUse);
        bp.steps.add(cow);
        bp.steps.add(calf);

        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(
                "only kill cows, don't cook, loot cowhides, drop burnt chicken, hop if 2+ players");
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        UserInstructionAnalyzer.applyToOptions(intent, opt);
        SettingsBlueprintAssembler.apply(bp, opt);
        UserInstructionAnalyzer.applyToBlueprint(intent, bp);

        assertTrue(bp.steps.stream().noneMatch(s -> "Chicken".equalsIgnoreCase(s.targetName)));
        assertTrue(bp.steps.stream().noneMatch(s -> s.type == StepActionType.USE_ITEM_ON_OBJECT));
        assertTrue(bp.steps.stream().anyMatch(s -> "Cow".equalsIgnoreCase(s.targetName)));
        assertTrue(bp.steps.stream().anyMatch(s -> "Cow calf".equalsIgnoreCase(s.targetName)));
        assertTrue(bp.steps.stream().anyMatch(s -> s.type == StepActionType.HOP_WORLD_IF_CROWDED && s.maxPlayersNearby == 2));
        assertTrue(bp.stateMachine.workAnchorX >= 3255, "Work anchor must re-center on Cows after filtering out Chickens");
        assertTrue(bp.stateMachine.dropItemNames.contains("Burnt chicken"));
        assertEquals("Cowhide", bp.defaults.lootItemNames);
    }

    @Test
    void supportsPowerDropNoBankNoEatAndBuryBonesIntents()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.GATHER_BANK;
        bp.steps.add(attackStep("Chicken", 3233, 3296));

        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(
                "power drop everything, no bank, don't eat, bury bones");
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        UserInstructionAnalyzer.applyToOptions(intent, opt);
        SettingsBlueprintAssembler.apply(bp, opt);
        UserInstructionAnalyzer.applyToBlueprint(intent, bp);

        assertEquals(ScriptArchetype.GATHER_DROP, bp.stateMachine.archetype);
        assertFalse(bp.stateMachine.hasBanking);
        assertTrue(bp.whenFullSteps.isEmpty());
        assertFalse(bp.defaults.enableAutoEat);
        assertTrue(bp.stateMachine.hasLooting);
        assertTrue(bp.defaults.lootItemNames.contains("Bones"));
        assertTrue(bp.steps.stream().anyMatch(s -> s.type == StepActionType.INVENTORY_INTERACT && "Bury".equals(s.action)));
    }

    @Test
    void respectsNegatedDropAndItemSpecificNegatedLootClauses()
    {
        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(
                "don't drop feathers, drop bones, don't loot bones, loot cowhides");
        assertFalse(intent.dropItems.contains("Feather"));
        assertTrue(intent.dropItems.contains("Bones"));
        assertEquals(Boolean.TRUE, intent.enableLooting);
        assertTrue(intent.lootItems.contains("Cowhide"));
        assertFalse(intent.lootItems.contains("Bones"));

        UserInstructionAnalyzer.ParsedIntent noLoot = UserInstructionAnalyzer.parse("no looting, bank at ge");
        assertEquals(Boolean.FALSE, noLoot.enableLooting);
        assertEquals(BankLocation.GRAND_EXCHANGE, noLoot.bankLocation);
    }

    @Test
    void doesNotHijackBankWhenPlaceNameMentionedWithoutBankKeyword()
    {
        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(
                "kill cows at lumbridge, no bank");
        assertEquals(Boolean.FALSE, intent.enableBanking);
        assertNull(intent.bankLocation);
    }

    @Test
    void displayReferenceShowsCleanShortNameInsideRecordingsRoot(@TempDir Path root) throws IOException
    {
        Path session = root.resolve("20261228-183215-906");
        Files.createDirectories(session);
        Path eventsGz = session.resolve("events.jsonl.gz");
        Files.write(eventsGz, new byte[]{1});

        assertEquals("20261228-183215-906", DroRecordingDiscovery.toDisplayReference(eventsGz, root));
        assertEquals("20261228-183215-906", DroRecordingDiscovery.toDisplayReference(session, root));
        assertEquals("20261228-183215-906", DroRecordingDiscovery.shortDisplayLabel("/home/player/.runelite/dro-recorder/20261228-183215-906"));
        assertEquals("20261228-183215-906", DroRecordingDiscovery.shortDisplayLabel("C:\\Users\\player\\.runelite\\dro-recorder\\20261228-183215-906"));

        String overview = DroScriptMakerPlugin.formatStackOverview(
                List.of("20261228-181152-080", "20261228-183215-906"),
                List.of(RecordingRole.TRAVEL_TO_SPOT, RecordingRole.AUTO));
        assertEquals("1. 20261228-181152-080 (Travel to spot) -> 2. 20261228-183215-906", overview);
    }

    private static ScriptStep attackStep(String npcName, int x, int y)
    {
        ScriptStep s = new ScriptStep();
        s.type = StepActionType.INTERACT_NPC;
        s.action = "Attack";
        s.targetName = npcName;
        s.label = "Attack " + npcName;
        s.worldX = x;
        s.worldY = y;
        s.worldPlane = 0;
        return s;
    }
}
