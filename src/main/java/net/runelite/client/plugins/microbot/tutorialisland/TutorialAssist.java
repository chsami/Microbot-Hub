package net.runelite.client.plugins.microbot.tutorialisland;

import net.runelite.api.NpcID;
import net.runelite.api.ObjectID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.mouse.BotEventGuard;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.MouseEvent;
import java.util.function.Supplier;

public final class TutorialAssist extends MouseAdapter {
    // Ported by Dreamcat (with AI) from VibeTutorial

    private volatile boolean continuing;
    private volatile String status = "Waiting";
    private volatile Supplier<Shape> target;
    private volatile int targetStage;

    public void update(int stage, boolean setup) {
        if (setup || Rs2Dialogue.hasSelectAnOption()) {
            continuing = false;
            target = null;
            status = setup ? "Character setup" : "Choose a response";
            return;
        }
        continuing = Rs2Dialogue.hasContinue();
        if (continuing) {
            target = null;
            status = "Continuing dialogue";
            Rs2Dialogue.clickContinue();
            return;
        }
        targetStage = stage;
        target = findTarget(stage);
        status = target == null ? "Your turn" : "Follow the green box";
    }

    public void clear() {
        continuing = false;
        target = null;
        status = "Waiting";
    }

    public String getStatus() {
        return status;
    }

    private MouseEvent filter(MouseEvent event) {
        if (continuing && !BotEventGuard.isSynthetic() && !Microbot.pauseAllScripts.get() && !ScriptPauseController.isPaused()) {
            event.consume();
        }
        return event;
    }

    @Override
    public MouseEvent mousePressed(MouseEvent event) { return filter(event); }

    @Override
    public MouseEvent mouseReleased(MouseEvent event) { return filter(event); }

    @Override
    public MouseEvent mouseClicked(MouseEvent event) { return filter(event); }

    @Override
    public MouseEvent mouseMoved(MouseEvent event) { return filter(event); }

    @Override
    public MouseEvent mouseDragged(MouseEvent event) { return filter(event); }

    public void draw(Graphics2D graphics, Rectangle panel) {
        Supplier<Shape> current = target;
        if (current == null || targetStage != Microbot.getVarbitPlayerValue(281)) return;
        Shape shape = current.get();
        if (shape == null) return;
        Rectangle bounds = shape.getBounds();
        if (bounds.isEmpty()) return;
        Graphics2D overlay = (Graphics2D) graphics.create();
        try {
            // RuneLite translates the graphics origin to the overlay panel.
            overlay.translate(-panel.x, -panel.y);
            overlay.setColor(Color.GREEN);
            overlay.draw(bounds);
        } finally {
            overlay.dispose();
        }
    }

    private static Supplier<Shape> npc(int id) {
        Rs2NpcModel npc = Microbot.getRs2NpcCache().query().withId(id).nearestOnClientThread();
        return npc == null ? null : npc::getConvexHull;
    }

    private static Supplier<Shape> object(int id) {
        Rs2TileObjectModel object = Microbot.getRs2TileObjectCache().query().withId(id).nearestOnClientThread();
        return object == null ? null : object::getClickbox;
    }

    private static Supplier<Shape> object(String name, String action) {
        var query = Microbot.getRs2TileObjectCache().query().withName(name).withAction(action);
        WorldPoint hint = Microbot.getClientThread().runOnClientThreadOptional(() ->
                Microbot.getClient().hasHintArrow() ? Microbot.getClient().getHintArrowPoint() : null).orElse(null);
        Rs2TileObjectModel object = hint == null ? query.nearestOnClientThread() : query.nearestOnClientThread(hint, 2);
        return object == null ? null : object::getClickbox;
    }

    // Only world interactions need a box. The player handles tabs, items and menus.
    private static Supplier<Shape> findTarget(int stage) {
        switch (stage) {
            case 2: case 7: return npc(NpcID.GIELINOR_GUIDE);
            case 10: case 525: case 540: case 610: return object("Door", "Open");
            case 20: case 60: return npc(NpcID.SURVIVAL_EXPERT);
            case 40: return npc(NpcID.FISHING_SPOT_3317);
            case 70: return object("Tree", "Chop down");
            case 90: return object(ObjectID.FIRE_26185);
            case 120: return object(ObjectID.GATE_9470);
            case 130: return object(ObjectID.DOOR_9709);
            case 140: return npc(NpcID.MASTER_CHEF);
            case 160: return object(9736);
            case 170: return object(9710);
            case 210: return object(9716);
            case 220: case 240: return npc(NpcID.QUEST_GUIDE);
            case 250: return object(9726);
            case 260: case 330: return npc(NpcID.MINING_INSTRUCTOR);
            case 270: case 300: return object(ObjectID.TIN_ROCKS);
            case 310: return object(ObjectID.COPPER_ROCKS);
            case 320: return object(ObjectID.FURNACE_10082);
            case 340: case 350: return object("Anvil", "Smith");
            case 360: return object(ObjectID.GATE_9718);
            case 370: case 410: case 470: return npc(NpcID.COMBAT_INSTRUCTOR);
            case 440: return object(RatPen.GATE_ID);
            case 450: case 480:
                var rats = Microbot.getRs2NpcCache().query().withName("Giant rat");
                if (stage == 480) rats.where(Rs2NpcModel::hasLineOfSight);
                Rs2NpcModel rat = rats.nearestOnClientThread();
                if (rat == null) return null;
                if (stage == 450 && !Rs2Tile.isTileReachable(rat.getWorldLocation())) return object(RatPen.GATE_ID);
                return rat::getConvexHull;
            case 500: return object("Ladder", "Climb-up");
            case 510: return object(ObjectID.BANK_BOOTH_10083);
            case 520: return object(26815);
            case 530: case 532: return npc(NpcID.ACCOUNT_GUIDE);
            case 550: case 570: case 600: return npc(NpcID.BROTHER_BRACE);
            case 620: case 640: case 670: case 671: return npc(NpcID.MAGIC_INSTRUCTOR);
            case 650:
                Rs2NpcModel chicken = Microbot.getRs2NpcCache().query().withName("chicken").nearestOnClientThread();
                return chicken == null ? null : chicken::getConvexHull;
            default: return null;
        }
    }
}
