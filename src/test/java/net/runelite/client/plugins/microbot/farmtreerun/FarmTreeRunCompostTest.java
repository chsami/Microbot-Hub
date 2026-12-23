package net.runelite.client.plugins.microbot.farmtreerun;

import net.runelite.api.Client;
import net.runelite.api.ItemID;
import net.runelite.api.ObjectComposition;
import net.runelite.api.Skill;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.farmtreerun.enums.CompostType;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class FarmTreeRunCompostTest {

    private static final FarmTreeRunScript.Patch PATCH = FarmTreeRunScript.Patch.PRIFFDDINAS_CRYSTAL_TREE_PATCH;

    private final List<Integer> used = new ArrayList<>();
    private final FarmTreeRunConfig config = mock(FarmTreeRunConfig.class);
    private final FarmTreeRunScript script = new FarmTreeRunScript(mock(FarmTreeRunPlugin.class), config);
    private final Rs2TileObjectModel treePatch = mock(Rs2TileObjectModel.class);

    private Integer previousCompost;
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Global> global;

    private int compostId;
    private int quantity = 1;
    private int xp = 1000;
    private boolean planted;
    private boolean saplingWorks = true;
    private Runnable duringCompostWait = () -> { };

    @BeforeEach
    void setUp() {
        previousCompost = FarmTreeRunScript.compostItemId;
        when(treePatch.getId()).thenReturn(PATCH.getId());

        ObjectComposition composition = mock(ObjectComposition.class);
        when(composition.getName()).thenAnswer(i -> planted ? "Crystal tree" : "Crystal tree patch");
        when(composition.getActions()).thenReturn(new String[]{"Inspect"});
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenReturn(Optional.of(composition));
        Client client = mock(Client.class);
        when(client.getSkillExperience(Skill.FARMING)).thenAnswer(i -> xp);

        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getClient).thenReturn(client);

        inventory = mockStatic(Rs2Inventory.class);
        inventory.when(() -> Rs2Inventory.hasItem(anyInt())).thenAnswer(i -> quantity > 0);
        inventory.when(() -> Rs2Inventory.itemQuantity(anyInt())).thenAnswer(i -> quantity);
        inventory.when(() -> Rs2Inventory.useItemOnObject(anyInt(), anyInt())).thenAnswer(i -> {
            int item = i.getArgument(0);
            used.add(item);
            if (item == ItemID.CRYSTAL_SAPLING) planted = saplingWorks;
            return true;
        });

        global = mockStatic(Global.class);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenAnswer(i -> {
            BooleanSupplier condition = i.getArgument(0);
            if (condition.getAsBoolean()) return true;
            if (used.get(used.size() - 1) == compostId) duringCompostWait.run();
            return condition.getAsBoolean();
        });
    }

    @AfterEach
    void tearDown() {
        global.close();
        inventory.close();
        microbot.close();
        FarmTreeRunScript.compostItemId = previousCompost;
    }

    private void useCompostType(CompostType type) {
        when(config.compostType()).thenReturn(type);
        compostId = type.getItemId();
        FarmTreeRunScript.compostItemId = compostId;
    }

    private boolean plant() throws Exception {
        Method method = FarmTreeRunScript.class.getDeclaredMethod("handlePlantingTree",
                Rs2TileObjectModel.class, FarmTreeRunScript.Patch.class, FarmTreeRunConfig.class);
        method.setAccessible(true);
        return (boolean) method.invoke(script, treePatch, PATCH, config);
    }

    @Test
    void saplingIsNotUsedWhileCompostIsUnconfirmed() throws Exception {
        useCompostType(CompostType.ULTRACOMPOST);

        assertFalse(plant());
        assertEquals(List.of(compostId), used);

        duringCompostWait = () -> quantity = 0;
        assertTrue(plant());
        assertEquals(List.of(compostId, compostId, ItemID.CRYSTAL_SAPLING), used);
    }

    @Test
    void bottomlessBucketIsConfirmedByFarmingXp() throws Exception {
        useCompostType(CompostType.BOTTOMLESS_BUCKET);
        duringCompostWait = () -> xp += 36;

        assertTrue(plant());
        assertEquals(List.of(compostId, ItemID.CRYSTAL_SAPLING), used);
    }

    @Test
    void alreadyTreatedPatchIsPlantedAfterBoundedAttempts() throws Exception {
        useCompostType(CompostType.BOTTOMLESS_BUCKET);

        for (int i = 0; i < FarmTreeRunScript.MAX_COMPOST_ATTEMPTS; i++) {
            assertFalse(plant());
        }
        assertFalse(used.contains(ItemID.CRYSTAL_SAPLING));

        assertTrue(plant());
        assertEquals(FarmTreeRunScript.MAX_COMPOST_ATTEMPTS + 1, used.size());
        assertEquals(ItemID.CRYSTAL_SAPLING, used.get(used.size() - 1));
    }

    @Test
    void lastUnconfirmedAttemptSaysTheSaplingIsPlantedAnyway() throws Exception {
        useCompostType(CompostType.ULTRACOMPOST);

        for (int i = 0; i <= FarmTreeRunScript.MAX_COMPOST_ATTEMPTS; i++) {
            plant();
        }

        microbot.verify(() -> Microbot.log("[FarmTreeRun] Ultracompost not confirmed on the "
                + "Prifddinas Crystal Tree Patch (try 1 of 3). Trying again."));
        microbot.verify(() -> Microbot.log("[FarmTreeRun] Ultracompost not confirmed on the "
                + "Prifddinas Crystal Tree Patch (try 2 of 3). Trying again."));
        microbot.verify(() -> Microbot.log("[FarmTreeRun] Could not confirm Ultracompost on the "
                + "Prifddinas Crystal Tree Patch after 3 tries. Planting the sapling anyway. "
                + "If the patch was already composted, you can ignore this; otherwise this tree may grow without compost."));
    }

    @Test
    void failedSaplingClickDoesNotCompostAgain() throws Exception {
        useCompostType(CompostType.ULTRACOMPOST);
        duringCompostWait = () -> quantity = 0;
        saplingWorks = false;

        assertFalse(plant());
        saplingWorks = true;
        assertTrue(plant());
        assertEquals(List.of(compostId, ItemID.CRYSTAL_SAPLING, ItemID.CRYSTAL_SAPLING), used);
    }
}
