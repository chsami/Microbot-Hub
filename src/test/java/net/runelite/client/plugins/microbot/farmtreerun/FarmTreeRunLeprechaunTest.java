package net.runelite.client.plugins.microbot.farmtreerun;

import net.runelite.client.plugins.microbot.farmtreerun.enums.CompostType;
import net.runelite.client.plugins.microbot.herbrun.HerbrunPlugin;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FarmTreeRunLeprechaunTest {

    private static final String LEPRECHAUN_CLASS = "net/runelite/client/plugins/microbot/Rs2Leprechaun.class";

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
        assertTrue(reason.contains("carry it"));
        assertFalse(reason.contains("has no"));
    }

    private static void assertJarBundlesLeprechaun(File jar) throws IOException {
        assumeTrue(jar.isFile(), "build " + jar.getName() + " first");
        try (JarFile jarFile = new JarFile(jar)) {
            assertNotNull(jarFile.getEntry(LEPRECHAUN_CLASS), jar.getName() + " must bundle " + LEPRECHAUN_CLASS);
            assertTrue(jarFile.stream().noneMatch(e -> e.getName().endsWith("shared-sources.txt")));
        }
    }
}
