package net.runelite.client.plugins.microbot.bradleycombat.actions;

import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.client.plugins.microbot.bradleycombat.BradleyCombatPlugin;
import net.runelite.client.plugins.microbot.bradleycombat.interfaces.CombatAction;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2PlayerModel;

public class AttackAction implements CombatAction {
    private final boolean shouldAttack;

    public AttackAction(boolean shouldAttack) {
        this.shouldAttack = shouldAttack;
    }

    @Override
    public void execute() {
        if (!shouldAttack) return;
        if (!BradleyCombatPlugin.validTarget()) return;
        Actor target = BradleyCombatPlugin.getTarget();
        if (target instanceof NPC) Rs2Npc.interact(new Rs2NpcModel((NPC) target), "attack");
        else if (target instanceof Player) Rs2Player.attack(new Rs2PlayerModel((Player) target));
    }
}
