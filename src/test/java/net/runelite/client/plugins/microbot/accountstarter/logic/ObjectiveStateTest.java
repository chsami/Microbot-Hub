package net.runelite.client.plugins.microbot.accountstarter.logic;

import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObjectiveStateTest {
    @Test
    void voucherPending() {
        Map<ApPath, TaskState> paths = new EnumMap<>(ApPath.class);
        Set<VoucherReward> some = EnumSet.of(VoucherReward.CLERK);
        Map<ApTask, TaskState> t = Collections.emptyMap();
        assertFalse(ObjectiveState.voucherPending(new Progress(t, paths, some, true, Set.of(), false)));
        paths.put(ApPath.COMBAT, TaskState.CLAIMED);
        assertTrue(ObjectiveState.voucherPending(new Progress(t, paths, some, true, Set.of(), false)));
        assertFalse(ObjectiveState.voucherPending(
                new Progress(t, paths, EnumSet.allOf(VoucherReward.class), true, Set.of(), false)));
    }
}
