package net.runelite.client.plugins.microbot.revkiller;

import com.google.inject.Inject;
import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.*;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.kit.KitType;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.player.Rs2PlayerCache;
import net.runelite.client.plugins.microbot.api.tileitem.Rs2TileItemCache;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.JewelleryLocationEnum;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grounditem.LootingParameters;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2PlayerModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Pvp;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import net.runelite.client.plugins.microbot.util.security.Login;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.http.api.worlds.World;
import org.slf4j.event.Level;

import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
public class revKillerScript extends Script {
    static final int MAX_FLEE_TELEPORT_ATTEMPTS = 5;
    static final int MAX_FAILED_POTION_WITHDRAWALS = 3;
    static final List<String> STAMINA_DOSES = List.of("Stamina potion(4)", "Stamina potion(3)", "Stamina potion(2)");
    static final List<String> RANGING_DOSES = List.of("Ranging potion(4)", "Ranging potion(3)");
    static final String NO_DUELING_RING_MESSAGE = "Revenant Killer stopped: no charged Ring of dueling in your bank. The plugin wears a Ring of dueling to teleport out of the caves. Put Rings of dueling in your bank and start the plugin again.";
    static final String NO_DUELING_RING_POPUP = "<html>Revenant Killer stopped: no charged Ring of dueling in your bank.<br>The plugin wears a Ring of dueling to teleport out of the caves.<br>Put Rings of dueling in your bank and start the plugin again.</html>";
    static final String NO_GLORY_MESSAGE = "Revenant Killer stopped: no charged Amulet of glory in your bank. The plugin wears a charged Amulet of glory to teleport out of the caves. Put charged Amulets of glory in your bank and start the plugin again.";
    static final String NO_GLORY_POPUP = "<html>Revenant Killer stopped: no charged Amulet of glory in your bank.<br>The plugin wears a charged Amulet of glory to teleport out of the caves.<br>Put charged Amulets of glory in your bank and start the plugin again.</html>";
    private revKillerConfig config;
    @Provides
    revKillerConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(revKillerConfig.class);
    }
    private ItemManager itemManager;
    int potthresh = generateRandomNumber(3,6);
    int potsUntilSwap = 0;
    private boolean hoppedWorld = false;
    private int failedPotionWithdrawals = 0;
    private boolean loggedFullInventory = false;

    WorldPoint cave = new WorldPoint(3076, 3652, 0);

    WorldPoint caveBeginning = new WorldPoint(3201, 10058, 0);

    public static boolean test = false;
    public WorldPoint selectedWP;
    public volatile String selectedRev;
    public int selectedArrow;
    int LowOnArrowsCount = generateRandomNumber(30,60);
    long randomdelay = generateRandomNumber(350,1000);
    protected ScheduledFuture<?> checkForPKerFuture;
    protected ScheduledFuture<?> healthCheckFuture;
    public volatile boolean weDied = false;
    private boolean useTimedWorldHopper = false;
    private long howLongUntilHop = 0;
    public volatile boolean shouldFlee = false;
    private long startTime = System.currentTimeMillis();
    public volatile boolean firstRun = false;
    private volatile boolean lastKnownInTheCaves = false;
    private volatile int lastKnownWildernessLevel = 0;

    @Inject
    Rs2NpcCache rs2NpcCache;
    @Inject Rs2TileItemCache rs2TileItemCache;
    @Inject Rs2PlayerCache rs2PlayerCache;
    @Inject Rs2TileObjectCache rs2TileObjectCache;


    public boolean run(revKillerConfig config) {
        this.config = config;
        lastKnownInTheCaves = false;
        lastKnownWildernessLevel = 0;
        failedPotionWithdrawals = 0;
        loggedFullInventory = false;
        Microbot.enableAutoRunOn = false;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {

                if (!Microbot.isLoggedIn()){
                    if(!timeToBreak()){
                        if(selectedRev.contains("knight")) {
                            logBackIn();
                        }
                    }
                    return;
                }

                if (!super.run()) return;
                long startTime = System.currentTimeMillis();

                useTimedWorldHopper = config.shouldUseTimedWorldHopper();
                randomdelay = generateRandomNumber(400,900);
                if(howLongUntilHop == 0){
                    if(useTimedWorldHopper) {
                        howLongUntilHop = config.hopInMinutes();
                    }
                }

                if(shouldFlee){
                    if(weDied){
                        shouldFlee = false;
                        Rs2Walker.setTarget(null);
                    }
                    return;
                }

                var inventorySetup = new Rs2InventorySetup(config.inventorySetup().getName(), mainScheduledFuture);

                if(firstRun || weDied) {
                    Microbot.log("It's our first run or we died!");
                    if(firstRun && Microbot.getRs2NpcCache().query().withName(config.selectedRev().getName()).nearestOnClientThread() != null){
                        // we're all ready geared and there
                        firstRun = false;
                        Microbot.log("It's our first run and we're all ready here!");
                        return;
                    }

                    sleep(10000,20000); //Allow us some time to fully die so we properly match that equipment is missing. replace with a sleepUntil
                    if (!inventorySetup.doesEquipmentMatch()) {
                        if(!Rs2Bank.isOpen()){
                            Rs2Bank.walkToBankAndUseBank();
                        }
                        if(Rs2Bank.isOpen()){
                            inventorySetup.loadEquipment();
                        }
                    }

                    if(inventorySetup.doesEquipmentMatch()){
                        weDied = false;
                        firstRun = false;
                    }
                    return;
                }

                if(BreakHandlerScript.lockState.get()){
                    BreakHandlerScript.lockState.set(false);
                }

                if(areWeEquipped()){

                    if(Rs2Player.getWorldLocation().distanceTo(selectedWP)>12){

                        WalkToRevs();

                    } else {

                        equipArrows();

                        drinkPotion();

                        loot();

                        specialAttack();

                        if(selectedRev.contains("knight")){
                            kiteTheKnight();
                        } else {
                            fightrev(config);
                        }

                        specialAttack();

                        loot();

                    }
                }

                if(!areWeEquipped()||isItTimeToGo()){
                    if(WeAreInTheCaves()){
                        if(goodLootOnGround()){
                            if(areWeEquipped()){
                                if(!isPkerAround()){
                                    Microbot.log("Returning, there's still loot on the ground");
                                    return;
                                }
                            }
                        }
                    }
                    Bankfortrip();
                }
                
                long endTime = System.currentTimeMillis();
                long totalTime = endTime - startTime;
                System.out.println("Total time for loop " + totalTime);

            } catch (Exception ex) {
                System.out.println(ex.getMessage());
            }
        }, 0, randomdelay, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }

    public void EatFood(){
        drinkStamPotion();

        if(Rs2Player.getHealthPercentage() <= generateRandomNumber(70,80)){
            if(Rs2Inventory.contains(ItemID.SHARK)){
                if(Rs2Inventory.interact(ItemID.SHARK, "Eat")){
                    sleepUntil(()-> isPkerAround(),generateRandomNumber(2500,3500));
                }
            }
        }
    }

    public boolean playerCheck(){
        String myName = Rs2Player.getLocalPlayer().getName();

        List<net.runelite.client.plugins.microbot.api.player.models.Rs2PlayerModel> nearbyPlayers =
                Microbot.getRs2PlayerCache()
                        .query()
                        .where(p -> p.getWorldLocation().distanceTo(Rs2Player.getWorldLocation()) <= 8 && !p.getName().equalsIgnoreCase(myName))
                        .toList();

        if(!nearbyPlayers.isEmpty()){
            if(!Rs2Player.isInCombat()) {
                Microbot.log("There's another player here hopping.");
                hopToNewWorld();
            }
            return true;
        }
        return false;
    }

    public boolean weAreInCombat(){

        if(Rs2Player.isAnimating()){
            return true;
        }

        if(!Rs2Player.isAnimating()){
            Microbot.log("Checking if we're in combat");
            sleepUntil(()-> Rs2Player.isAnimating()||isPkerAround(), generateRandomNumber(2000,2300));
            if(Rs2Player.isAnimating()){
                return true;
            }
        }

        return false;
    }

    public boolean goodLootOnGround(){
        if(Rs2GroundItem.lootItemBasedOnValue(500,12)) return true;
        if(Microbot.getRs2TileItemCache().query().where(it->it.getWorldLocation().distanceTo(Rs2Player.getWorldLocation()) < 10 && it.getTotalGeValue() > 500).nearest() != null) return true;
        return false;
    }

    public Rs2NpcModel revenentKnight() {
        return Microbot.getRs2NpcCache().query().withId(7939).nearest();
    }

    private WorldPoint knightLocation() {
        Rs2NpcModel knight = revenentKnight();
        return knight == null ? null : knight.getWorldLocation();
    }

    private boolean attackKnight() {
        Rs2NpcModel knight = revenentKnight();
        return knight != null && knight.click("Attack");
    }

    public void kiteTheKnight(){
        WorldPoint startTile = new WorldPoint(3237,10225,0);
        WorldPoint secondTile = new WorldPoint(3244,10225,0);
        WorldPoint thirdTile = new WorldPoint(3242,10225,0);
        WorldPoint fourthTile = new WorldPoint(3244,10222,0);
        WorldPoint fifthTile = new WorldPoint(3248,10225,0);

        WorldPoint jammedTile = new WorldPoint(3244,10224,0);

        Rs2Walker.setTarget(null);

        if(shouldFlee){
            return;
        }

        if(Rs2Player.getWorldLocation().equals(fifthTile)){
            if(weAreInCombat()) {
                Microbot.log("We've all ready jammed the knight");
                return;
            } else {
                Microbot.log("We need to click the rev.");
                WorldPoint knightTile = knightLocation();
                if(knightTile!=null && knightTile.distanceTo(jammedTile)<=2) {
                    if (attackKnight()) {
                        Microbot.log("We attacked the knight");
                        return;
                    }
                } else {
                    Microbot.log("We need to re-jam the knight");
                }
            }
        } else {
            //if we come back from the bank and the rev is all ready jammed.
            WorldPoint knightTile = knightLocation();
            if(knightTile!=null && knightTile.distanceTo(jammedTile)<=2){
                if(!weAreInCombat()){
                    if(playerCheck()){return;}
                    if(!Rs2Player.getWorldLocation().equals(fifthTile)){
                        Rs2Walker.walkCanvas(fifthTile);
                        sleepUntil(() -> Rs2Player.isMoving(), Rs2Random.between(1000, 3000));
                        sleepUntil(() -> !Rs2Player.isMoving(), Rs2Random.between(2000, 3000));
                    }
                    Rs2NpcModel knight = revenentKnight();
                    if(knight == null) return;
                    if (knight.click("Attack")) {
                        Microbot.log("We attacked the knight");
                        return;
                    }
                }
            }
        }

        if(playerCheck()){return;}

        if(goodLootOnGround()){
           return;
        }

        if(!areWeEquipped()||isItTimeToGo()){
            return;
        }

        if(!Rs2Player.getWorldLocation().equals(startTile)){
            while(!Rs2Player.getWorldLocation().equals(startTile)){
                if(!super.isRunning()){break;}
                if(isPkerAround()){break;}
                if(!WeAreInTheCaves()){break;}
                if(!Microbot.isLoggedIn()){return;}

                moveCameraToTile(startTile);

                Rs2Walker.walkCanvas(startTile);
                sleepUntil(()-> Rs2Player.isMoving(), Rs2Random.between(1000,3000));
                sleepUntil(()-> !Rs2Player.isMoving()||Rs2Player.getWorldLocation().equals(startTile), Rs2Random.between(3000,6000));
            }
        }

        if(Rs2Player.getWorldLocation().equals(startTile)){
            if(playerCheck()){return;}
            Rs2NpcModel knight = revenentKnight();
            if(knight == null) return;

            if(knight.click("Attack")){
                Microbot.log("We attacked the knight");
                sleepUntil(()-> Rs2Player.isMoving(), Rs2Random.between(1000,3000));
                sleepUntil(()-> !Rs2Player.isMoving(), Rs2Random.between(2000,3000));
            }
        }

        if(!Rs2Player.getWorldLocation().equals(secondTile)){
            while(!Rs2Player.getWorldLocation().equals(secondTile)){
                if(!super.isRunning()){break;}
                if(isPkerAround()){break;}
                if(!WeAreInTheCaves()){break;}
                if(!Microbot.isLoggedIn()){return;}

                moveCameraToTile(secondTile);

                Rs2Walker.walkCanvas(secondTile);
                sleepUntil(()-> Rs2Player.isMoving(), Rs2Random.between(1000,3000));
                sleepUntil(()-> !Rs2Player.isMoving()||Rs2Player.getWorldLocation().equals(secondTile), Rs2Random.between(3000,6000));
            }
        }

        if(Rs2Player.getWorldLocation().equals(secondTile)){
            int io = 0;
            int tries = Rs2Random.between(40,80);
            WorldPoint knightTile = knightLocation();
            while(knightTile!=null && !knightTile.equals(thirdTile)){
                if(!super.isRunning()){break;}
                if(isPkerAround()){break;}
                if(!WeAreInTheCaves()){break;}
                if(io > tries){break;}
                if(!Microbot.isLoggedIn()){return;}
                if(knightTile.distanceTo(Rs2Player.getWorldLocation())<=1){
                    Microbot.log("Rev is on a bad tile breaking loop");
                    return;
                }
                if(!Rs2Player.getWorldLocation().equals(secondTile)){
                    moveCameraToTile(secondTile);
                    Rs2Walker.walkCanvas(secondTile);
                    sleepUntil(()-> Rs2Player.getWorldLocation().equals(secondTile), Rs2Random.between(3000,6000));
                }
                sleepUntil(()-> {
                    WorldPoint currentTile = knightLocation();
                    return currentTile==null || currentTile.equals(thirdTile);
                }, Rs2Random.between(250,500));
                io++;
                knightTile = knightLocation();
            }
        }

        if(thirdTile.equals(knightLocation())){
            moveCameraToTile(fourthTile);
            Rs2Walker.walkCanvas(fourthTile);
            sleepUntil(()-> Rs2Player.isMoving(), Rs2Random.between(1000,3000));
            sleepUntil(()-> !Rs2Player.isMoving(), Rs2Random.between(2000,3000));
            if(!Rs2Player.getWorldLocation().equals(fifthTile)){
                while(!Rs2Player.getWorldLocation().equals(fifthTile)) {
                    if(!super.isRunning()){break;}
                    if(isPkerAround()){break;}
                    if(!WeAreInTheCaves()){break;}
                    if(!Microbot.isLoggedIn()){return;}
                    moveCameraToTile(fifthTile);
                    Rs2Walker.walkCanvas(fifthTile);
                    sleepUntil(() -> Rs2Player.isMoving(), Rs2Random.between(1000, 3000));
                    sleepUntil(() -> !Rs2Player.isMoving(), Rs2Random.between(2000, 3000));
                }
            }
        }

        if(Rs2Player.getWorldLocation().equals(fifthTile)) {
            if (attackKnight()) {
                Microbot.log("We attacked the knight");
                Microbot.log("Rev should be locked");
            }
        }

    }

    public void moveCameraToTile(WorldPoint wp){
        LocalPoint lp = LocalPoint.fromWorld(Microbot.getClient().getWorldView(Microbot.getClient().getTopLevelWorldView().getId()), wp);
        Rectangle chatBox = null;
        Point canvasPoint = null;

        if(lp != null) {
            canvasPoint = Perspective.localToCanvas(Microbot.getClient(), lp, wp.getPlane());
            if(canvasPoint != null) {
                chatBox = Rs2Widget.getWidget(162,0).getBounds();
            }
        }

        if(canvasPoint != null && chatBox != null) {
            if (!Rs2Camera.isTileOnScreen(lp) || chatBox.contains(canvasPoint.getX(), canvasPoint.getY())) {
                Rs2Camera.turnTo(lp);
                sleep(0, 250);
            }
        }
    }

    public boolean WeAreInTheCaves(){
        WorldPoint location = Rs2Player.getWorldLocation();
        if(location != null){
            lastKnownInTheCaves = location.getY() > 9000;
        }
        return lastKnownInTheCaves;
    }

    int wildernessLevel(){
        WorldPoint location = Rs2Player.getWorldLocation();
        if(location != null){
            lastKnownWildernessLevel = Rs2Pvp.getWildernessLevelFrom(location);
        }
        return lastKnownWildernessLevel;
    }

    public boolean timeToBreak(){
        return BreakHandlerScript.breakIn <= 300 && BreakHandlerScript.breakIn != -1;
    }

    public void handleBreaks() {
        if (timeToBreak()) {
            if(Rs2Bank.isOpen()){
                if(Rs2Bank.closeBank()){
                    sleepUntil(()-> !Rs2Bank.isOpen(), generateRandomNumber(2000,5000));
                }
            }
            if(!Rs2Bank.isOpen()) {
                sleepUntil(() -> BreakHandlerScript.isBreakActive(), 600000);
            }
        }
    }

    public void stopTeleSpam(){
        if(BankLocation.EDGEVILLE.getWorldPoint().distanceTo(Rs2Player.getWorldLocation()) < 30){
            teleToFerox();
        }
    }

    public void openBankCheck(){
        if(Rs2Bank.isOpen()){
            if(Rs2Bank.closeBank()){
                sleepUntil(()-> Rs2Bank.isOpen(), Rs2Random.between(2000,4000));
            }
        }
    }

    public void WalkToRevs(){
        if(!WeAreInTheCaves()){
            //we must walk to the cave entrence
            if(Rs2Player.getWorldLocation().distanceTo(cave) > 6){
                reJfount();
                stopTeleSpam();
                if(selectedRev.contains("knight")){
                    openBankCheck();
                    if(Rs2Walker.walkTo(selectedWP)){
                        Microbot.log("Teleporting to level 40 rev cave.");
                    }
                } else {
                    if(Rs2Walker.walkTo(cave)){
                        Microbot.log("Walking to cave. with new method.");
                    }
                }
            } else {
                if(!Rs2Dialogue.isInDialogue()){
                    Microbot.log("At the cave, clicking.");
                    if(Microbot.getRs2TileObjectCache().query().interact(31555, "Enter")){
                        sleepUntil(()-> Rs2Dialogue.isInDialogue(), generateRandomNumber(1000,3000));
                    }
                }
                if(Rs2Dialogue.isInDialogue()){
                    if(Rs2Dialogue.hasContinue()){
                        Rs2Dialogue.clickContinue();
                        sleep(500,1000);
                    }
                    if(Rs2Dialogue.getDialogueOption("Yes, don't", false)!=null){
                        Rs2Dialogue.clickOption("Yes, don't", false);
                        sleep(500,1000);
                    }
                    if(Rs2Dialogue.getDialogueOption("Accept", false)!=null){
                        Rs2Dialogue.clickOption("Accept", false);
                        sleep(500,1000);
                    }
                }
            }
        } else {
            if(WeAreInTheCaves()){
                if(Rs2Walker.walkTo(selectedWP)){
                    Microbot.log("Walking to Revs. with new method.");
                }
            }
        }
    }

    public boolean TeleTimerIsThere(){

        if(!Rs2Widget.isWidgetVisible(162, 558)){
            return true;
        }

        return false;
    }

    public void hopWorldsBasedOnTimer(){
        if(useTimedWorldHopper) {
            long currentTime = System.currentTimeMillis();
            if (currentTime - startTime >= howLongUntilHop * 60 * 1000) {
                Microbot.log("Hopping to a new world, it's been "+howLongUntilHop+" minutes");
                if(Rs2Player.isInCombat()){
                    sleepUntil(()-> isPkerAround() || !Rs2Player.isInCombat(), generateRandomNumber(10000,20000));
                    if(isPkerAround()){
                        return;
                    }
                }
                if(!hopToNewWorld()){
                    return;
                }
                startTime = currentTime;
                howLongUntilHop = config.hopInMinutes();
                int mixUp = Rs2Random.between(5,10);
                int io = 0;
                while (io < mixUp){
                    if(!super.isRunning()){
                        break;
                    }
                    if(Rs2Random.between(0,100) < 50) {
                        if (howLongUntilHop > 8 * 60 * 1000) {
                            howLongUntilHop -= 2 * 60 * 1000;
                        }
                    }
                    if(Rs2Random.between(0,100) < 50) {
                        if (howLongUntilHop < 30 * 60 * 1000) {
                            howLongUntilHop += 2 * 60 * 1000;
                        }
                    }
                    if(howLongUntilHop < 8 || howLongUntilHop > 30){
                        howLongUntilHop = config.hopInMinutes();
                    }
                    io++;
                }
                Microbot.log("We'll hop to a new world in "+howLongUntilHop+" minutes");
            }
        }
    }
    public void getAwayFromPkerKnight(){
        Microbot.log("Attempting to logout");
        Rs2Walker.setTarget(null);
        int io = 0;
        int tries = 10;
        if (Microbot.isLoggedIn()) {
            while (Microbot.isLoggedIn()) {
                if (!super.isRunning()) {
                    break;
                }
                if (!Microbot.isLoggedIn()) {
                    break;
                }
                Rs2Player.logout();
                sleepUntil(() -> !Microbot.isLoggedIn() || Rs2Player.isInCombat(), Rs2Random.between(1500, 3000));
                if(Rs2Player.isInCombat() && Microbot.isLoggedIn() || io>=tries){
                    Microbot.log("We can't log out, running away instead.");
                    break;
                }
                io++;
            }
        }

        if (!Microbot.isLoggedIn()) {
            logBackIn();
            shouldFlee = false;
            return;
        }

        if (isPkerAround() && Microbot.isLoggedIn()) {
            getAwayFromPker();
            shouldFlee = false;
            return;
        }

        shouldFlee = false;
        Rs2Walker.setTarget(null);
    }

    public void logBackIn(){
        if (!Microbot.isLoggedIn()) {
            while (!Microbot.isLoggedIn()) {
                if (!super.isRunning()) {
                    break;
                }
                if (Microbot.isLoggedIn()) {
                    break;
                }
                sleep(1000, 3000);
                if (!Microbot.isLoggedIn()) {
                    new Login(Login.getRandomWorld(true));
                    sleepUntil(() -> Microbot.isLoggedIn(), Rs2Random.between(10000, 20000));
                }
            }
            shouldFlee = false;
        }
    }

    public void getAwayFromPker(){
        // code to run or teleport from pker
        Microbot.log("Attemping to get away from the PKer.");
        //kill the walker incase we were walking.
        Rs2Walker.setTarget(null);

        if(!Rs2Player.isTeleBlocked()){
            Microbot.log("At least we're not teleblocked.");
            enablePrayer();
            if(wildernessLevel() > 30) {
                while (wildernessLevel() > 30) {
                    if (!super.isRunning()) break;
                    if(!shouldFlee) break;
                    if(weDied){
                        shouldFlee = false;
                        return;
                    }

                    Microbot.log("Walking to below");
                    WorldPoint safe1 = (new WorldPoint(3199, 10071, 0));
                    WorldPoint safe2 = (new WorldPoint(3226, 10067, 0));

                    WorldPoint location = Rs2Player.getWorldLocation();
                    if(location == null){
                        if(!sleepUntil(()-> Rs2Player.getWorldLocation() != null, generateRandomNumber(600,1200))){
                            Microbot.log("Could not read our position while fleeing, retrying the escape.");
                            shouldFlee = false;
                            return;
                        }
                        continue;
                    }

                    if(location.distanceTo(safe1) <= location.distanceTo(safe2)){
                        Rs2Walker.walkTo(safe1, location.distanceTo(safe1) - (generateRandomNumber(2,5)));
                    } else {
                        Rs2Walker.walkTo(safe2, location.distanceTo(safe2) - (generateRandomNumber(2,5)));
                    }

                    if (wildernessLevel() <= 30) {
                        break;
                    }
                }
            }
            if(wildernessLevel() >= 20 && wildernessLevel() <= 30 && hasGloryTeleport()) {
                int failedTeleports = 0;
                while (wildernessLevel() >= 20 && wildernessLevel() <= 30) {
                    Microbot.log("Attempting to teleport via glory");
                    if (!super.isRunning()) break;
                    if(!shouldFlee) break;
                    if(weDied){
                        shouldFlee = false;
                        return;
                    }
                    if (!hasGloryTeleport() || failedTeleports >= MAX_FLEE_TELEPORT_ATTEMPTS) break;

                    if (Rs2Equipment.interact(EquipmentInventorySlot.AMULET, "Edgeville")) {
                        sleepUntil(()-> TeleTimerIsThere() || Rs2Player.getAnimation() == 714,generateRandomNumber(250,500));
                        sleepUntil(()-> !TeleTimerIsThere() || Rs2Player.getAnimation() == 714,generateRandomNumber(1300,1500));
                        if(Rs2Player.getAnimation() == 714){
                            //we successfully teleported out
                            sleepUntil(()-> !Rs2Player.isAnimating() && !WeAreInTheCaves(),generateRandomNumber(4000,6000));
                        }
                    } else {
                        failedTeleports++;
                        sleepUntil(()-> !WeAreInTheCaves() || Rs2Player.isTeleBlocked(), generateRandomNumber(600,1200));
                    }
                    if (!WeAreInTheCaves()) {
                        sleep(10000,15000);
                        hopToNewWorld();
                        break;
                    }
                    if (Rs2Player.isTeleBlocked()) {
                        break;
                    }
                }
                fleeOnFootIfStillInCaves(failedTeleports >= MAX_FLEE_TELEPORT_ATTEMPTS ? equippedName(EquipmentInventorySlot.AMULET) : null);
                Rs2Prayer.disableAllPrayers();
                shouldFlee = false;
                return;
            }
            String failedTeleportItem = null;
            if(wildernessLevel() <= 20 && hasDuelingTeleport()) {
                int failedTeleports = 0;
                while (wildernessLevel() <= 20) {
                    Microbot.log("Attempting to teleport via dueling");
                    if (!super.isRunning()) break;
                    if(weDied){
                        shouldFlee = false;
                        return;
                    }
                    if(!shouldFlee) break;
                    if (!hasDuelingTeleport() || failedTeleports >= MAX_FLEE_TELEPORT_ATTEMPTS) break;

                    if (Rs2Equipment.interact(EquipmentInventorySlot.RING, "Ferox Enclave")) {
                        sleepUntil(()-> TeleTimerIsThere() || Rs2Player.getAnimation() == 714,generateRandomNumber(250,500));
                        sleepUntil(()-> !TeleTimerIsThere() || Rs2Player.getAnimation() == 714,generateRandomNumber(1300,1500));
                        if(Rs2Player.getAnimation() == 714){
                            //we successfully teleported out
                            sleepUntil(()-> !Rs2Player.isAnimating() && !WeAreInTheCaves(),generateRandomNumber(4000,6000));
                        }
                    } else {
                        failedTeleports++;
                        sleepUntil(()-> !WeAreInTheCaves() || Rs2Player.isTeleBlocked(), generateRandomNumber(600,1200));
                    }
                    if (!WeAreInTheCaves()) {
                        sleep(10000,15000);
                        hopToNewWorld();
                        break;
                    }
                    if (Rs2Player.isTeleBlocked()) {
                        break;
                    }
                }
                if (failedTeleports >= MAX_FLEE_TELEPORT_ATTEMPTS) failedTeleportItem = equippedName(EquipmentInventorySlot.RING);
            }
            fleeOnFootIfStillInCaves(failedTeleportItem);
            Rs2Prayer.disableAllPrayers();
            shouldFlee = false;
        } else {
            Microbot.log("We're teleblocked! Attempting to run to the bank");
            enablePrayer();
            Rs2Walker.walkTo(BankLocation.FEROX_ENCLAVE.getWorldPoint());
            Rs2Prayer.disableAllPrayers();
            shouldFlee = false;
            Rs2Walker.setTarget(null);
        }
    }

    public void enablePrayer(){
        if(!Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PROTECT_MAGIC)) {
            if (Rs2Player.getRealSkillLevel(Skill.PRAYER) >= 37) {
                if (Rs2Player.getBoostedSkillLevel(Skill.PRAYER) > 0) {
                    Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MAGIC);
                }
            }
        }
    }

    public void fightrev(revKillerConfig config){
        Rs2NpcModel Rev = Microbot.getRs2NpcCache().query().withName(selectedRev).nearest();

        if(Rev!=null){

            if(playerCheck()){return;}

            if(!Rev.isInteracting() && !Rs2Player.isInteracting() && !Rev.isDead()) {
                if(useTimedWorldHopper){
                    hopWorldsBasedOnTimer();
                }

                Microbot.log("Attacking Rev");

                if (Rev.click("Attack")) {
                    sleepUntil(() -> Rev.isDead() || !Rs2Player.isInCombat() || isItTimeToGo() || Rs2Player.getHealthPercentage() <= generateRandomNumber(70, 80), generateRandomNumber(60000, 120000));
                    hoppedWorld=false;
                }
            }

            if(Rev.isInteracting()) {
                if(hoppedWorld) {
                    Microbot.log("Rev is attacking us attacking back.");
                    if (Rev.click("Attack")) {
                        hoppedWorld=false;
                        sleepUntil(() -> Rev.isDead() || !Rs2Player.isInCombat() || isItTimeToGo() || Rs2Player.getHealthPercentage() <= generateRandomNumber(70, 80), generateRandomNumber(60000, 120000));
                    }
                }
            }

        } else {
            if(selectedRev.equals("Revenant goblin") || selectedRev.contains("imp")){
                if(selectedRev.contains("goblin")){
                    selectedWP = new WorldPoint(3199, 10071, 0);
                    selectedRev = "Revenant imp";
                    return;
                }
                if(selectedRev.contains("imp")){
                    selectedWP = new WorldPoint(3226, 10067, 0);
                    selectedRev = "Revenant goblin";
                    return;
                }
            }
            if(!Rs2Player.isInCombat()) {
                Microbot.log("No revs found, hopping");
                sleepUntil(()-> isPkerAround(), generateRandomNumber(0,1200));
                hopToNewWorld();
            }
        }
    }

    public void startHealthCheck() {
        Microbot.log("Health detection started");
        healthCheckFuture = scheduledExecutorService.scheduleWithFixedDelay(
                this::futureEatFood,
                0,
                1000,
                TimeUnit.MILLISECONDS
        );
    }

    public void futureEatFood(){
        if(!Microbot.isLoggedIn()){
            return;
        }

        EatFood();
    }

    public void startPkerDetection() {
        Microbot.log("PKer detection started");
        checkForPKerFuture = scheduledExecutorService.scheduleWithFixedDelay(
                this::futurePKCheck,
                0,
                250,
                TimeUnit.MILLISECONDS
        );
    }

    public void stopFutures() {
        if(checkForPKerFuture!=null){
            checkForPKerFuture.cancel(true);
        }
        if(healthCheckFuture!=null) {
            healthCheckFuture.cancel(true);
        }
    }

    public void futurePKCheck(){
        try {
            if(!selectedRev.contains("knight")) {
                if (isPkerAround() && !shouldFlee) {
                    shouldFlee = true;
                    getAwayFromPker();
                }
            } else {
                if (isPkerAround() && !shouldFlee) {
                    shouldFlee = true;
                    getAwayFromPkerKnight();
                }
            }
        } catch (Exception e) {
            shouldFlee = false;
            Microbot.log("Error during PK check: " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void reJfount(){
        int rejat = Rs2Random.between(10,30);
        int runener = Rs2Random.between(50,65);
        while(Rs2Player.getBoostedSkillLevel(Skill.PRAYER) < rejat || Rs2Player.getRunEnergy() <= runener){
            if (!super.isRunning()) {
                break;
            }
            if(Rs2Bank.isOpen()){
                if(Rs2Bank.closeBank()){
                    sleepUntil(()-> !Rs2Bank.isOpen(), Rs2Random.between(2000,4000));
                }
            } else {
                Rs2TileObjectModel rej = Microbot.getRs2TileObjectCache().query().withId(39651).nearest();

                if(rej == null){
                    return;
                }
                Microbot.log("Drinking");
                if(rej.click("Drink")){
                    sleepUntil(()-> Rs2Player.isMoving(), Rs2Random.between(1000,3000));
                    sleepUntil(()-> !Rs2Player.isMoving(), Rs2Random.between(5000,10000));
                    sleepUntil(()-> Rs2Player.isAnimating(), Rs2Random.between(1000,4000));
                    sleepUntil(()-> !Rs2Player.isAnimating(), Rs2Random.between(1000,4000));
                }
            }
            if(Rs2Player.getRealSkillLevel(Skill.PRAYER) <= rejat){
                break;
            }
            if(Rs2Player.getBoostedSkillLevel(Skill.PRAYER) >= rejat || Rs2Player.getRunEnergy() >= runener){
                break;
            }

        }
    }

    public boolean hopToNewWorld(){
        // Thank you george!

        World currentWorld = Microbot.getWorldService().getWorlds().findWorld(Microbot.getClient().getWorld());

        if(currentWorld == null){
            Microbot.log("Couldn't find our world");
            return false;
        }

        int newRandomWorld = Login.getRandomWorld(true, currentWorld.getRegion());

        if(newRandomWorld == 0){
            Microbot.log("Couldn't find a new random world");
            return false;
        }

        Microbot.log("We're going to world " + newRandomWorld);
        int attempts = 0;
        int tries = generateRandomNumber(2,6);
        while(Rs2Player.getWorld() != newRandomWorld){
            if (!super.isRunning()) {
                break;
            }
            if(Microbot.hopToWorld(newRandomWorld)){
                sleepUntil(() -> !Microbot.isHopping() || isPkerAround() || Rs2Player.getWorld() == newRandomWorld, generateRandomNumber(5000, 10000));
            }
            if(Rs2Player.getWorld() == newRandomWorld){
                break;
            }
            if(attempts>=tries){
                break;
            }
            sleep(500,700);
            attempts++;
        }
        if(Rs2Player.getWorld() != newRandomWorld){
            Microbot.log("World hop to " + newRandomWorld + " refused, retrying later");
            return false;
        }
        hoppedWorld = true;
        return true;
    }

    public void equipArrows(){
        if(Rs2Inventory.contains(selectedArrow)){
            if(Rs2Inventory.interact(selectedArrow, "Wield")){
                sleepUntil(()-> !Rs2Inventory.contains(selectedArrow), generateRandomNumber(5000,15000));
            }
        }
    }

    public void specialAttack(){
        if(Rs2Equipment.get(EquipmentInventorySlot.WEAPON).getName().toLowerCase().contains("crossbow")) return;

        if(50>generateRandomNumber(0,100)) {
            if (Rs2Combat.getSpecEnergy() >= generateRandomNumber(600,1000)) {
                if(!Rs2Combat.getSpecState()) {
                    if (Rs2Combat.setSpecState(true)) {
                        sleepUntil(() -> isPkerAround(), generateRandomNumber(350, 600));
                    }
                }
            }
        }
    }

    public void drinkPotion(){
        if(!Rs2Player.hasRangingPotionActive(potthresh)){
            Microbot.log("Drinking ranging potion");
            if(potsUntilSwap>=generateRandomNumber(2,10)){
                potthresh = generateRandomNumber(3,6);
                potsUntilSwap=0;
            }
            if(Rs2Inventory.get(it->it!=null&&it.getName().contains("Ranging"))!=null){
                if(Rs2Inventory.interact(Rs2Inventory.get(it->it!=null&&it.getName().contains("Ranging")),"Drink")){
                    sleepUntil(()-> isPkerAround(), generateRandomNumber(2500,3500));
                    potsUntilSwap++;
                }
            }
        }
    }

    public void drinkStamPotion(){
        if(!Rs2Player.hasStaminaActive()){
            if(Rs2Player.getRunEnergy() <= generateRandomNumber(20,40)) {
                Microbot.log("Drinking stamina potion");
                if (Rs2Inventory.get(it -> it != null && it.getName().contains("Stamina")) != null) {
                    if (Rs2Inventory.interact(Rs2Inventory.get(it -> it != null && it.getName().contains("Stamina")), "Drink")) {
                        sleepUntil(() -> Rs2Player.hasStaminaActive(), generateRandomNumber(500, 1000));
                    }
                }
            }
        }
    }

    public void loot(){
        List<Rs2TileItemModel> itemsOnGround = Microbot.getRs2TileItemCache().query().where(it -> it.getWorldLocation().distanceTo(Rs2Player.getWorldLocation()) < 12 && !it.getName().contains("arrow") && it.getTotalGeValue() > 500).toList();
        List<Rs2TileItemModel> BlightedItemsOnGround = Microbot.getRs2TileItemCache().query().where(it -> it.getWorldLocation().distanceTo(Rs2Player.getWorldLocation()) < 12
                && (it.getName().toLowerCase().contains("blighted")
                || it.getName().toLowerCase().contains("dragonhide")
                || it.getName().toLowerCase().contains("cave teleport")
                || it.getName().toLowerCase().contains("ancient")
                || it.getName().toLowerCase().contains("(u)")
                || it.getName().toLowerCase().contains("avarice"))).toList();

        if(!itemsOnGround.isEmpty()){
            for (Rs2TileItemModel theItem : itemsOnGround) {
                if(Rs2Inventory.isFull()){
                    if(Rs2Inventory.contains(it->it.isFood())){
                        Rs2Inventory.interact(Rs2Inventory.getInventoryFood().get(0), "Eat");
                        sleepUntil(()-> !Rs2Player.isAnimating() && !Rs2Inventory.isFull(), 1500);
                    }
                }
                if(!Rs2Inventory.isFull()){
                    if(Microbot.getRs2TileItemCache().query().withId(theItem.getId()).interact("Take")){
                        Rs2Inventory.waitForInventoryChanges(Rs2Random.between(4000,6000));
                    }
                }
            }
        }

        if(!BlightedItemsOnGround.isEmpty()){
            for (Rs2TileItemModel theItem : BlightedItemsOnGround) {
                if(Rs2Inventory.isFull()){
                    if(Rs2Inventory.contains(it->it.isFood())){
                        Rs2Inventory.interact(Rs2Inventory.getInventoryFood().get(0), "Eat");
                        sleepUntil(()-> !Rs2Player.isAnimating() && !Rs2Inventory.isFull(), 1500);
                    }
                }
                if(!Rs2Inventory.isFull()){
                    if(Microbot.getRs2TileItemCache().query().withId(theItem.getId()).interact("Take")){
                        Rs2Inventory.waitForInventoryChanges(Rs2Random.between(4000,6000));
                    }
                }
            }
        }

        if(Rs2GroundItem.isItemBasedOnValueOnGround(500, 12)){
            while(Rs2GroundItem.isItemBasedOnValueOnGround(500, 12)){
                if(!super.isRunning()) break;
                if(Rs2Inventory.isFull()){
                    if (Rs2Inventory.getInventoryFood() != null && !Rs2Inventory.getInventoryFood().isEmpty()) {
                        Rs2Inventory.interact(Rs2Inventory.getInventoryFood().get(0).getName(), "Eat");
                        sleepUntil(()-> !Rs2Player.isAnimating() && !Rs2Inventory.isFull(), 1500);
                    }
                }

                if(Rs2GroundItem.lootItemBasedOnValue(500,12)){
                    Rs2Inventory.waitForInventoryChanges(Rs2Random.between(4000,6000));
                } else {
                    break;
                }
            }
        }
    }

    public void OpenTheInv(){
        if(!Rs2Inventory.isOpen()) {
            if (!Rs2Bank.isOpen()) {
                if(Rs2Inventory.open()){
                    sleepUntil(()-> Rs2Inventory.isOpen(), generateRandomNumber(500,1000));
                }
            }
        }
    }

    private void teleToFerox(){
        if(hasDuelingTeleport()) {
            if (Rs2Equipment.interact(EquipmentInventorySlot.RING, "Ferox Enclave")) {
                sleepUntil(() -> Rs2Player.isAnimating(), generateRandomNumber(2000, 4000));
                sleepUntil(() -> !Rs2Player.isAnimating(), generateRandomNumber(6000, 10000));
                Microbot.log("Teleing");
            }
        } else {
            Rs2Walker.walkTo(BankLocation.FEROX_ENCLAVE.getWorldPoint());
        }
    }

    public void Bankfortrip(){
        if(weDied) return; // prevent the walker from walking back to the rev cave after a death.

        if(!Rs2Bank.isOpen()){
            failedPotionWithdrawals = 0;
            loggedFullInventory = false;
            if(WeAreInTheCaves()){
                Microbot.log("Teleing to bank");
                WorldPoint safe1 = (new WorldPoint(3199, 10071, 0));
                WorldPoint safe2 = (new WorldPoint(3226, 10067, 0));
                if(Rs2Pvp.getWildernessLevelFrom(Rs2Player.getWorldLocation()) > 20){
                    if(Rs2Player.getWorldLocation().distanceTo(safe1) <= Rs2Player.getWorldLocation().distanceTo(safe2)){
                        Rs2Walker.walkTo(safe1, Rs2Player.getWorldLocation().distanceTo(safe1) - (generateRandomNumber(2,5)));
                    }
                    if(Rs2Player.getWorldLocation().distanceTo(safe1) > Rs2Player.getWorldLocation().distanceTo(safe2)){
                        Rs2Walker.walkTo(safe2, Rs2Player.getWorldLocation().distanceTo(safe2) - (generateRandomNumber(2,5)));
                    }
                }
                if(Rs2Pvp.getWildernessLevelFrom(Rs2Player.getWorldLocation()) <= 20) {
                    teleToFerox();
                }
            }
            if(!WeAreInTheCaves()) {
                Microbot.log("Walking and using bank");
                OpenTheInv();
                stopTeleSpam();
                Rs2Bank.walkToBankAndUseBank(BankLocation.FEROX_ENCLAVE);
            }
        } else {
            // we're at the bank and it should be open.
            shouldFlee = false;
            handleBreaks();
            int howtobank;
            howtobank = generateRandomNumber(0,100);
            Microbot.log("Random number: " + howtobank);
            //equipring
            if(howtobank <= 80){
                if(isItTimeToGo() || weHaveLoot()){
                    Microbot.log("We have loot, depositing all");
                    Rs2Bank.depositAll();
                    sleepUntil(()-> Rs2Inventory.isEmpty(), generateRandomNumber(5000,15000));
                }
            }
            howtobank = generateRandomNumber(0,100);
            if(howtobank <= 40){
                if(!equipChargedGloryAtBank()) return;
            }
            howtobank = generateRandomNumber(0,100);
            if(howtobank <= 40){
                if(!equipDuelingRingAtBank()) return;
            }
            howtobank = generateRandomNumber(0,100);
            //bracelet of eth
            if(howtobank <= 40){
                if(Rs2Equipment.get(EquipmentInventorySlot.GLOVES)!=null){
                    if(Rs2Equipment.get(EquipmentInventorySlot.GLOVES).getName().contains("ethereum")){
                        if(Rs2Equipment.get(EquipmentInventorySlot.GLOVES).getId() == ItemID.BRACELET_OF_ETHEREUM_UNCHARGED){
                            Microbot.log("We need to charge our bracelet");
                            if(Rs2Bank.hasItem("Revenant ether") && Rs2Bank.count("Revenant ether") > 100){
                                if(!Rs2Inventory.contains("Revenant ether")){
                                    if(Rs2Bank.withdrawX("Revenant ether", Rs2Random.between(100,300))){
                                        sleepUntil(()-> Rs2Inventory.contains("Revenant ether"), Rs2Random.between(2000,4000));
                                    }
                                }
                            } else {
                                stopOutOfSupplies("your Bracelet of ethereum is uncharged and you have 100 or fewer Revenant ether in your bank", "Put more than 100 Revenant ether in your bank");
                                return;
                            }
                            if(Rs2Inventory.contains("Revenant ether")){
                                if(Rs2Bank.isOpen()){
                                    Rs2Bank.closeBank();
                                    sleepUntil(()-> !Rs2Bank.isOpen(), Rs2Random.between(2000,4000));
                                }
                                if(!Rs2Bank.isOpen()){
                                    if(Rs2Equipment.get(EquipmentInventorySlot.GLOVES)!=null){
                                        //we need to unequip our braclet.
                                        Rs2Equipment.unEquip(EquipmentInventorySlot.GLOVES);
                                        sleepUntil(()-> !Rs2Equipment.isWearing(it->it!=null&&it.getId() == ItemID.BRACELET_OF_ETHEREUM_UNCHARGED), Rs2Random.between(2000,4000));
                                    }
                                    if(Rs2Inventory.contains("Revenant ether") && (Rs2Inventory.contains(ItemID.BRACELET_OF_ETHEREUM) || Rs2Inventory.contains(ItemID.BRACELET_OF_ETHEREUM_UNCHARGED))){
                                        Rs2Inventory.interact("Revenant ether", "use");
                                        Rs2Inventory.interact(it->it!=null&&it.getName().contains("ethereum"), "use");
                                        sleepUntil(()-> !Rs2Inventory.contains("Revenant ether"), Rs2Random.between(2000,4000));
                                    }
                                    if(!Rs2Inventory.contains("Revenant ether") && (Rs2Inventory.contains(ItemID.BRACELET_OF_ETHEREUM))){
                                        Rs2Inventory.interact(it->it!=null&&it.getId() == ItemID.BRACELET_OF_ETHEREUM, "Wear");
                                        sleepUntil(()-> Rs2Equipment.isWearing(it->it!=null&&it.getId() == ItemID.BRACELET_OF_ETHEREUM), Rs2Random.between(2000,4000));
                                    }
                                }
                            }
                        }
                    }
                }
            }

            howtobank = generateRandomNumber(0,100);
            //equip arrows
            if(howtobank <= 60){
                Microbot.log("Grabbing ammo");
                if(Rs2Equipment.get(EquipmentInventorySlot.AMMO) == null || Rs2Equipment.get(EquipmentInventorySlot.AMMO).getQuantity() < LowOnArrowsCount){
                    if(Rs2Bank.count(selectedArrow)>100){
                        if(!Rs2Inventory.contains(selectedArrow)){
                            int min = 250;
                            int max = 300;
                            if(selectedArrow == ItemID.BOLT_RACK){
                                min = 600;
                                max = 700;
                                if(Rs2Equipment.get(EquipmentInventorySlot.WEAPON).getId() == ItemID.KARILS_CROSSBOW_25){
                                    stopOutOfSupplies("your Karil's crossbow has 25 charges left", "Wield a fresh Karil's crossbow");
                                    return;
                                }
                            }
                            int amt = (generateRandomNumber(min,max));
                            if(Rs2Bank.withdrawX(selectedArrow, amt)){
                                sleepUntil(()-> Rs2Inventory.contains(selectedArrow), generateRandomNumber(5000,15000));
                            }
                        }
                    } else {
                        stopOutOfSupplies("100 or fewer of your selected ammo in your bank", "Put more than 100 of your selected ammo in your bank");
                        return;
                    }
                    if(Rs2Inventory.contains(selectedArrow)){
                        if(Rs2Inventory.interact(selectedArrow, "Wield")){
                            sleepUntil(()-> hasEquippedAmmoAbove(50), generateRandomNumber(5000,15000));
                        }
                    }
                }
            }

            howtobank = generateRandomNumber(0,100);
            //equip arrows
            if(selectedRev.contains("knight")) {
                if (howtobank <= 80) {
                    Microbot.log("Grabbing rev cave teles");
                    if (!Rs2Inventory.contains("Revenant cave teleport")) {
                        if (Rs2Bank.count("Revenant cave teleport") > 5) {
                            if (Rs2Bank.withdrawX("Revenant cave teleport", Rs2Random.between(2,5))) {
                                sleepUntil(() -> Rs2Inventory.contains("Revenant cave teleport"), generateRandomNumber(5000, 15000));
                            }
                        } else {
                            stopOutOfSupplies("5 or fewer Revenant cave teleports in your bank", "Put more than 5 Revenant cave teleports in your bank");
                            return;
                        }
                    }
                }
            }

            howtobank = generateRandomNumber(0,100);
            //get stamina pot
            if(howtobank <= 40){
                Microbot.log("Withdrawing Stamina potion");
                if(!Rs2Inventory.contains(it->it!=null&&it.getName().contains("Stamina"))){
                    if(!withdrawPotion(1, "no Stamina potion(4), (3) or (2) in your bank", "Put Stamina potions in your bank", STAMINA_DOSES)) return;
                }
            }
            howtobank = generateRandomNumber(0,100);

            if(howtobank <= 40){
                Microbot.log("Withdrawing Ranging potion");
                if(!Rs2Inventory.contains(it->it!=null&&it.getName().contains("Ranging"))){
                    if(!withdrawPotion(2, "no Ranging potion(4) or (3) in your bank", "Put Ranging potions in your bank", RANGING_DOSES)) return;
                }
            }
            howtobank = generateRandomNumber(0,100);

            if(howtobank <= 40){
                Microbot.log("Withdrawing Sharks");
                if(Rs2Inventory.count(ItemID.SHARK) < 10){
                    if(Rs2Bank.count(ItemID.SHARK) > 9){
                        if(!Rs2Inventory.contains(ItemID.SHARK)||Rs2Inventory.count(ItemID.SHARK) < 10){
                            if(Rs2Bank.withdrawX(ItemID.SHARK,(10-Rs2Inventory.count(ItemID.SHARK)))) {
                                sleepUntil(() -> Rs2Inventory.count(ItemID.SHARK) >= 10, generateRandomNumber(5000, 15000));
                            }
                        }
                    } else {
                        stopOutOfSupplies("fewer than 10 Sharks in your bank", "Put at least 10 Sharks in your bank");
                        return;
                    }
                }
            }
            howtobank = generateRandomNumber(0,100);

        }
    }
    boolean equipDuelingRingAtBank(){
        return wearFromBank(EquipmentInventorySlot.RING, revKillerScript::hasDuelingTeleport, revKillerScript::isChargedDuelingRing,
                "a Ring of dueling", NO_DUELING_RING_MESSAGE, NO_DUELING_RING_POPUP);
    }

    boolean equipChargedGloryAtBank(){
        return wearFromBank(EquipmentInventorySlot.AMULET, revKillerScript::hasGloryTeleport, revKillerScript::isChargedGlory,
                "a charged Amulet of glory", NO_GLORY_MESSAGE, NO_GLORY_POPUP);
    }

    private boolean wearFromBank(EquipmentInventorySlot slot, BooleanSupplier alreadyWorn, Predicate<Rs2ItemModel> bankItem, String requirement, String stopMessage, String stopPopup){
        if(alreadyWorn.getAsBoolean()) return true;
        Microbot.log("Getting " + requirement);
        Rs2ItemModel wornItem = Rs2Equipment.get(slot);
        if(!Rs2Inventory.contains(bankItem)){
            if(Rs2Bank.get(bankItem) == null){
                stopWithReason(stopMessage, stopPopup);
                return false;
            }
            if(Rs2Bank.withdrawX(bankItem, 1)){
                sleepUntil(()-> Rs2Inventory.contains(bankItem), generateRandomNumber(5000,15000));
            }
        }
        if(Rs2Inventory.contains(bankItem)){
            if(Rs2Inventory.interact(bankItem, "Wear")){
                sleepUntil(alreadyWorn, generateRandomNumber(5000,15000));
            }
        }
        if(wornItem != null && alreadyWorn.getAsBoolean() && Rs2Inventory.contains(wornItem.getId())){
            if(Rs2Bank.depositOne(wornItem.getId())){
                sleepUntil(()-> !Rs2Inventory.contains(wornItem.getId()), generateRandomNumber(5000,15000));
                Microbot.log("Swapped your " + wornItem.getName() + " for the " + equippedName(slot) + " from your bank. Your " + wornItem.getName()
                        + " is in your bank. The plugin needs " + requirement + " to teleport out of the caves.");
            }
        }
        return true;
    }

    static Rs2ItemModel firstStockedDose(Stream<Rs2ItemModel> bankItems, List<String> doses){
        List<Rs2ItemModel> stocked = bankItems
                .filter(it -> it != null && it.getName() != null && it.getQuantity() > 0)
                .collect(Collectors.toList());
        for(String dose : doses){
            for(Rs2ItemModel item : stocked){
                if(item.getName().equalsIgnoreCase(dose)) return item;
            }
        }
        return null;
    }

    private boolean withdrawPotion(int amount, String outOfStockReason, String outOfStockFix, List<String> doses){
        Rs2ItemModel dose = firstStockedDose(Rs2Bank.getAll(), doses);
        if(dose == null){
            stopOutOfSupplies(outOfStockReason, outOfStockFix);
            return false;
        }
        if(Rs2Inventory.isFull()){
            if(!loggedFullInventory){
                loggedFullInventory = true;
                Microbot.log("Your inventory is full, so the plugin will bank it before taking out a " + dose.getName() + ".");
            }
            return true;
        }
        boolean clicked = Rs2Bank.withdrawX(dose.getId(), amount);
        if(clicked && sleepUntil(()-> Rs2Inventory.contains(dose.getId()), generateRandomNumber(5000,15000))) return true;
        failedPotionWithdrawals++;
        log.debug("Potion withdraw failed: {} id={} bankQuantity={} amount={} clicked={} try={}/{}", dose.getName(), dose.getId(), dose.getQuantity(), amount, clicked,
                failedPotionWithdrawals, MAX_FAILED_POTION_WITHDRAWALS);
        if(failedPotionWithdrawals >= MAX_FAILED_POTION_WITHDRAWALS){
            failedPotionWithdrawals = 0;
            stopWithReason("Revenant Killer stopped: could not withdraw " + dose.getName() + " from your bank after " + MAX_FAILED_POTION_WITHDRAWALS
                            + " tries. Take a " + dose.getName() + " out of your bank by hand and start the plugin again.",
                    "<html>Revenant Killer stopped: could not withdraw " + dose.getName() + " from your bank after " + MAX_FAILED_POTION_WITHDRAWALS
                            + " tries.<br>Take a " + dose.getName() + " out of your bank by hand and start the plugin again.</html>");
            return false;
        }
        Microbot.log("Could not take a " + dose.getName() + " out of your bank (you have " + dose.getQuantity() + "), trying again ("
                + failedPotionWithdrawals + " of " + MAX_FAILED_POTION_WITHDRAWALS + ")");
        return true;
    }

    private void stopWithReason(String message, String popup){
        Microbot.log(message);
        Microbot.stopPlugin(revKillerPlugin.class);
        Microbot.showMessage(popup);
    }

    private void stopOutOfSupplies(String reason, String fix){
        stopWithReason("Revenant Killer stopped: " + reason + ". " + fix + " and start the plugin again.",
                "<html>Revenant Killer stopped: " + reason + ".<br>" + fix + " and start the plugin again.</html>");
    }

    public int generateRandomNumber(int min, int max) {
        return Rs2Random.nextInt(min, max, 1000, true);
    }
    private boolean weHaveLoot(){

        if(Rs2Inventory.contains(it->it!=null&&it.getName().contains("Blighted"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("rune"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("seed"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("dragon"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("logs"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("bar"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("runite"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("bolt tips"))){
            return true;
        }

        if(Rs2Inventory.contains(it->it!=null&&it.getName().toLowerCase().contains("battlestaff"))){
            return true;
        }

        return false;
    }
    public boolean isItTimeToGo(){
        long value = 0;
        List<Rs2ItemModel> ItemsInInventory = Rs2Inventory.items().collect(Collectors.toList());
        int io = 0;

        for (Rs2ItemModel item : ItemsInInventory) {
            io++;
            if(io > 50) break;

            if(item!=null){
                value+=item.getPrice();
            }
        }

        if(value>=config.leaveAtValue()){
            Microbot.log("We have enough loot");
            return true;
        }
        if(Rs2Inventory.isFull()){
            Microbot.log("We have enough loot");
            return true;
        }
        if(timeToBreak()){
            Microbot.log("It's time to break");
            return true;
        }
        Microbot.log("We have "+value+" worth of loot");
        return false;
    }

    public boolean areWeEquipped() {

    if (Rs2Equipment.get(EquipmentInventorySlot.AMMO) == null) {
        Microbot.log("We have no ammo!");
        return false;
    }

    if (Rs2Equipment.get(EquipmentInventorySlot.AMMO).getQuantity() < LowOnArrowsCount) {
        Microbot.log("We don't have enough ammo!");
        return false;
    }

    if (!Rs2Inventory.contains(it -> it != null && it.getName().contains("Stamina"))) {
        Microbot.log("We have no stam!");
        return false;
    }

    if (!Rs2Inventory.contains(it -> it != null && it.getName().contains("Ranging"))) {
        Microbot.log("We have no Ranging potion!");
        return false;
    }

    if (!Rs2Inventory.contains(ItemID.SHARK)) {
        Microbot.log("We're out of sharks!");
        return false;
    }

    if (Rs2Inventory.count(ItemID.SHARK) < 2) {
        Microbot.log("We have less than 2 sharks!");
        return false;
    }

    if (Rs2Equipment.get(EquipmentInventorySlot.RING) == null) {
        Microbot.log("ring is null");
        return false;
    }

    if (!hasDuelingTeleport()) {
        Microbot.log("We don't have our ring of dueling");
        return false;
    }

    if(timeToBreak()){
        Microbot.log("It's time to break");
        return false;
    }

    if (isItTimeToGo()) {
        Microbot.log("We have too much loot! Banking");
        return false;
    }

    if (Rs2Equipment.get(EquipmentInventorySlot.AMULET) == null) {
        Microbot.log("amulet is null");
        return false;
    }

    if (!hasGloryTeleport()) {
        Microbot.log("amulet is not charged");
        return false;
    }

    if(Rs2Equipment.get(EquipmentInventorySlot.GLOVES)!=null) {
        if (Rs2Equipment.get(EquipmentInventorySlot.GLOVES).getName().contains("ethereum")) {
            if (Rs2Equipment.get(EquipmentInventorySlot.GLOVES).getId() == ItemID.BRACELET_OF_ETHEREUM_UNCHARGED) {
                Microbot.log("Our bracelet doesn't have enough charges.");
                return false;
            }
        }
    }

    Microbot.log("We're fully equipped and ready to go.");
    return true;

    }


    public boolean isPkerAround(){

        if(!Microbot.isLoggedIn()){
            return false;
        }

        if(!Rs2Pvp.isInWilderness()){
            return false;
        }

        if(Microbot.getClient().getLocalPlayer() == null){
            return false;
        }

        List<Rs2PlayerModel> playerlist = new ArrayList<Rs2PlayerModel>();
        playerlist.addAll(Rs2Player.getPlayersInCombatLevelRange());
        if(playerlist.isEmpty()) return false;

        List<String> weapons = Arrays.asList(
                "staff", "shadow", "wand", "sceptre", "ballista", "eye of ayak",
                "dragon dagger", "dragon claws", "burning claws", "dragon knife", "eclipse atlatl", "dark bow"
        );

        List<String> chestArmors = Arrays.asList(
                "xerician", "mystic robe top", "infinity top", "enchanted top", "dagon'hai", "ahrim's robetop", "blue moon chestplate",
                "ancestral robe top", "virtus robe top", "zamorak monk top", "ghostly robe", "elder chaos top"
        );

        for (Rs2PlayerModel player : playerlist) {
            Microbot.log("There may be a pker around us "+player.getName());

            String NameOfPlayersWeapon = "Unknown";
            String nameOfPlayersChestPiece = "Unknown";

            if(Rs2Player.getPlayerEquipmentNames(player).get(KitType.WEAPON) != null) {
                NameOfPlayersWeapon = Rs2Player.getPlayerEquipmentNames(player).get(KitType.WEAPON);
            }

            if(Rs2Player.getPlayerEquipmentNames(player).get(KitType.TORSO) != null){
                nameOfPlayersChestPiece = Rs2Player.getPlayerEquipmentNames(player).get(KitType.TORSO);
            }

            if(NameOfPlayersWeapon.equals("Unknown") && nameOfPlayersChestPiece.equals("Unknown")){
                continue;
            }

            String lowercaseWeapon = NameOfPlayersWeapon.toLowerCase();
            String lowercaseChestPiece = nameOfPlayersChestPiece.toLowerCase();

            Microbot.log("They have a "+NameOfPlayersWeapon);
            Microbot.log("They're wearing a' "+nameOfPlayersChestPiece);

            for (String weapon : weapons) {
                if (lowercaseWeapon.contains(weapon) || lowercaseWeapon.equals(weapon)) {
                    Microbot.log("This player is wielding a " + NameOfPlayersWeapon + " which is used to pk so we're outy.");
                    return true;
                }
            }

            for (String chestArmor : chestArmors) {
                if (lowercaseChestPiece.contains(chestArmor) || lowercaseChestPiece.equals(chestArmor)) {
                    Microbot.log("This player is wielding a " + nameOfPlayersChestPiece + " which is used to pk so we're outy.");
                    return true;
                }
            }


            Actor interacting = player.getInteracting();
            if (interacting != null && interacting == Microbot.getClient().getLocalPlayer()) {
                Microbot.log(player.getName() + " is attacking us");
                return true;
            }

        }
        return false;
    }

    static boolean hasDuelingTeleport() {
        return isChargedDuelingRing(Rs2Equipment.get(EquipmentInventorySlot.RING));
    }

    static boolean isChargedDuelingRing(Rs2ItemModel ring) {
        return ring != null && ring.getName() != null && ring.getName().toLowerCase().matches("ring of dueling\\s?\\(\\d\\)");
    }

    static boolean hasGloryTeleport() {
        return isChargedGlory(Rs2Equipment.get(EquipmentInventorySlot.AMULET));
    }

    static boolean isChargedGlory(Rs2ItemModel amulet) {
        if (amulet == null || amulet.getName() == null) return false;
        String name = amulet.getName().toLowerCase();
        return name.equals("amulet of eternal glory") || name.matches("amulet of glory\\s?\\(t?\\d\\)");
    }

    void fleeOnFootIfStillInCaves(String failedTeleportItem) {
        if (!isRunning() || !shouldFlee || weDied || !WeAreInTheCaves()) return;
        if (Rs2Player.isTeleBlocked()) {
            Microbot.log("We're teleblocked! Attempting to run to the bank");
        } else if (failedTeleportItem != null) {
            Microbot.log("Teleport with " + failedTeleportItem + " failed " + MAX_FLEE_TELEPORT_ATTEMPTS + " times, running to Ferox Enclave on foot.");
        } else {
            Microbot.log(noChargedTeleportMessage(wildernessLevel()));
        }
        Rs2Walker.walkTo(BankLocation.FEROX_ENCLAVE.getWorldPoint());
        Rs2Walker.setTarget(null);
    }

    static String noChargedTeleportMessage(int wildernessLevel) {
        if (wildernessLevel > 20 && wildernessLevel <= 30) {
            return "No charged Amulet of glory equipped, running to Ferox Enclave on foot. Wear a charged Amulet of glory to teleport out of the caves.";
        }
        if (wildernessLevel < 20) {
            return "No charged Ring of dueling equipped, running to Ferox Enclave on foot. Wear a Ring of dueling to teleport out of the caves.";
        }
        return "No charged Ring of dueling or Amulet of glory equipped, running to Ferox Enclave on foot. Wear a Ring of dueling (and a charged glory) to teleport out of the caves.";
    }

    private static String equippedName(EquipmentInventorySlot slot) {
        Rs2ItemModel item = Rs2Equipment.get(slot);
        return item != null ? item.getName() : null;
    }

    static boolean hasEquippedAmmoAbove(int quantity) {
        Rs2ItemModel ammo = Rs2Equipment.get(EquipmentInventorySlot.AMMO);
        return ammo != null && ammo.getQuantity() > quantity;
    }
}
