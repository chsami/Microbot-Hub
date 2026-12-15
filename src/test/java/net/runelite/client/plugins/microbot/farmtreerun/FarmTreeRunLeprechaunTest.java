package net.runelite.client.plugins.microbot.farmtreerun;

import net.runelite.client.plugins.microbot.farmtreerun.enums.CompostType;
import net.runelite.client.plugins.microbot.herbrun.HerbrunPlugin;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FarmTreeRunLeprechaunTest {

    private static final String LEPRECHAUN_CLASS = "net/runelite/client/plugins/microbot/Rs2Leprechaun.class";
    private static final String LEPRECHAUN_SOURCE = "net/runelite/client/plugins/microbot/Rs2Leprechaun.java";
    private static final String RESOURCES = "src/main/resources/net/runelite/client/plugins/microbot/";

    @Test
    void farmTreeRunSharedSourcesListLeprechaunHelper() throws IOException {
        assertSharedSourcesListLeprechaun("farmtreerun");
    }

    @Test
    void herbrunSharedSourcesListLeprechaunHelper() throws IOException {
        assertSharedSourcesListLeprechaun("herbrun");
    }

    @Test
    void farmTreeRunJarBundlesLeprechaunHelper() throws IOException {
        assertJarBundlesLeprechaun(new File("build/libs/FarmTreeRunPlugin-" + FarmTreeRunPlugin.version + ".jar"));
    }

    @Test
    void herbrunJarBundlesLeprechaunHelper() throws IOException {
        assertJarBundlesLeprechaun(new File("build/libs/HerbrunPlugin-" + HerbrunPlugin.version + ".jar"));
    }

    @Test
    void stopReasonDoesNotClaimTheLeprechaunIsEmpty() {
        String reason = FarmTreeRunScript.leprechaunCompostStopReason(CompostType.ULTRACOMPOST);
        assertTrue(reason.contains("Could not take Ultracompost from the Tool Leprechaun"));
        assertTrue(reason.contains("bring it in your inventory"));
        assertTrue(reason.contains("set 'Compost type' to None"));
        assertFalse(reason.contains("has no"));
    }

    @Test
    void internalErrorStopReasonLeadsWithPlainExplanation() {
        String reason = FarmTreeRunScript.internalErrorStopReason(new NoClassDefFoundError("net/runelite/client/plugins/microbot/Rs2Leprechaun"));
        assertTrue(reason.startsWith("Farm Tree Run stopped because of an internal error. Update the plugin"));
        assertTrue(reason.endsWith("java.lang.NoClassDefFoundError: net/runelite/client/plugins/microbot/Rs2Leprechaun"));
    }

    private static void assertSharedSourcesListLeprechaun(String pluginDir) throws IOException {
        Path sharedSources = Paths.get(RESOURCES + pluginDir + "/shared-sources.txt");
        assertTrue(Files.isRegularFile(sharedSources), sharedSources + " must exist");
        Path helper = Paths.get(LEPRECHAUN_SOURCE);
        assertTrue(Files.readAllLines(sharedSources).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .anyMatch(glob -> FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(helper)),
                sharedSources + " must list " + LEPRECHAUN_SOURCE);
    }

    private static void assertJarBundlesLeprechaun(File jar) throws IOException {
        assumeTrue(jar.isFile(), "build " + jar.getName() + " first");
        try (JarFile jarFile = new JarFile(jar)) {
            assertNotNull(jarFile.getEntry(LEPRECHAUN_CLASS), jar.getName() + " must bundle " + LEPRECHAUN_CLASS);
            assertTrue(jarFile.stream().noneMatch(e -> e.getName().endsWith("shared-sources.txt")));
        }
    }
}
