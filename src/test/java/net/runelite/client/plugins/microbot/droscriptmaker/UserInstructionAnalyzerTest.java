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

    @Test
    void dropAllItemBecomesNamedDropAndNegatedDropAllDoesNotEnablePowerDrop()
    {
        UserInstructionAnalyzer.ParsedIntent dropAllBones = UserInstructionAnalyzer.parse("drop all bones, loot cowhides");
        assertNull(dropAllBones.powerDrop);
        assertNull(dropAllBones.enableBanking);
        assertTrue(dropAllBones.dropItems.contains("Bones"));
        assertTrue(dropAllBones.lootItems.contains("Cowhide"));

        UserInstructionAnalyzer.ParsedIntent dropAllMulti = UserInstructionAnalyzer.parse("drop all bones and burnt chicken");
        assertNull(dropAllMulti.powerDrop);
        assertTrue(dropAllMulti.dropItems.contains("Bones"));
        assertTrue(dropAllMulti.dropItems.contains("Burnt chicken"));

        UserInstructionAnalyzer.ParsedIntent dropAllMy = UserInstructionAnalyzer.parse("drop all my bones");
        assertNull(dropAllMy.powerDrop);
        assertEquals(List.of("Bones"), dropAllMy.dropItems);

        UserInstructionAnalyzer.ParsedIntent negatedDropAll = UserInstructionAnalyzer.parse("don't drop all");
        assertEquals(Boolean.FALSE, negatedDropAll.powerDrop);
        assertNull(negatedDropAll.enableBanking);
        assertTrue(negatedDropAll.dropItems.isEmpty());

        UserInstructionAnalyzer.ParsedIntent negatedPowerDrop = UserInstructionAnalyzer.parse("don't power drop, bank at lumbridge");
        assertEquals(Boolean.FALSE, negatedPowerDrop.powerDrop);
        assertEquals(Boolean.TRUE, negatedPowerDrop.enableBanking);
        assertNotNull(negatedPowerDrop.bankLocation);

        UserInstructionAnalyzer.ParsedIntent bareDropAll = UserInstructionAnalyzer.parse("drop all");
        assertEquals(Boolean.TRUE, bareDropAll.powerDrop);
        assertEquals(Boolean.FALSE, bareDropAll.enableBanking);
    }

    @Test
    void lootSharksEatLobsterPicksLobsterOnlyFromEatClause()
    {
        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse("loot sharks, eat lobster");
        assertEquals("Lobster", intent.foodName);
        assertEquals(Boolean.TRUE, intent.enableAutoEat);
        assertTrue(intent.lootItems.contains("Shark"));

        UserInstructionAnalyzer.ParsedIntent noNamedFood = UserInstructionAnalyzer.parse("loot sharks, eat below 50%");
        assertNull(noNamedFood.foodName, "Must not steal Shark from loot clause when eat clause has no food name");
        assertEquals(Integer.valueOf(50), noNamedFood.eatAtHpPercent);
        assertEquals(Boolean.TRUE, noNamedFood.enableAutoEat);

        UserInstructionAnalyzer.ParsedIntent negatedShark = UserInstructionAnalyzer.parse("don't eat sharks, eat lobster below 60%");
        assertEquals("Lobster", negatedShark.foodName);
        assertEquals(Integer.valueOf(60), negatedShark.eatAtHpPercent);
        assertEquals(Boolean.TRUE, negatedShark.enableAutoEat);
    }

    @Test
    void prayerThresholdDoesNotSetEatThresholdAndPlainHpIsRejected()
    {
        UserInstructionAnalyzer.ParsedIntent prayerOnly = UserInstructionAnalyzer.parse("drink prayer below 20%");
        assertNull(prayerOnly.eatAtHpPercent, "Prayer threshold must never set eatAtHpPercent");
        assertNull(prayerOnly.enableAutoEat, "Prayer clause must never enable auto-eat");
        assertEquals(Boolean.TRUE, prayerOnly.enableAutoPrayer);
        assertEquals(Integer.valueOf(20), prayerOnly.drinkPrayerAtPercent);

        UserInstructionAnalyzer.ParsedIntent eatAndPrayer = UserInstructionAnalyzer.parse("eat lobster, drink prayer below 20%");
        assertEquals("Lobster", eatAndPrayer.foodName);
        assertEquals(Boolean.TRUE, eatAndPrayer.enableAutoEat);
        assertNull(eatAndPrayer.eatAtHpPercent);
        assertEquals(Integer.valueOf(20), eatAndPrayer.drinkPrayerAtPercent);

        UserInstructionAnalyzer.ParsedIntent plainHp = UserInstructionAnalyzer.parse("eat lobster below 25 hp");
        assertEquals("Lobster", plainHp.foodName);
        assertEquals(Boolean.TRUE, plainHp.enableAutoEat);
        assertNull(plainHp.eatAtHpPercent, "Plain '25 hp' without % must not be treated as 25%");

        UserInstructionAnalyzer.ParsedIntent plainHpOnly = UserInstructionAnalyzer.parse("eat below 25 hp");
        assertNull(plainHpOnly.eatAtHpPercent);

        UserInstructionAnalyzer.ParsedIntent percentHp = UserInstructionAnalyzer.parse("eat below 50% hp");
        assertEquals(Integer.valueOf(50), percentHp.eatAtHpPercent);
        assertEquals(Boolean.TRUE, percentHp.enableAutoEat);

        ScriptBlueprint bp = new ScriptBlueprint();
        bp.steps.add(attackStep("Cow", 3258, 3270));
        UserInstructionAnalyzer.applyToBlueprint(prayerOnly, bp);
        assertEquals(20, bp.defaults.drinkPrayerAtPercent);
    }

    @Test
    void skipCowCalvesMatchesOneWayAndNeverRemovesEveryAttackStep()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.COMBAT_LOOT_BANK;
        bp.steps.add(attackStep("Cow", 3258, 3270));
        bp.steps.add(attackStep("Cow calf", 3260, 3272));

        UserInstructionAnalyzer.ParsedIntent skipCalves = UserInstructionAnalyzer.parse("skip cow calves");
        UserInstructionAnalyzer.applyToBlueprint(skipCalves, bp);

        assertEquals(1, bp.steps.size());
        assertEquals("Cow", bp.steps.get(0).targetName);

        // Even with non-attack steps present, filtering must never remove every Attack step
        ScriptBlueprint bpWithBury = new ScriptBlueprint();
        bpWithBury.stateMachine.archetype = ScriptArchetype.COMBAT_LOOT_BANK;
        bpWithBury.steps.add(attackStep("Cow", 3258, 3270));
        ScriptStep cookUse = new ScriptStep();
        cookUse.type = StepActionType.USE_ITEM_ON_OBJECT;
        cookUse.targetName = "Cooking pot";
        cookUse.secondaryItemName = "Raw chicken";
        bpWithBury.steps.add(cookUse);
        ScriptStep bury = new ScriptStep();
        bury.type = StepActionType.INVENTORY_INTERACT;
        bury.action = "Bury";
        bury.targetName = "Bones";
        bpWithBury.steps.add(bury);

        UserInstructionAnalyzer.ParsedIntent skipAllAttacks = UserInstructionAnalyzer.parse("skip cows, don't cook");
        UserInstructionAnalyzer.applyToBlueprint(skipAllAttacks, bpWithBury);

        assertTrue(bpWithBury.steps.stream().anyMatch(s -> "Cow".equalsIgnoreCase(s.targetName)),
                "Must never remove every Attack step");
        assertTrue(bpWithBury.steps.stream().noneMatch(s -> s.type == StepActionType.USE_ITEM_ON_OBJECT),
                "Unrelated skipCooking filter should still apply");
    }

    @Test
    void noBankOnGatherBankSetsStopWhenInventoryFull()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.GATHER_BANK;
        bp.stateMachine.hasBanking = true;
        ScriptStep chop = new ScriptStep();
        chop.type = StepActionType.INTERACT_OBJECT;
        chop.action = "Chop down";
        chop.targetName = "Oak tree";
        bp.steps.add(chop);

        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse("no bank");
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        UserInstructionAnalyzer.applyToOptions(intent, opt);
        SettingsBlueprintAssembler.apply(bp, opt);
        UserInstructionAnalyzer.applyToBlueprint(intent, bp);

        assertFalse(bp.stateMachine.hasBanking);
        assertTrue(bp.stateMachine.stopWhenInventoryFull,
                "'no bank' on GATHER_BANK must stop with a message when inventory fills");
    }

    @Test
    void respectsNegationForBuryHopSetupAndNeverLootBones()
    {
        UserInstructionAnalyzer.ParsedIntent negated = UserInstructionAnalyzer.parse(
                "don't bury bones, don't hop worlds, don't use my setup, don't drink super restore, don't use efficient walker");
        assertEquals(Boolean.FALSE, negated.buryBones);
        assertNull(negated.enableLooting);
        assertEquals(Boolean.FALSE, negated.hopIfCrowded);
        assertEquals(Boolean.FALSE, negated.useInventorySetup);
        assertNull(negated.inventorySetupName);
        assertEquals(Boolean.FALSE, negated.enableAutoPrayer);
        assertEquals(Boolean.FALSE, negated.useEfficientWalker);

        // Verify applyToBlueprint removes existing bury and hop steps
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.COMBAT_LOOT_BANK;
        bp.steps.add(attackStep("Cow", 3258, 3270));
        ScriptStep hop = new ScriptStep();
        hop.type = StepActionType.HOP_WORLD_IF_CROWDED;
        bp.steps.add(hop);
        ScriptStep bury = new ScriptStep();
        bury.type = StepActionType.INVENTORY_INTERACT;
        bury.action = "Bury";
        bury.targetName = "Bones";
        bp.steps.add(bury);
        UserInstructionAnalyzer.applyToBlueprint(negated, bp);
        assertTrue(bp.steps.stream().noneMatch(s -> s.type == StepActionType.HOP_WORLD_IF_CROWDED));
        assertTrue(bp.steps.stream().noneMatch(s -> "Bury".equalsIgnoreCase(s.action)));

        // "never loot bones" must exclude ONLY bones, keeping other loot intact
        UserInstructionAnalyzer.ParsedIntent neverLootBones = UserInstructionAnalyzer.parse("never loot bones");
        assertNull(neverLootBones.enableLooting, "'never loot bones' must not disable all looting");
        assertEquals(List.of("Bones"), neverLootBones.excludeLootItems);

        ScriptBlueprint lootBp = new ScriptBlueprint();
        lootBp.stateMachine.archetype = ScriptArchetype.COMBAT_LOOT_BANK;
        lootBp.stateMachine.hasLooting = true;
        lootBp.defaults.lootItemNames = "Bones, Feather, Cowhide";
        lootBp.steps.add(attackStep("Cow", 3258, 3270));
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        opt.lootItemNames = "Bones, Feather, Cowhide";
        UserInstructionAnalyzer.applyToOptions(neverLootBones, opt);
        SettingsBlueprintAssembler.apply(lootBp, opt);
        UserInstructionAnalyzer.applyToBlueprint(neverLootBones, lootBp);

        assertEquals("Feather, Cowhide", lootBp.defaults.lootItemNames);
        assertTrue(lootBp.stateMachine.hasLooting);
        assertTrue(lootBp.stateMachine.excludeLootItemNames.contains("Bones"));
    }

    @Test
    void hopIfOver5PlayersDoesNotBecomeLootGpAndParsesPlayerLimit()
    {
        UserInstructionAnalyzer.ParsedIntent hopOnly = UserInstructionAnalyzer.parse("hop if over 5 players");
        assertNull(hopOnly.minLootGeValue, "'hop if over 5 players' must never become loot >= 5 gp");
        assertNull(hopOnly.enableLooting);
        assertEquals(Boolean.TRUE, hopOnly.hopIfCrowded);
        assertEquals(Integer.valueOf(5), hopOnly.hopPlayersThreshold);

        UserInstructionAnalyzer.ParsedIntent both = UserInstructionAnalyzer.parse("hop worlds if more than 4 players, loot over 2k");
        assertEquals(Boolean.TRUE, both.hopIfCrowded);
        assertEquals(Integer.valueOf(4), both.hopPlayersThreshold);
        assertEquals(Integer.valueOf(2000), both.minLootGeValue);

        UserInstructionAnalyzer.ParsedIntent lootClauseBare = UserInstructionAnalyzer.parse("loot over 500");
        assertEquals(Integer.valueOf(500), lootClauseBare.minLootGeValue);
        assertEquals(Boolean.TRUE, lootClauseBare.enableLooting);
    }

    @Test
    void powerDropInfersGatheredItemsAndProtectsFoodAndWithdrawals()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.GATHER_BANK;
        bp.stateMachine.hasBanking = true;
        bp.defaults.enableAutoEat = true;
        bp.defaults.foodName = "Shark";
        ScriptStep chop = new ScriptStep();
        chop.type = StepActionType.INTERACT_OBJECT;
        chop.action = "Chop down";
        chop.targetName = "Oak tree";
        bp.steps.add(chop);
        ScriptStep withdraw = new ScriptStep();
        withdraw.type = StepActionType.BANK_WITHDRAW;
        withdraw.targetName = "Oak plank";
        bp.stateMachine.bankSteps.add(withdraw);

        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse("power drop, drop shark and bones");
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        opt.enableAutoEat = true;
        opt.foodName = "Shark";
        UserInstructionAnalyzer.applyToOptions(intent, opt);
        SettingsBlueprintAssembler.apply(bp, opt);
        UserInstructionAnalyzer.applyToBlueprint(intent, bp);

        assertEquals(ScriptArchetype.GATHER_DROP, bp.stateMachine.archetype);
        assertTrue(bp.stateMachine.gatheredItemNames.contains("Oak logs"));
        assertTrue(bp.stateMachine.bankWithdrawnItems.contains("Oak plank"));
        assertTrue(bp.stateMachine.dropItemNames.contains("Bones"));
        assertFalse(bp.stateMachine.dropItemNames.contains("Shark"), "Food must be excluded from dropItemNames");
    }

    @Test
    void carriesNegationAcrossOrAndSplitsItemListsOnOr()
    {
        UserInstructionAnalyzer.ParsedIntent lootOrDrop = UserInstructionAnalyzer.parse("don't loot or drop bones");
        assertTrue(lootOrDrop.dropItems.isEmpty(), "'don't loot or drop bones' must not become Drop: Bones");
        assertTrue(lootOrDrop.lootItems.isEmpty());
        assertNull(lootOrDrop.enableLooting, "Item-specific negated loot must not disable all looting");
        assertTrue(lootOrDrop.excludeDropItems.contains("Bones"));
        assertTrue(lootOrDrop.excludeLootItems.contains("Bones"));
        assertTrue(lootOrDrop.summaryNotes.stream().noneMatch(n -> n.startsWith("Drop:")));

        UserInstructionAnalyzer.ParsedIntent dropOrSplit = UserInstructionAnalyzer.parse("don't drop bones or feathers");
        assertTrue(dropOrSplit.dropItems.isEmpty());
        assertEquals(List.of("Bones", "Feather"), dropOrSplit.excludeDropItems);

        UserInstructionAnalyzer.ParsedIntent dropOrLoot = UserInstructionAnalyzer.parse("don't drop or loot bones");
        assertTrue(dropOrLoot.dropItems.isEmpty());
        assertTrue(dropOrLoot.lootItems.isEmpty());
        assertTrue(dropOrLoot.excludeDropItems.contains("Bones"));
        assertTrue(dropOrLoot.excludeLootItems.contains("Bones"));

        // Negation must NOT leak past "and" into an independent positive drop clause
        UserInstructionAnalyzer.ParsedIntent noBankAndDrop = UserInstructionAnalyzer.parse("don't bank and drop bones");
        assertEquals(Boolean.FALSE, noBankAndDrop.enableBanking);
        assertEquals(List.of("Bones"), noBankAndDrop.dropItems);
    }

    @Test
    void parsesNaturalNoBankPhrasesWhileKeepingDontBankAtPlaceSeparate()
    {
        assertEquals(Boolean.FALSE, UserInstructionAnalyzer.parse("don't use the bank").enableBanking);
        assertEquals(Boolean.FALSE, UserInstructionAnalyzer.parse("never go to the bank").enableBanking);
        assertEquals(Boolean.FALSE, UserInstructionAnalyzer.parse("no banking at all").enableBanking);

        UserInstructionAnalyzer.ParsedIntent dontBankAtPlace = UserInstructionAnalyzer.parse("don't bank at lumbridge");
        assertNull(dontBankAtPlace.enableBanking, "'don't bank at <place>' must not disable banking globally");
        assertNull(dontBankAtPlace.bankLocation);

        UserInstructionAnalyzer.ParsedIntent alternateBank = UserInstructionAnalyzer.parse(
                "don't bank at lumbridge, bank at varrock west");
        assertEquals(Boolean.TRUE, alternateBank.enableBanking);
        assertEquals(BankLocation.VARROCK_WEST, alternateBank.bankLocation);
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
