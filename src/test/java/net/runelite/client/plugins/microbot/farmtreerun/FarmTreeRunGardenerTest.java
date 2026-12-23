package net.runelite.client.plugins.microbot.farmtreerun;

import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.configs.SpecialAttackConfigs;
import net.runelite.client.plugins.microbot.farmtreerun.enums.HardTreeEnums;
import net.runelite.client.plugins.microbot.farmtreerun.enums.TreeEnums;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FarmTreeRunGardenerTest {

    private static final FarmTreeRunScript.Patch SAVANNAH = FarmTreeRunScript.Patch.AVIUM_SAVANNAH_HARDWOOD_PATCH;
    private static final FarmTreeRunScript.Patch GUILD = FarmTreeRunScript.Patch.FARMING_GUILD_TREE_PATCH;

    private final FarmTreeRunPlugin plugin = mock(FarmTreeRunPlugin.class);
    private final FarmTreeRunConfig config = mock(FarmTreeRunConfig.class);
    private final Rs2NpcQueryable query = mock(Rs2NpcQueryable.class, RETURNS_SELF);
    private FarmTreeRunScript script;

    @BeforeEach
    void setUp() throws Exception {
        when(config.selectedHardTree()).thenReturn(HardTreeEnums.values()[0]);
        when(config.selectedTree()).thenReturn(TreeEnums.values()[0]);
        when(query.nearestOnClientThread()).thenReturn(null);
        when(query.nearestOnClientThread(any(), anyInt())).thenReturn(null);
        script = new FarmTreeRunScript(plugin, config);
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        when(future.isDone()).thenReturn(false);
        Field field = Script.class.getDeclaredField("mainScheduledFuture");
        field.setAccessible(true);
        field.set(script, future);
    }

    private void stubClient(MockedStatic<Microbot> microbot) {
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(query);
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenReturn(Optional.empty());
        microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::isLoggedIn).thenReturn(false);
        microbot.when(Microbot::getSpecialAttackConfigs).thenReturn(mock(SpecialAttackConfigs.class));
    }

    private Object pay(FarmTreeRunScript.Patch patch, String kind) throws Exception {
        Class<?> paymentKind = Class.forName(FarmTreeRunScript.class.getName() + "$PaymentKind");
        Object action = Arrays.stream(paymentKind.getEnumConstants()).filter(k -> k.toString().equals(kind)).findFirst().orElseThrow();
        Method handlePayment = FarmTreeRunScript.class.getDeclaredMethod("handlePayment", FarmTreeRunConfig.class, FarmTreeRunScript.Patch.class, paymentKind);
        handlePayment.setAccessible(true);
        return handlePayment.invoke(script, config, patch, action);
    }

    @SuppressWarnings("unchecked")
    @Test
    void paysGardenerWhoseActionsAreOnlyOnTheTransformedComposition() throws Exception {
        NPCComposition wrapper = mock(NPCComposition.class);
        when(wrapper.getActions()).thenReturn(new String[5]);
        NPCComposition visible = mock(NPCComposition.class);
        when(visible.getActions()).thenReturn(new String[]{"Talk-to", null, "Pay", null, null});
        NPC npc = mock(NPC.class);
        when(npc.getComposition()).thenReturn(wrapper);
        when(npc.getTransformedComposition()).thenReturn(visible);
        Rs2NpcModel marcellus = mock(Rs2NpcModel.class);
        when(marcellus.getNpc()).thenReturn(npc);
        when(marcellus.click("Pay")).thenReturn(true);
        when(query.nearestOnClientThread(eq(SAVANNAH.getLocation()), anyInt())).thenReturn(marcellus);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Npc> npcs = mockStatic(Rs2Npc.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubClient(microbot);

            pay(SAVANNAH, "CLEAR");

            verify(marcellus).click("Pay");
            ArgumentCaptor<Predicate<Rs2NpcModel>> filter = ArgumentCaptor.forClass(Predicate.class);
            verify(query).where(filter.capture());
            assertTrue(filter.getValue().test(marcellus));
            microbot.verify(() -> Microbot.stopPlugin(plugin), never());
        }
    }

    @Test
    void ignoresNpcsWithoutPayAction() {
        NPCComposition composition = mock(NPCComposition.class);
        when(composition.getActions()).thenReturn(new String[]{"Talk-to", null, null, null, null});
        assertFalse(FarmTreeRunScript.offersPayment(composition));
        assertFalse(FarmTreeRunScript.offersPayment(null));
        when(composition.getActions()).thenReturn(null);
        assertFalse(FarmTreeRunScript.offersPayment(composition));
    }

    @Test
    void missingGardenerIsRetriedBeforeStoppingWithThePatchName() throws Exception {
        assertRetriesThenStops(SAVANNAH);
        verify(query, never()).withName(anyString());
    }

    @Test
    void missingGuildGardenersAreRetriedToo() throws Exception {
        assertRetriesThenStops(GUILD);
        verify(query, never()).nearestOnClientThread(any(), anyInt());
    }

    private void assertRetriesThenStops(FarmTreeRunScript.Patch patch) throws Exception {
        assertRetriesThenStops(patch, false, "Gardener not found at the ");
    }

    private void assertRetriesThenStops(FarmTreeRunScript.Patch patch, boolean found, String firstLog) throws Exception {
        String reason = FarmTreeRunScript.gardenerStopReason(patch, found, true, false);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Npc> npcs = mockStatic(Rs2Npc.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubClient(microbot);

            for (int i = 1; i < FarmTreeRunScript.MAX_GARDENER_ATTEMPTS; i++) {
                assertEquals(Boolean.FALSE, pay(patch, "CLEAR"));
            }
            microbot.verify(() -> Microbot.stopPlugin(plugin), never());
            microbot.verify(() -> Microbot.log(reason), never());
            microbot.verify(() -> Microbot.log(contains(firstLog)), times(1));
            microbot.verify(() -> Microbot.log(anyString()), times(1));

            assertEquals(Boolean.FALSE, pay(patch, "CLEAR"));
            microbot.verify(() -> Microbot.log(reason));
            microbot.verify(() -> Microbot.stopPlugin(plugin));
        }
    }

    @Test
    void failedPayClicksAreRetriedBeforeStopping() throws Exception {
        Rs2NpcModel marcellus = mock(Rs2NpcModel.class);
        when(marcellus.click("Pay")).thenReturn(false);
        when(query.nearestOnClientThread(eq(SAVANNAH.getLocation()), anyInt())).thenReturn(marcellus);
        assertRetriesThenStops(SAVANNAH, true, "Could not click Pay on the gardener at the ");
        verify(marcellus, times(FarmTreeRunScript.MAX_GARDENER_ATTEMPTS)).click("Pay");
    }

    @Test
    void clearingStopReasonNamesTheSettingsToTurnOff() {
        assertEquals("Could not find the gardener at the Avium Savannah Hardwood Patch to pay for clearing the tree. "
                + "Turn off 'Locus Oasis (Avium Savannah)' under Hardwood patches to skip it, or clear the tree yourself "
                + "and turn off 'Protect Hard trees' under Protection, then start again. Shut down.",
                FarmTreeRunScript.gardenerStopReason(SAVANNAH, false, true, true));
        assertFalse(FarmTreeRunScript.gardenerStopReason(SAVANNAH, false, true, false).contains("Protect"));
    }

    @Test
    void protectingStopReasonRequiresTurningThePatchOff() {
        String steps = " to pay for protecting the tree. If it is not protected yet, pay the gardener yourself. "
                + "Then turn off 'Locus Oasis (Avium Savannah)' under Hardwood patches for this run and start again. Shut down.";
        assertEquals("Could not find the gardener at the Avium Savannah Hardwood Patch" + steps,
                FarmTreeRunScript.gardenerStopReason(SAVANNAH, false, false, true));
        assertEquals("Found the gardener at the Avium Savannah Hardwood Patch but could not click Pay" + steps,
                FarmTreeRunScript.gardenerStopReason(SAVANNAH, true, false, true));
    }

    @Test
    void stopReasonSettingsExistInTheConfigPanel() throws Exception {
        Map<String, String> sections = new HashMap<>();
        for (Field field : FarmTreeRunConfig.class.getDeclaredFields()) {
            ConfigSection section = field.getAnnotation(ConfigSection.class);
            if (section != null) sections.put((String) field.get(null), section.name());
        }
        Set<String> settings = new HashSet<>();
        for (Method method : FarmTreeRunConfig.class.getDeclaredMethods()) {
            ConfigItem item = method.getAnnotation(ConfigItem.class);
            if (item != null) settings.add(sections.get(item.section()) + "/" + item.name());
        }
        for (FarmTreeRunScript.Patch patch : FarmTreeRunScript.Patch.values()) {
            String setting = FarmTreeRunScript.patchSettingSection(patch) + "/" + FarmTreeRunScript.patchSettingName(patch);
            assertTrue(settings.contains(setting), setting);
            assertTrue(settings.contains("Protection/" + FarmTreeRunScript.protectSettingName(patch)));
        }
    }
}
