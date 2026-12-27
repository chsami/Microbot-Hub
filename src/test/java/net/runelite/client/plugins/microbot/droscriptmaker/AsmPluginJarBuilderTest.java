package net.runelite.client.plugins.microbot.droscriptmaker;

import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigInformation;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.AsmPluginJarBuilder;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.GeneratedJarValidator;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.PresetBlockLibrary;
import net.runelite.client.plugins.microbot.droscriptmaker.model.HumanizationLevel;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedPluginTemplate;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class AsmPluginJarBuilderTest
{
    @TempDir
    Path tempDir;

    @Test
    void templatePluginDoesNotCarryPluginDescriptor()
    {
        assertNull(GeneratedPluginTemplate.class.getAnnotation(PluginDescriptor.class),
                "GeneratedPluginTemplate must NOT have @PluginDescriptor in DroScriptMakerPlugin.jar");
    }

    @Test
    void buildsTwoIsolatedJava11JarsWithInventorySetupAndWornGearModes() throws Exception
    {
        ScriptBlueprint dragons = createGreenDragonsBlueprint();
        ScriptBlueprint herb = createHerbCleanerBlueprint();

        Path dragonJarPath = AsmPluginJarBuilder.resolveNonOverwritingJarPath(tempDir, dragons, false);
        AsmPluginJarBuilder.BuildOutput dragonOut = AsmPluginJarBuilder.buildJar(dragons, dragonJarPath, true);
        assertTrue(Files.isRegularFile(dragonOut.jarPath));
        assertTrue(dragonOut.classCount >= 12);

        // Non-overwriting path resolution check
        Path secondPath = AsmPluginJarBuilder.resolveNonOverwritingJarPath(tempDir, dragons, false);
        assertNotEquals(dragonJarPath, secondPath);
        assertTrue(secondPath.getFileName().toString().contains("-2.jar"));

        Path herbJarPath = AsmPluginJarBuilder.resolveNonOverwritingJarPath(tempDir, herb, false);
        AsmPluginJarBuilder.BuildOutput herbOut = AsmPluginJarBuilder.buildJar(herb, herbJarPath, true);
        assertTrue(Files.isRegularFile(herbOut.jarPath));

        GeneratedJarValidator.validate(dragonOut.jarPath, dragonOut.pluginClassName, dragons);
        GeneratedJarValidator.validate(herbOut.jarPath, herbOut.pluginClassName, herb);

        // Verify reference Java sources exist inside the JAR
        try (JarFile jf = new JarFile(dragonOut.jarPath.toFile()))
        {
            assertNotNull(jf.getJarEntry("sources/GreenDragonKillerPlugin.java"));
            assertNotNull(jf.getJarEntry("sources/GreenDragonKillerScript.java"));
            try (InputStream in = jf.getInputStream(jf.getJarEntry("sources/GreenDragonKillerScript.java")))
            {
                String src = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertTrue(src.contains("runBeforeStarting"));
                assertTrue(src.contains("runMainLoop"));
                assertTrue(src.contains("runWhenFullOrLowSupplies"));
                assertTrue(src.contains("Rs2InventorySetup"));
            }
        }

        // Load BOTH generated JARs simultaneously via isolated URLClassLoaders
        try (URLClassLoader dragonLoader = new URLClassLoader(new URL[]{dragonOut.jarPath.toUri().toURL()}, getClass().getClassLoader());
             URLClassLoader herbLoader = new URLClassLoader(new URL[]{herbOut.jarPath.toUri().toURL()}, getClass().getClassLoader()))
        {
            Class<?> dragonPluginCls = Class.forName(dragonOut.pluginClassName, false, dragonLoader);
            Class<?> herbPluginCls = Class.forName(herbOut.pluginClassName, false, herbLoader);

            assertEquals(Plugin.class, dragonPluginCls.getSuperclass());
            assertEquals(Plugin.class, herbPluginCls.getSuperclass());
            assertNotEquals(dragonPluginCls.getPackageName(), herbPluginCls.getPackageName());

            PluginDescriptor dDesc = dragonPluginCls.getAnnotation(PluginDescriptor.class);
            assertNotNull(dDesc);
            assertEquals("[Dro] Green Dragon Killer", dDesc.name());
            assertEquals("1.0.0", dDesc.version());
            assertArrayEquals(new String[]{"droplugins"}, dDesc.authors());
            assertFalse(dDesc.enabledByDefault());
            assertTrue(dDesc.isExternal());

            // Verify embedded script-blueprint.json loads via relocated plugin class
            try (InputStream bpIn = dragonPluginCls.getResourceAsStream("script-blueprint.json"))
            {
                assertNotNull(bpIn);
                String json = new String(bpIn.readAllBytes(), StandardCharsets.UTF_8);
                assertTrue(json.contains("onStartSteps"));
                assertTrue(json.contains("whenFullSteps"));
                assertTrue(json.contains("Green dragon"));
                assertTrue(json.contains("FEROX_ENCLAVE"));
            }

            // Verify native InventorySetup + BankLocation config return types & baked ASM defaults!
            Class<?> dragonConfigCls = Class.forName(dragonOut.pluginClassName.replace("Plugin", "Config"), true, dragonLoader);
            assertEquals("sm_greendragonkiller", dragonConfigCls.getAnnotation(ConfigGroup.class).value());
            assertNotNull(dragonConfigCls.getAnnotation(ConfigInformation.class));
            assertEquals(InventorySetup.class, dragonConfigCls.getMethod("inventorySetup").getReturnType(),
                    "Generated config must expose native Microbot InventorySetup dropdown");
            assertEquals(BankLocation.class, dragonConfigCls.getMethod("bankLocation").getReturnType(),
                    "Generated config must expose native Microbot BankLocation dropdown");

            Object dProxy = defaultConfigProxy(dragonConfigCls);
            assertEquals(true, invokeNoArg(dragonConfigCls, dProxy, "useInventorySetup"));
            assertEquals("Green Dragons", invokeNoArg(dragonConfigCls, dProxy, "inventorySetupFallback"));
            assertEquals(false, invokeNoArg(dragonConfigCls, dProxy, "useNearestBank"));
            assertEquals(BankLocation.FEROX_ENCLAVE, invokeNoArg(dragonConfigCls, dProxy, "bankLocation"));
            assertEquals(true, invokeNoArg(dragonConfigCls, dProxy, "useEfficientWalker"));
            assertEquals(true, invokeNoArg(dragonConfigCls, dProxy, "enableAutoEat"));
            assertEquals("Lobster", invokeNoArg(dragonConfigCls, dProxy, "foodName"));
            assertEquals(55, invokeNoArg(dragonConfigCls, dProxy, "eatAtHpPercent"));
            assertEquals(true, invokeNoArg(dragonConfigCls, dProxy, "enableAutoPotions"));
            assertEquals("Dragon bones, Green dragonhide", invokeNoArg(dragonConfigCls, dProxy, "lootItemNames"));
            assertEquals(2500, invokeNoArg(dragonConfigCls, dProxy, "minLootGeValue"));
            assertEquals(true, invokeNoArg(dragonConfigCls, dProxy, "humanLikeBehavior"));
            assertEquals("DRO_BRASS", ((Enum<?>) invokeNoArg(dragonConfigCls, dProxy, "overlayStyle")).name());

            // Verify second JAR uses currently worn gear (useInventorySetup=false) + nearest bank + humanLikeBehavior=false
            Class<?> herbConfigCls = Class.forName(herbOut.pluginClassName.replace("Plugin", "Config"), true, herbLoader);
            assertEquals("sm_herbcleaner", herbConfigCls.getAnnotation(ConfigGroup.class).value());
            Object hProxy = defaultConfigProxy(herbConfigCls);
            assertEquals(false, invokeNoArg(herbConfigCls, hProxy, "useInventorySetup"));
            assertEquals(true, invokeNoArg(herbConfigCls, hProxy, "useNearestBank"));
            assertEquals(BankLocation.GRAND_EXCHANGE, invokeNoArg(herbConfigCls, hProxy, "bankLocation"));
            assertEquals(false, invokeNoArg(herbConfigCls, hProxy, "useEfficientWalker"));
            assertEquals(false, invokeNoArg(herbConfigCls, hProxy, "humanLikeBehavior"));
            assertEquals("MICROBOT_DARK", ((Enum<?>) invokeNoArg(herbConfigCls, hProxy, "overlayStyle")).name());
        }
    }

    private static ScriptBlueprint createGreenDragonsBlueprint()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.pluginName = "Green Dragon Killer";
        bp.author = "droplugins";
        bp.version = "1.0.0";
        bp.description = "Bank -> Green Dragons -> Loot bones & hides -> Bank";
        bp.tags = List.of("dro", "combat", "dragons");
        bp.trackedSkills = List.of("ATTACK", "STRENGTH");
        bp.defaults.useInventorySetup = true;
        bp.defaults.inventorySetupName = "Green Dragons";
        bp.defaults.useNearestBank = false;
        bp.defaults.bankLocationName = "FEROX_ENCLAVE";
        bp.defaults.useEfficientWalker = true;
        bp.defaults.enableAutoEat = true;
        bp.defaults.foodName = "Lobster";
        bp.defaults.eatAtHpPercent = 55;
        bp.defaults.enableAutoPotions = true;
        bp.defaults.lootItemNames = "Dragon bones, Green dragonhide";
        bp.defaults.minLootGeValue = 2500;
        bp.defaults.humanizationLevel = HumanizationLevel.NATURAL;
        bp.defaults.overlayStyle = OverlayStyle.DRO_BRASS;

        // Start
        ScriptStep gear = PresetBlockLibrary.findById("gear_up_setup").createStep();
        gear.inventorySetupName = "Green Dragons";
        gear.bankLocationName = "FEROX_ENCLAVE";
        ScriptStep walk = PresetBlockLibrary.findById("walk_to_location").createStep();
        walk.worldX = 2981; walk.worldY = 3614; walk.worldPlane = 0;
        bp.onStartSteps.add(gear);
        bp.onStartSteps.add(walk);

        // Loop
        ScriptStep attack = new ScriptStep();
        attack.id = "step_attack";
        attack.type = StepActionType.INTERACT_NPC;
        attack.action = "Attack";
        attack.targetName = "Green dragon";
        attack.label = "Attack Green dragon";
        attack.worldX = 2981; attack.worldY = 3614; attack.worldPlane = 0;
        attack.waitCondition = WaitCondition.WAIT_FOR_COMBAT_END;
        bp.steps.add(attack);
        bp.steps.add(PresetBlockLibrary.findById("loot_area").createStep());

        // Bank Trip
        ScriptStep bank = PresetBlockLibrary.findById("bank_and_deposit").createStep();
        bank.bankLocationName = "FEROX_ENCLAVE";
        bank.inventorySetupName = "Green Dragons";
        bp.whenFullSteps.add(bank);

        return bp;
    }

    private static ScriptBlueprint createHerbCleanerBlueprint()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.pluginName = "Herb Cleaner";
        bp.author = "tester";
        bp.version = "2.1.0";
        bp.defaults.useInventorySetup = false;
        bp.defaults.useNearestBank = true;
        bp.defaults.bankLocationName = "NEAREST";
        bp.defaults.useEfficientWalker = false;
        bp.defaults.humanizationLevel = HumanizationLevel.OFF;
        bp.defaults.overlayStyle = OverlayStyle.MICROBOT_DARK;

        ScriptStep clean = new ScriptStep();
        clean.id = "step_1";
        clean.type = StepActionType.INVENTORY_INTERACT;
        clean.label = "Clean Grimy ranarr weed";
        clean.targetName = "Grimy ranarr weed";
        clean.action = "Clean";
        clean.waitCondition = WaitCondition.REPEAT_UNTIL_ITEM_DEPLETED;
        bp.steps.add(clean);
        return bp;
    }

    private static Object defaultConfigProxy(Class<?> iface)
    {
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (proxy, method, args) ->
        {
            if (method.isDefault())
            {
                return MethodHandles.privateLookupIn(iface, MethodHandles.lookup())
                        .unreflectSpecial(method, iface)
                        .bindTo(proxy)
                        .invokeWithArguments(args == null ? new Object[0] : args);
            }
            return null;
        });
    }

    private static Object invokeNoArg(Class<?> iface, Object proxy, String methodName) throws Exception
    {
        Method m = iface.getMethod(methodName);
        return m.invoke(proxy);
    }
}
