package net.runelite.client.plugins.microbot.scootslms;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ScootsReleaseTest {
    @TempDir Path temp;

    @Test void combatScopeRequiresAnActiveLmsInstance() {
        assertTrue(ScootsLMSPlugin.activeLmsMatch(true,1));
        assertFalse(ScootsLMSPlugin.activeLmsMatch(false,1));
        assertFalse(ScootsLMSPlugin.activeLmsMatch(true,0));
    }

    @Test void controllerBundleExtractsWithoutPersonalRuntimeOrLogs() throws Exception {
        ScootsRuntime.installController(temp);
        assertTrue(Files.isRegularFile(temp.resolve("controller/auto_pilot.py")));
        assertTrue(Files.isRegularFile(temp.resolve("controller/agent_bridge.py")));
        assertFalse(Files.exists(temp.resolve("runtime")));
        assertFalse(Files.exists(temp.resolve("controller/fight_reports")));
        String source = Files.readString(temp.resolve("controller/auto_pilot.py"));
        assertFalse(source.contains("C:/Users/"));
        ScootsRuntime.installController(temp);
        assertEquals(source, Files.readString(temp.resolve("controller/auto_pilot.py")));
    }

    @Test void sourceUpdatePreservesUserReports() throws Exception {
        ScootsRuntime.installController(temp);
        Path report = temp.resolve("controller/fight_reports/local.json");
        Files.createDirectories(report.getParent()); Files.writeString(report,"private local report");
        Files.writeString(temp.resolve("controller/auto_pilot.py"),"old source");
        ScootsRuntime.installController(temp);
        assertNotEquals("old source",Files.readString(temp.resolve("controller/auto_pilot.py")));
        assertEquals("private local report",Files.readString(report));
    }

    @Test void nativeCombatAndTransportRegressions() throws Exception {
        OfflineSmokeTest.main(new String[0]);
    }

    @Test void windowsInterpreterDiscoveryOnlyProbesVersion() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(PipeServer.supported());
        assertFalse(ScootsRuntime.python(temp).isEmpty());
    }
}
