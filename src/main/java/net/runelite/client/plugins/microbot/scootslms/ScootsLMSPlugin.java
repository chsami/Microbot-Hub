package net.runelite.client.plugins.microbot.scootslms;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.runelite.api.InventoryID;
import net.runelite.api.VarPlayer;
import net.runelite.api.VarClientInt;
import net.runelite.api.Prayer;
import net.runelite.api.GraphicID;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.events.GraphicChanged;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.Tile;
import net.runelite.api.TileItem;
import net.runelite.api.GameObject;
import net.runelite.api.TileObject;
import net.runelite.api.ObjectComposition;
import java.awt.Shape;
import net.runelite.api.events.AnimationChanged;
import java.util.Map;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetInfo;
import java.awt.Rectangle;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.HeadIcon;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.api.Point;
import net.runelite.api.Skill;
import net.runelite.api.Varbits;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.kit.KitType;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;

import javax.swing.SwingUtilities;
import java.awt.Canvas;
import java.awt.Insets;
import java.awt.Window;
import java.awt.IllegalComponentStateException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

@Slf4j
@PluginDescriptor(
        name = "Scoots LMS",
        enabledByDefault = false,
        disableOnStartUp = true,
        version = ScootsLMSPlugin.version,
        minClientVersion = "2.6.66",
        isExternal = true,
        authors = {"Scoots"},
        description = "Tick-aware Last Man Standing combat, cover movement, crate upgrades and local fight reports (Windows + Python 3.10+).",
        tags = {"lms", "pvp", "bridge"}
)
public class ScootsLMSPlugin extends Plugin
{
    public static final String version = "1.0.0";
    static boolean activeLmsMatch(boolean instanced, int inGame) {
        return instanced && inGame > 0;
    }
    @Inject
    private Client client;

    @Inject
    private ItemManager itemManager;
    @Inject private net.runelite.client.ui.overlay.infobox.InfoBoxManager infoBoxManager;

    @Inject private net.runelite.client.ui.overlay.OverlayManager overlayManager;
    @Inject private ScootsLMSOverlay companionOverlay;

    private final java.nio.file.Path projectRoot = ScootsRuntime.root();
    private volatile JsonObject latestSnapshot;
    private final FogSceneMemory fogSceneMemory=new FogSceneMemory();
    private final FogCommittedRoute fogCommittedRoute=new FogCommittedRoute();
    private MicrobotInputServer inputServer;
    private AgentServerRoutes agentRoutes;
    private Process controllerProcess;
    @Inject private net.runelite.client.input.KeyManager keyManager;
    private boolean f8Down;
    private final net.runelite.client.input.KeyListener hotkey=new net.runelite.client.input.KeyListener(){
        public void keyPressed(java.awt.event.KeyEvent e){if(e.getKeyCode()==java.awt.event.KeyEvent.VK_F8&&!f8Down){f8Down=true;if(inputServer!=null)inputServer.toggle();e.consume();}}
        public void keyReleased(java.awt.event.KeyEvent e){if(e.getKeyCode()==java.awt.event.KeyEvent.VK_F8){f8Down=false;e.consume();}}
        public void keyTyped(java.awt.event.KeyEvent e){}
        public void focusLost(){f8Down=false;}
    };

    private boolean firstTickLogged = false;
    private boolean firstWriteLogged = false;

    @Override
    protected void startUp() throws Exception
    {
        ScootsRuntime.prepare(projectRoot);
        inputServer=new MicrobotInputServer(client,()->latestSnapshot,projectRoot.resolve("runtime"));
        combatFeedback.clear();playerActions.clear();inputServer.setAttackObserver(combatFeedback::submitted);
        inputServer.setAttackIntentObserver((name,index)->playerActions.intent(name,index,client.getTickCount()));
        inputServer.setAttackAvailability(candidate->targetAvailable(candidate,client.getLocalPlayer()));
        inputServer.start();
        agentRoutes=new AgentServerRoutes(scenePluginManager,()->latestSnapshot,inputServer);
        agentRoutes.start();
        keyManager.registerKeyListener(hotkey);
        companionOverlay.start();
        overlayManager.add(companionOverlay);
        opponentTileOverlay.target(()->trackedOpponent);opponentTileOverlay.scene(()->latestSnapshot,()->companionOverlay.sceneModel());overlayManager.add(opponentTileOverlay);
        fogTravelTarget.reset();fogPartialTarget.reset();
        enemyStaffAttack.clear();staffEvidenceActor=null;
        enemyCastEvidence.clear();castEvidenceActor=null;
        lmsRewardPoints=null;pointsAccountHash=Long.MIN_VALUE;pointsVerified=false;pointsWasInMatch=false;
        pointsAwardedForMatch=false;pointsReliableBeforeMatch=false;pointsMatchRecentUntil=-1;
        lastGameBridge = null;
        lastMenuOpen = false;
        freezes.clear();
        otherCombatUntil.clear();
        trackedOpponent = null;
        lockedOpponentName=null;opponentMissingSince=-1;
        lastCombatTick = -100000;
        lastKeyCount=0;postKillLootUntil=0;lootReadyTick=0;
        lastLootKillCount=0;
        awaitingKillKey=false;killKeyWaitUntil=0;
        lastFogDamageCount=0;fogDamageUntil=0;lastFogHp=0;
        attackAnimationMillis = 0;
        observedAttackIntervalMillis = 0;
        observedAttackTick=-1;gameTickMillis=0;
        localAnimationMillis=0;localAnimationId=-1;localAnimationTarget="None";
        firstTickLogged = false;
        firstWriteLogged = false;
        try{controllerProcess=MicrobotControllerLauncher.start(projectRoot);}
        catch(Exception exception){
            keyManager.unregisterKeyListener(hotkey);agentRoutes.stop();inputServer.stop();overlayManager.remove(companionOverlay);
        overlayManager.remove(opponentTileOverlay);companionOverlay.stop();
            throw exception;
        }
        log.info("[LMS BRIDGE v3] Plugin started; control_version=2; potion_version=1; state served at Agent Server {} (fallback: loopback /state); gameState={}", AgentServerRoutes.STATE_PATH, client.getGameState());
    }

    private void syncGroundLabels(boolean active){
        if(active){
            for(net.runelite.client.ui.overlay.Overlay overlay:new java.util.ArrayList<>(overlayManager.getOverlays()))
                if(overlay.getClass().getName().equals("net.runelite.client.plugins.grounditems.GroundItemsOverlay")){
                    hiddenGroundOverlays.add(overlay);overlayManager.remove(overlay);
                }
        }else if(!hiddenGroundOverlays.isEmpty()){
            boolean enabled=scenePluginManager.getPlugins().stream().anyMatch(plugin->plugin.getClass().getName().equals("net.runelite.client.plugins.grounditems.GroundItemsPlugin")&&scenePluginManager.isPluginEnabled(plugin));
            if(enabled)for(net.runelite.client.ui.overlay.Overlay overlay:hiddenGroundOverlays)overlayManager.add(overlay);
            hiddenGroundOverlays.clear();
        }
    }
    @Subscribe public void onGameStateChanged(net.runelite.api.events.GameStateChanged event){
        log.info("[LMS CONNECTION] at_ms={} process_id={} game_state={} game_tick={}", System.currentTimeMillis(), ProcessHandle.current().pid(), event.getGameState(), client.getTickCount());
        if(event.getGameState()!=GameState.LOGGED_IN)syncGroundLabels(false);
    }

    @Override
    protected void shutDown()
    {
        syncGroundLabels(false);
        keyManager.unregisterKeyListener(hotkey);
        if(agentRoutes!=null)agentRoutes.stop();
        if(inputServer!=null)inputServer.stop();
        if(controllerProcess!=null&&controllerProcess.isAlive())controllerProcess.destroy();
        overlayManager.remove(companionOverlay);
        overlayManager.remove(opponentTileOverlay);
        companionOverlay.stop();
        log.info("[LMS BRIDGE v2] Plugin stopped");
    }

    private JsonObject lastGameBridge;
    private boolean lastMenuOpen;
    private long lastMenuPublishMillis;
    private int lastControlSignature;
    private final PlayerActionEvidence playerActions=new PlayerActionEvidence();
    @Inject private OpponentTileOverlay opponentTileOverlay;
    @Inject private net.runelite.client.plugins.PluginManager scenePluginManager;
    private final Set<net.runelite.client.ui.overlay.Overlay> hiddenGroundOverlays=new java.util.LinkedHashSet<>();
    private Player trackedOpponent;
    private int lastKeyCount=0,postKillLootUntil=0,lootReadyTick=0,lastLootKillCount=0;
    private boolean awaitingKillKey;
    private int killKeyWaitUntil;
    private int lastFogDamageCount,fogDamageUntil,lastFogHp;
    private int lastCombatTick = -100000;
    private final EnemyStaffAttack enemyStaffAttack=new EnemyStaffAttack();
    private final EnemyCastEvidence enemyCastEvidence=new EnemyCastEvidence();
    private Actor castEvidenceActor;
    private Actor staffEvidenceActor;
    private final FogTravelTarget fogTravelTarget=new FogTravelTarget();
    private final FogPartialTarget fogPartialTarget=new FogPartialTarget();
    private Integer lmsRewardPoints;
    private long pointsAccountHash=Long.MIN_VALUE;
    private boolean pointsVerified=false,pointsWasInMatch=false;
    private boolean pointsAwardedForMatch=false,pointsReliableBeforeMatch=false;
    private int pointsMatchRecentUntil=-1;
    private long localAnimationMillis=0;
    private int localAnimationId=-1;
    private String localAnimationTarget="None";
    private long attackAnimationMillis = 0;
    private int observedAttackIntervalMillis = 0;
    private int observedAttackAnimationId=-1;
    private int observedAttackTick=-1;
    private long gameTickMillis=0;
    private long outgoingDamageTotal, outgoingHitsplatsTotal, outgoingZeroHitsplatsTotal, incomingDamageTotal;

    static boolean directDamageHitsplat(int type)
    {
        switch (type)
        {
            case net.runelite.api.HitsplatID.DAMAGE_ME: case net.runelite.api.HitsplatID.DAMAGE_OTHER:
            case net.runelite.api.HitsplatID.DAMAGE_ME_CYAN: case net.runelite.api.HitsplatID.DAMAGE_OTHER_CYAN:
            case net.runelite.api.HitsplatID.DAMAGE_ME_ORANGE: case net.runelite.api.HitsplatID.DAMAGE_OTHER_ORANGE:
            case net.runelite.api.HitsplatID.DAMAGE_ME_YELLOW: case net.runelite.api.HitsplatID.DAMAGE_OTHER_YELLOW:
            case net.runelite.api.HitsplatID.DAMAGE_ME_WHITE: case net.runelite.api.HitsplatID.DAMAGE_OTHER_WHITE:
            case net.runelite.api.HitsplatID.DAMAGE_MAX_ME: case net.runelite.api.HitsplatID.DAMAGE_MAX_ME_CYAN:
            case net.runelite.api.HitsplatID.DAMAGE_MAX_ME_ORANGE: case net.runelite.api.HitsplatID.DAMAGE_MAX_ME_YELLOW:
            case net.runelite.api.HitsplatID.DAMAGE_MAX_ME_WHITE: return true;
            default: return false;
        }
    }

    @Subscribe
    public void onHitsplatApplied(net.runelite.api.events.HitsplatApplied event)
    {
        net.runelite.api.Hitsplat hit=event.getHitsplat();
        if (hit==null || hit.getAmount()<0) return;
        boolean damage=directDamageHitsplat(hit.getHitsplatType());
        if (event.getActor()==client.getLocalPlayer() && damage) incomingDamageTotal+=hit.getAmount();
        if (event.getActor()!=trackedOpponent || !hit.isMine()) return;
        if (damage || hit.getHitsplatType()==net.runelite.api.HitsplatID.BLOCK_ME)
        {
            outgoingDamageTotal+=hit.getAmount();outgoingHitsplatsTotal++;
            if (hit.getAmount()==0) outgoingZeroHitsplatsTotal++;
        }
    }
    private String attackAnimationTarget = "None";
    private final Map<Actor, FreezeEstimate> freezes = new IdentityHashMap<>();
    private static class FreezeEstimate
    {
        final WorldPoint origin;
        final int until;
        FreezeEstimate(WorldPoint origin, int until) { this.origin = origin; this.until = until; }
    }

    private int countdownTicks = 0;
    private String lastTargetName = "None";
    private int targetHoldTicks = 0;
    private String lockedOpponentName;
    private int opponentMissingSince = -1;
    private final CombatFeedback combatFeedback=new CombatFeedback();
    private final Map<Player,Integer> otherCombatUntil=new IdentityHashMap<>();

    @Subscribe
    public void onChatMessage(ChatMessage event)
    {
        String msg = event.getMessage();
        boolean serverPointsMessage=event.getType()==net.runelite.api.ChatMessageType.GAMEMESSAGE
                || event.getType()==net.runelite.api.ChatMessageType.SPAM
                || event.getType()==net.runelite.api.ChatMessageType.MESBOX;
        if(serverPointsMessage && client.getGameState()==GameState.LOGGED_IN
                && client.getAccountHash()==pointsAccountHash && client.getTickCount()<=pointsMatchRecentUntil){
            Integer total=LMSRewardPoints.chatTotal(msg);
            Integer award=LMSRewardPoints.award(msg);
            if(total!=null){
                lmsRewardPoints=total;pointsVerified=true;pointsAwardedForMatch=true;
                log.info("[LMS POINTS] Game reported total {}",total);
            } else if(award!=null && lmsRewardPoints!=null && !pointsAwardedForMatch){
                lmsRewardPoints=Math.addExact(lmsRewardPoints,award);
                pointsAwardedForMatch=true;pointsVerified=pointsReliableBeforeMatch;
                log.info("[LMS POINTS] Game reported award {}; tracked balance {}",award,lmsRewardPoints);
            }
            if(msg!=null && msg.toLowerCase(java.util.Locale.ROOT).contains("point"))
                log.info("[LMS POINTS MESSAGE] type={} text={} baseline={} verified={}",event.getType(),
                        msg.replaceAll("<[^>]*>"," ").replaceAll("[\\r\\n]"," "),lmsRewardPoints,pointsVerified);
        }
        if(serverPointsMessage&&trackedOpponent!=null&&combatFeedback.observe(msg,client.getTickCount())){
            lastControlSignature=Integer.MIN_VALUE;
            log.info("[LMS COMBAT FEEDBACK] {}",msg);
        }
        String clean=msg==null?"":msg.replaceAll("<[^>]*>"," ").toLowerCase(java.util.Locale.ROOT);
        if (clean.contains("you have been frozen") || clean.contains("a magical force stops you from moving"))
        {
            Player local = client.getLocalPlayer();
            if (local != null && freezeRemaining(local)==0)
                freezes.put(local,new FreezeEstimate(local.getWorldLocation(),client.getTickCount()+32));
        }
        if (msg != null && msg.contains("The fight for survival has begun!"))
            countdownTicks = 0;
        if (msg != null && (msg.contains("The match will begin in") || msg.contains("ten seconds")))
        {
            countdownTicks = 17;
        }
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        gameTickMillis=System.currentTimeMillis();
        trackedOpponent = null;
        if (!firstTickLogged)
        {
            firstTickLogged = true;
            log.info("[LMS BRIDGE v2] First game tick received; gameState={}", client.getGameState());
        }
        if (client.getGameState() != GameState.LOGGED_IN)
        {
            writeBridge("None", "WAITING", -1, -1, false, "NONE", "NONE", "NONE", 99, 99, 99, 100, 99);
            return;
        }

        Player local = client.getLocalPlayer();
        if (local == null)
        {
            writeBridge("None", "WAITING", -1, -1, false, "NONE", "NONE", "NONE", 99, 99, 99, 100, 99);
            return;
        }

        boolean inInstance = client.isInInstancedRegion();
        syncGroundLabels(inInstance&&client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_INGAME)>0);
        int fogDamage=inInstance?client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_FOG_DAMAGECOUNT):0;
        int fogHp=client.getBoostedSkillLevel(Skill.HITPOINTS);
        if(fogDamage>lastFogDamageCount||(fogDamage>0&&fogHp<lastFogHp))fogDamageUntil=client.getTickCount()+4;
        if(!inInstance||fogDamage==0)fogDamageUntil=0;
        lastFogDamageCount=fogDamage;lastFogHp=fogHp;
        int keys=lmsKeyCount();
        int matchKills=client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_KILLCOUNT);
        if (inInstance && killLootConfirmed(keys,lastKeyCount,matchKills,lastLootKillCount))
        {
            awaitingKillKey=matchKills>lastLootKillCount&&keys==0;
            killKeyWaitUntil=client.getTickCount()+3;
            observedAttackTick=-1;
            lockedOpponentName=null;opponentMissingSince=-1;
            lastTargetName="None";targetHoldTicks=0;lastCombatTick=-100000;
            postKillLootUntil=client.getTickCount()+50;
            lootReadyTick=client.getTickCount();
        }
        if(inInstance&&keys<lastKeyCount&&client.getBoostedSkillLevel(Skill.HITPOINTS)>0)postKillLootUntil=client.getTickCount()+20;
        if(keys>0||!inInstance||client.getTickCount()>=killKeyWaitUntil)awaitingKillKey=false;
        lastLootKillCount=inInstance?matchKills:0;
        lastKeyCount=inInstance?keys:0;
        if (!inInstance) postKillLootUntil=0;
        String overhead = local.getOverheadText();
        if (inInstance && overhead != null)
        {
            String clean = overhead.replaceAll("<[^>]*>", "").trim();
            if (clean.matches("[0-9]{1,2}\\.{2,3}"))
            {
                int seconds = Integer.parseInt(clean.replace(".", ""));
                if (seconds >= 1 && seconds <= 12)
                    countdownTicks = Math.max(countdownTicks, (int) Math.ceil(seconds / 0.6));
            }
            else if ("GO!".equalsIgnoreCase(clean)) countdownTicks = 0;
        }
        boolean inPvpArea = client.getVarbitValue(Varbits.PVP_SPEC_ORB) == 1
                || client.getVarbitValue(Varbits.IN_WILDERNESS) == 1;

        int boostedStr = client.getBoostedSkillLevel(Skill.STRENGTH);
        int boostedRng = client.getBoostedSkillLevel(Skill.RANGED);
        int myHp = client.getBoostedSkillLevel(Skill.HITPOINTS);
        int specEnergy = client.getVarpValue(VarPlayer.SPECIAL_ATTACK_PERCENT) / 10;
        String myPrayer = getActiveProtectionPrayer();

        if (!activeLmsMatch(inInstance, client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_INGAME)))
        {
            countdownTicks = 0;
            lockedOpponentName=null;opponentMissingSince=-1;
            lastTargetName = "None";
            targetHoldTicks = 0;
            otherCombatUntil.clear();
            writeBridge("None", "WAITING", -1, -1, false, "NONE", "NONE", myPrayer, boostedStr, boostedRng, myHp, specEnergy, 99);
            return;
        }

        if (countdownTicks > 0)
        {
            countdownTicks--;
        }

        if (inInstance && countdownTicks == 0 && cratePriority(local,keys))
        {
            writeBridge("None", "LOOTING", -1, -1, false, "NONE", "NONE", myPrayer, boostedStr, boostedRng, myHp, specEnergy, 99);
            return;
        }

        Player target = findBestOpponent(local, inInstance);
        trackOpponent(target);
        int enemyDist = (target != null) ? target.getWorldLocation().distanceTo(local.getWorldLocation()) : 99;

        if (target != null && target.getName() != null)
        {
            lastTargetName = target.getName();
            String enemyStyle = detectEnemyAttackStyle(target);
            String enemyPrayer = detectEnemyOverhead(target);

            LocalPoint lp = target.getLocalLocation();
            if (lp != null)
            {
                Point canvasPt = Perspective.localToCanvas(client, lp, client.getPlane(), 100);
                if (canvasPt != null)
                {
                    int x = canvasPt.getX();
                    int y = canvasPt.getY();

                    // Target points must be inside the 3D viewport, never over inventory or chat.
                    int vx = client.getViewportXOffset();
                    int vy = client.getViewportYOffset();
                    boolean isValidPoint = x >= vx + 4 && x < vx + client.getViewportWidth() - 4
                            && y >= vy + 4 && y < vy + client.getViewportHeight() - 4;

                    String phase = (countdownTicks > 0) ? "COUNTDOWN" : "COMBAT";
                    writeBridge(
                            target.getName(),
                            phase,
                            x,
                            y,
                            isValidPoint,
                            enemyStyle,
                            enemyPrayer,
                            myPrayer,
                            boostedStr,
                            boostedRng,
                            myHp,
                            specEnergy,
                            enemyDist
                    );
                    return;
                }
            }
            // Preserve a known opponent behind the camera so recovery can rotate toward them.
            writeBridge(target.getName(),countdownTicks>0?"COUNTDOWN":"COMBAT",-1,-1,false,
                    enemyStyle,enemyPrayer,myPrayer,boostedStr,boostedRng,myHp,specEnergy,enemyDist);
            return;
        }

        String fallbackPhase = (countdownTicks > 0) ? "COUNTDOWN" : "SEARCHING";
        writeBridge("None", fallbackPhase, -1, -1, false, "NONE", "NONE", myPrayer, boostedStr, boostedRng, myHp, specEnergy, enemyDist);
    }

    private String getActiveProtectionPrayer()
    {
        if (client.getVarbitValue(Varbits.PRAYER_PROTECT_FROM_MAGIC) == 1) return "MAGIC";
        if (client.getVarbitValue(Varbits.PRAYER_PROTECT_FROM_MISSILES) == 1) return "RANGED";
        if (client.getVarbitValue(Varbits.PRAYER_PROTECT_FROM_MELEE) == 1) return "MELEE";
        return "NONE";
    }

    private void trackOpponent(Player target){
        // onGameTick resets the display target before selection; compare the evidence
        // owner instead so a staff melee observation survives subsequent game ticks.
        if(staffEvidenceActor!=null&&target!=staffEvidenceActor){enemyStaffAttack.clear();staffEvidenceActor=null;}
        if(castEvidenceActor!=null&&target!=castEvidenceActor){enemyCastEvidence.clear();castEvidenceActor=null;}
        trackedOpponent=target;
    }

    private String detectEnemyOverhead(Player target)
    {
        HeadIcon icon = target.getOverheadIcon();
        if (icon == null) return "NONE";
        switch (icon)
        {
            case MAGIC: return "MAGIC";
            case RANGED: return "RANGED";
            case MELEE: return "MELEE";
            default: return "NONE";
        }
    }

    private String detectEnemyAttackStyle(Player target)
    {
        PlayerComposition comp = target.getPlayerComposition();
        if (comp == null) return "NONE";
        int weaponId = comp.getEquipmentId(KitType.WEAPON);
        if (weaponId <= 0) return "NONE";
        if(target==castEvidenceActor && enemyCastEvidence.magic(client.getTickCount()))return "MAGIC";
        if(target==staffEvidenceActor)enemyStaffAttack.weaponChanged(weaponId);
        Player local=client.getLocalPlayer();
        if(target==staffEvidenceActor && local!=null
                && "MAGIC".equals(EnemyWeaponStyle.fromName(itemManager.getItemComposition(weaponId).getName()))
                && enemyStaffAttack.melee(weaponId,local.getWorldLocation().distanceTo(target.getWorldLocation()),client.getTickCount()))
            return "MELEE";

        switch (weaponId)
        {
            case 9185: case 11785: case 21902: case 26374: case 19481: case 19478:
            case 11235: case 12765: case 12766: case 12767: case 12768: case 861:
            case 12788: case 12926: case 22634: case 22636: case 868: case 22804:
            return "RANGED";

            case 4675: case 20431: case 4710: case 6914: case 21006: case 11791:
            case 12904: case 22296: case 24422: case 24423: case 24424: case 24425: case 22647:
            return "MAGIC";

            default:
                return EnemyWeaponStyle.fromName(itemManager.getItemComposition(weaponId).getName());
        }
    }

    private boolean targetAvailable(Player candidate,Player local)
    {
        if (candidate==null || local==null || candidate==local || candidate.isDead() || candidate.getHealthRatio()==0) return false;
        // Defend against someone targeting us, even if a third player also targets them.
        if (candidate.getInteracting()==local) { otherCombatUntil.remove(candidate); return true; }
        if(combatFeedback.busy(candidate.getName(),client.getTickCount()))return false;
        boolean busy=false;
        Actor opponent=candidate.getInteracting();
        if (opponent instanceof Player && opponent!=local && !opponent.isDead() && opponent.getHealthRatio()!=0) busy=true;
        for (Player other:client.getPlayers())
            if (other!=null && other!=local && other!=candidate && !other.isDead() && other.getHealthRatio()!=0
                    && other.getInteracting()==candidate) busy=true;
        if (busy) otherCombatUntil.put(candidate,client.getTickCount()+10);
        Integer until=otherCombatUntil.get(candidate);
        if (until!=null && client.getTickCount()<until) return false;
        otherCombatUntil.remove(candidate);
        return true;
    }

    @Subscribe
    public void onMenuOptionClicked(MenuOptionClicked event){
        MenuAction action=event.getMenuAction();
        boolean playerAction=action==MenuAction.WIDGET_TARGET_ON_PLAYER||action==MenuAction.ITEM_USE_ON_PLAYER
            ||(action.getId()>=MenuAction.PLAYER_FIRST_OPTION.getId()&&action.getId()<=MenuAction.PLAYER_EIGHTH_OPTION.getId());
        if(!playerAction)return;
        Player actual=client.getPlayers().stream().filter(p->p!=null&&p.getId()==event.getId()).findFirst().orElse(null);
        playerActions.menu(event.getMenuOption(),event.getMenuTarget(),action.getId(),event.getId(),actual==null?null:actual.getName(),client.getTickCount(),event.isConsumed());
    }

    private void appendTargetAvailability(JsonObject obj)
    {
        obj.addProperty("targeting_version",1);
        obj.addProperty("player_query_version",1);obj.addProperty("menu_action_evidence_version",1);
        obj.addProperty("locked_opponent",lockedOpponentName);obj.addProperty("target_player_index",trackedOpponent==null?-1:trackedOpponent.getId());
        obj.add("player_menu_actions",playerActions.snapshot());
        JsonArray nearby=new JsonArray();Player queryLocal=client.getLocalPlayer();
        if(queryLocal!=null)for(Player candidate:ClientPlayerQueries.players(client)){
            if(candidate==queryLocal||candidate.getName()==null)continue;
            int distance=candidate.getWorldLocation().distanceTo(queryLocal.getWorldLocation());
            if(distance>25&&candidate!=trackedOpponent)continue;
            JsonObject row=new JsonObject();row.addProperty("name",candidate.getName());row.addProperty("index",candidate.getId());row.addProperty("distance",distance);row.addProperty("animation",candidate.getAnimation());row.addProperty("hp_ratio",candidate.getHealthRatio());row.addProperty("hp_scale",candidate.getHealthScale());row.addProperty("dead",candidate.isDead());row.addProperty("overhead",candidate.getOverheadIcon()==null?"NONE":candidate.getOverheadIcon().name());
            Actor interaction=candidate.getInteracting();row.addProperty("interacting",interaction==null?null:interaction.getName());row.addProperty("attacking_local",interaction==queryLocal);row.addProperty("locked",candidate==trackedOpponent);nearby.add(row);
            if(nearby.size()>=32)break;
        }
        obj.add("nearby_players",nearby);
        obj.addProperty("combat_feedback_version",1);obj.remove("combat_feedback");
        JsonObject feedback=combatFeedback.snapshot(client.getTickCount());if(feedback!=null)obj.add("combat_feedback",feedback);
        boolean available=trackedOpponent!=null && obj.has("name") && trackedOpponent.getName()!=null
                && trackedOpponent.getName().equals(obj.get("name").getAsString())
                && targetAvailable(trackedOpponent,client.getLocalPlayer());
        obj.addProperty("target_available",available);
        if (!available && obj.has("valid")) obj.addProperty("valid",false);
    }

    private Player findBestOpponent(Player local, boolean inInstance)
    {
        // An attacker arriving during travel must not wait behind an inactive old lock.
        Player locked=lockedOpponentName==null?null:ClientPlayerQueries.players(client).stream().filter(p->p!=null&&lockedOpponentName.equals(p.getName())).findFirst().orElse(null);
        boolean recentLockedIntent=locked!=null&&playerActions.recent(lockedOpponentName,client.getTickCount())&&!combatFeedback.busy(lockedOpponentName,client.getTickCount());
        boolean currentFight=locked!=null&&!locked.isDead()&&locked.getHealthRatio()!=0
                && (locked.getInteracting()==local||local.getInteracting()==locked||recentLockedIntent);
        if(!currentFight){
            Player incoming=null;int nearest=Integer.MAX_VALUE;
            for(Player candidate:ClientPlayerQueries.players(client))if(candidate!=null&&candidate!=local&&!candidate.isDead()
                    && candidate.getHealthRatio()!=0&&candidate.getInteracting()==local){
                int distance=candidate.getWorldLocation().distanceTo(local.getWorldLocation());
                if(distance<nearest){nearest=distance;incoming=candidate;}
            }
            if(incoming!=null){lockedOpponentName=incoming.getName();lastTargetName=incoming.getName();targetHoldTicks=8;opponentMissingSince=-1;return incoming;}
            if(inInstance&&(hasLmsKey()||awaitingKillKey)&&!activeLockedFight(local))return null;
        }
        if(lockedOpponentName!=null&&combatFeedback.busy(lockedOpponentName,client.getTickCount())){
            Player blocked=ClientPlayerQueries.players(client).stream().filter(p->lockedOpponentName.equals(p.getName())).findFirst().orElse(null);
            if(blocked==null||blocked.getInteracting()!=local){lockedOpponentName=null;lastTargetName="None";targetHoldTicks=0;opponentMissingSince=-1;}
        }
        // Keep identity across camera changes, overlap, and temporary interaction gaps.
        // An unavailable locked opponent blocks acquisition rather than redirecting a click.
        if(lockedOpponentName!=null){
            locked=ClientPlayerQueries.players(client).stream().filter(p->p!=null && lockedOpponentName.equals(p.getName())).findFirst().orElse(null);
            if(locked!=null && (locked.isDead() || locked.getHealthRatio()==0)){
                lockedOpponentName=null;opponentMissingSince=-1;
            }else if(locked!=null && locked.getWorldLocation().distanceTo(local.getWorldLocation())<=20 && targetAvailable(locked,local)){
                opponentMissingSince=-1;return locked;
            }else{
                if(opponentMissingSince<0)opponentMissingSince=client.getTickCount();
                if(client.getTickCount()-opponentMissingSince<20)return null;
                lockedOpponentName=null;opponentMissingSince=-1;
            }
        }
        Actor interacting = local.getInteracting();
        if (interacting instanceof Player)
        {
            Player p = (Player) interacting;
            if (targetAvailable(p,local))
            {
                lastTargetName = p.getName();
                targetHoldTicks = 8;
                lockedOpponentName=p.getName();return p;
            }
        }

        WorldPoint myWp = local.getWorldLocation();
        for (Player p : ClientPlayerQueries.players(client))
        {
            if (p == null || p == local || p.isDead() || p.getHealthRatio() == 0)
            {
                continue;
            }
            if (p.getInteracting() == local)
            {
                lastTargetName = p.getName();
                targetHoldTicks = 8;
                lockedOpponentName=p.getName();return p;
            }
        }

        if (!"None".equals(lastTargetName) && targetHoldTicks > 0)
        {
            targetHoldTicks--;
            for (Player p : ClientPlayerQueries.players(client))
            {
                if (targetAvailable(p,local))
                {
                    if (lastTargetName.equals(p.getName()) && p.getWorldLocation().distanceTo(myWp) <= 15)
                    {
                        lockedOpponentName=p.getName();return p;
                    }
                }
            }
        }

        if (inInstance)
        {
            Player closest = null;
            int minDist = 15;
            for (Player p : ClientPlayerQueries.players(client))
            {
                if (p == null || p == local || p.isDead() || p.getHealthRatio() == 0)
                {
                    continue;
                }
                if (!targetAvailable(p,local)) continue;
                int dist = p.getWorldLocation().distanceTo(myWp);
                if (dist <= minDist)
                {
                    minDist = dist;
                    closest = p;
                }
            }
            if (closest != null)
            {
                lastTargetName = closest.getName();
                targetHoldTicks = 8;
                lockedOpponentName=closest.getName();return closest;
            }
        }

        return null;
    }

    static int tabKeyCode(int binding){
        // Client binding values 1..12 are F1..F12; 13 is Escape. F8 belongs to pause.
        return binding>=1 && binding<=12 && binding!=8 ? 111+binding : -1;
    }

    private JsonObject widgetBounds(Widget widget)
    {
        if (widget == null || widget.isHidden()) return null;
        Rectangle bounds = widget.getBounds();
        if (bounds == null || bounds.width <= 0 || bounds.height <= 0) return null;
        JsonObject result = new JsonObject();
        result.addProperty("x", bounds.x + bounds.width / 2);
        result.addProperty("y", bounds.y + bounds.height / 2);
        return result;
    }

    static boolean spellBoundsReady(Rectangle bounds,int width,int height,boolean resized,Rectangle layer){
        if(bounds==null||bounds.width<=0||bounds.height<=0||bounds.width>64||bounds.height>64)return false;
        int x=(int)bounds.getCenterX(),y=(int)bounds.getCenterY();
        if(x<0||y<0||x>=width||y>=height)return false;
        if(!resized)return x>=width-225&&y>=200&&y<height-20;
        return layer!=null&&layer.width>0&&layer.height>0&&layer.contains(x,y);
    }

    private JsonObject spellPoint(Widget spell){
        if(spell==null||spell.isHidden()||client.getVarcIntValue(VarClientInt.INVENTORY_TAB)
                !=net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.MAGIC.getVarcIntIndex())return null;
        Widget layer=client.getWidget(InterfaceID.MagicSpellbook.SPELLLAYER);
        if(!spellBoundsReady(spell.getBounds(),client.getCanvasWidth(),client.getCanvasHeight(),client.isResized(),layer==null?null:layer.getBounds()))return null;
        return widgetBounds(spell);
    }

    private Widget findCastSpell(Widget widget, String name, Set<Widget> visited, int depth)
    {
        if (widget == null || depth > 30 || !visited.add(widget) || widget.isHidden()) return null;
        String label = widget.getName();
        if (spellPoint(widget)!=null && label != null && label.replaceAll("<[^>]*>", "").trim().equalsIgnoreCase(name))
        {
            // Spells expose Cast as their target verb, not necessarily in actions.
            if ("Cast".equalsIgnoreCase(widget.getTargetVerb())) return widget;
            String[] actions = widget.getActions();
            if (actions != null)
                for (String action : actions)
                    if ("Cast".equalsIgnoreCase(action)) return widget;
        }
        Widget[][] groups = {widget.getChildren(), widget.getStaticChildren(), widget.getNestedChildren()};
        for (Widget[] children : groups)
        {
            if (children == null) continue;
            for (Widget child : children)
            {
                Widget match = findCastSpell(child, name, visited, depth + 1);
                if (match != null) return match;
            }
        }
        return null;
    }

    @Subscribe
    public void onAnimationChanged(AnimationChanged event)
    {
        Actor actor = event.getActor();
        Player local=client.getLocalPlayer();
        if(actor==trackedOpponent && actor!=local && local!=null){
            if(castEvidenceActor!=actor){enemyCastEvidence.clear();castEvidenceActor=actor;}
            enemyCastEvidence.observe(actor.getAnimation(),actor.getInteracting()==local,client.getTickCount());
            PlayerComposition comp=trackedOpponent.getPlayerComposition();
            int weapon=comp==null?-1:comp.getEquipmentId(KitType.WEAPON);
            if(staffEvidenceActor!=actor){enemyStaffAttack.clear();staffEvidenceActor=actor;}
            if(weapon>0 && "MAGIC".equals(EnemyWeaponStyle.fromName(itemManager.getItemComposition(weapon).getName())))
                enemyStaffAttack.observe(weapon,actor.getAnimation(),actor.getInteracting()==local,
                        local.getWorldLocation().distanceTo(actor.getWorldLocation()),client.getTickCount(),System.currentTimeMillis());
            else enemyStaffAttack.clear();
            return;
        }
        if (actor != client.getLocalPlayer()) return;
        localAnimationMillis=System.currentTimeMillis();
        localAnimationId=actor.getAnimation();
        Actor interacting=actor.getInteracting();
        localAnimationTarget=interacting==null?"None":interacting.getName();
        if(isTrackedAttackAnimation(actor.getAnimation())){
            attackAnimationMillis=System.currentTimeMillis();
            observedAttackTick=client.getTickCount();
            observedAttackAnimationId=actor.getAnimation();
            observedAttackIntervalMillis=currentWeaponIntervalMillis();
            if(actor.getAnimation()==1978 || actor.getAnimation()==1979
                    || actor.getAnimation()==1167 || actor.getAnimation()==7855)
                observedAttackIntervalMillis=3000;
            Actor opponent=actor.getInteracting();
            attackAnimationTarget=opponent==null?"None":opponent.getName();
        }
    }

    private int currentWeaponIntervalMillis(){
        ItemContainer equipment=client.getItemContainer(InventoryID.EQUIPMENT);
        Item weapon=equipment==null?null:equipment.getItem(3);
        ItemStats stats=weapon==null || weapon.getId()<0?null:itemManager.getItemStats(weapon.getId());
        int speed=stats==null || stats.getEquipment()==null?5:stats.getEquipment().getAspeed();
        String name=weapon==null || weapon.getId()<0?"":client.getItemDefinition(weapon.getId()).getName().toLowerCase(java.util.Locale.ROOT);
        boolean ranged=name.contains("bow") || name.contains("blowpipe") || name.contains("dart") || name.contains("knife") || name.contains("ballista");
        if(ranged && client.getVarpValue(VarPlayer.ATTACK_STYLE)==1)speed--;
        return Math.max(2,Math.min(8,speed))*600;
    }

    static int cooldownIntervalMillis(long observedAt,int observedInterval,int equippedInterval){
        // A weapon swap prepares the next hit; it cannot rewrite the previous hit's cooldown.
        return observedAt>0 && observedInterval>0?observedInterval:equippedInterval;
    }

    static boolean isTrackedAttackAnimation(int animation){
        switch(animation){
            case 1658:case 1667:case 451:case 390:case 393:case 4230:case 426:
            case net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_KNIFE:
            case net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_KNIFE_P:
            case net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_TKNIVES_SPEC:
            case net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_TKNIVES_SPEC_POISON:
            case 428:case 429:case 7516:case 7218:case 7222:case 7555:case 7556:
            // Installed gameval godsword slash/smash. 7055/7056 are defence.
            case 7045:case 7054:case 10989:case 7644:
            case 1979:case 1978:case 1167:case 7855:case 7514:case 7552:case 7617:case 1062:case 11277:
                return true;
            default:return false;
        }
    }

    @Subscribe
    public void onGraphicChanged(GraphicChanged event)
    {
        Actor actor = event.getActor();
        if (actor != client.getLocalPlayer() && actor != trackedOpponent) return;
        int duration = 0;
        switch (actor.getGraphic())
        {
            case GraphicID.ICE_BARRAGE: duration = 32; break;
            case GraphicID.ICE_BLITZ: duration = 24; break;
            case GraphicID.ICE_BURST: duration = 16; break;
            case GraphicID.ICE_RUSH: duration = 8; break;
            case GraphicID.ENTANGLE: duration = 24; break;
            case GraphicID.SNARE: duration = 16; break;
            case GraphicID.BIND: duration = 8; break;
            default: return;
        }
        int remaining=freezeRemaining(actor);
        if (remaining==0 || actor==client.getLocalPlayer())
            freezes.put(actor,new FreezeEstimate(actor.getWorldLocation(),client.getTickCount()+(remaining==0?duration:Math.min(remaining,duration))));
    }

    private int freezeRemaining(Actor actor)
    {
        if (actor == null) return 0;
        if (actor == client.getLocalPlayer())
        {
            int timerTicks = localFreezeTimerTicks();
            if (timerTicks > 0) return timerTicks;
        }
        FreezeEstimate freeze = freezes.get(actor);
        if (freeze == null) return 0;
        if (!actor.getWorldLocation().equals(freeze.origin) || client.getTickCount() >= freeze.until)
        {
            freezes.remove(actor);
            return 0;
        }
        return freeze.until-client.getTickCount();
    }

    static int freezeTimerTicks(String timer, java.time.Instant end, java.time.Instant now)
    {
        if (timer == null || end == null || now == null) return 0;
        switch (timer)
        {
            case "BIND": case "SNARE": case "ENTANGLE": case "ICERUSH":
            case "ICEBURST": case "ICEBLITZ": case "ICEBARRAGE": break;
            default: return 0;
        }
        long millis = java.time.Duration.between(now,end).toMillis();
        if (millis <= 0 || millis > 20000) return 0;
        return (int)Math.min(32,(millis+599)/600);
    }

    private int localFreezeTimerTicks()
    {
        if (infoBoxManager == null) return 0;
        int ticks = 0;
        java.time.Instant now = java.time.Instant.now();
        for (net.runelite.client.ui.overlay.infobox.InfoBox box : infoBoxManager.getInfoBoxes())
        {
            if (!(box instanceof net.runelite.client.plugins.timersandbuffs.TimerTimer)) continue;
            net.runelite.client.plugins.timersandbuffs.TimerTimer timer =
                (net.runelite.client.plugins.timersandbuffs.TimerTimer)box;
            if (timer.getTimer() != null)
                ticks = Math.max(ticks,freezeTimerTicks(timer.getTimer().name(),timer.getEndTime(),now));
        }
        return ticks;
    }

    private JsonObject worldTile(WorldPoint point)
    {
        JsonObject result = new JsonObject();
        result.addProperty("world_x", point.getX());
        result.addProperty("world_y", point.getY());
        result.addProperty("plane", point.getPlane());
        return result;
    }

    private void appendMovement(JsonObject obj)
    {
        obj.addProperty("native_spec_state_version",1);
        Widget specialOrb=client.getWidget(MicrobotInputServer.SPECIAL_ORB_WIDGET);
        obj.addProperty("native_spec_orb_ready",specialOrb!=null&&!specialOrb.isHidden()&&specialOrb.getBounds().width>0&&specialOrb.getBounds().height>0);
        obj.addProperty("combat_damage_version",1);
        obj.addProperty("outgoing_damage_total",outgoingDamageTotal);
        obj.addProperty("outgoing_hitsplats_total",outgoingHitsplatsTotal);
        obj.addProperty("outgoing_zero_hitsplats_total",outgoingZeroHitsplatsTotal);
        obj.addProperty("incoming_damage_total",incomingDamageTotal);
        obj.addProperty("movement_version", 3);
        obj.addProperty("combat_spacing_version",1);
        obj.addProperty("freeze_version",1);
        obj.addProperty("attack_diagnostics_version",1);
        obj.addProperty("last_animation_id",localAnimationId);
        obj.addProperty("last_animation_ms",localAnimationMillis);
        obj.addProperty("last_animation_target",localAnimationTarget);
        obj.addProperty("local_animation_id",client.getLocalPlayer()==null?-1:client.getLocalPlayer().getAnimation());
        obj.addProperty("attack_animation_ms", attackAnimationMillis);
        obj.addProperty("attack_animation_target", attackAnimationTarget);
        Player local = client.getLocalPlayer();
        obj.addProperty("self_freeze_ticks", freezeRemaining(local));
        obj.addProperty("self_freeze_timer_ticks", localFreezeTimerTicks());
        obj.addProperty("self_freeze_source", localFreezeTimerTicks()>0?"microbot_timer":"graphic_chat_estimate");
        obj.addProperty("enemy_freeze_estimated_ticks", freezeRemaining(trackedOpponent));
        JsonArray tiles = new JsonArray();
        if (local != null && trackedOpponent != null)
        {
            WorldPoint origin = local.getWorldLocation();
            obj.add("self_tile", worldTile(origin));
            obj.add("enemy_tile", worldTile(trackedOpponent.getWorldLocation()));
            WorldArea area = new WorldArea(origin, 1, 1);
            for (int dx=-1; dx<=1; dx++) for (int dy=-1; dy<=1; dy++)
            {
                if ((dx==0 && dy==0) || !area.canTravelInDirection(local.getWorldView(), dx, dy)) continue;
                WorldPoint destination = new WorldPoint(origin.getX()+dx, origin.getY()+dy, origin.getPlane());
                LocalPoint lp = LocalPoint.fromWorld(local.getWorldView(), destination);
                if (lp == null) continue;
                int[][][] chunks=local.getWorldView().getInstanceTemplateChunks();
                if(chunks==null||origin.getPlane()>=chunks.length||!FogRoutePlanner.loadedTile(local.getWorldView().getScene().getTiles()[origin.getPlane()],chunks[origin.getPlane()],lp.getSceneX(),lp.getSceneY()))continue;
                Point point = Perspective.localToCanvas(client, lp, origin.getPlane());
                if (point == null || point.getX()<client.getViewportXOffset()+4 || point.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4
                        || point.getY()<client.getViewportYOffset()+4 || point.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4) continue;
                JsonObject tile = worldTile(destination);
                tile.addProperty("scene_x", lp.getSceneX());
                tile.addProperty("scene_y", lp.getSceneY());
                tile.addProperty("x", point.getX());
                tile.addProperty("y", point.getY());
                tile.addProperty("enemy_line_of_sight",new WorldArea(destination,1,1).hasLineOfSightTo(local.getWorldView(),new WorldArea(trackedOpponent.getWorldLocation(),1,1)));
                tiles.add(tile);
            }
        }
        appendUnderApproach(tiles,local,trackedOpponent);
        obj.add("walk_tiles", tiles);
        appendLoSCover(obj,local,trackedOpponent);
        appendMenuState(obj);
    }

    private JsonObject coverTile(WorldPoint point,Player local)
    {
        LocalPoint lp=LocalPoint.fromWorld(local.getWorldView(),point);
        if(lp==null)return null;
        int[][][] chunks=local.getWorldView().getInstanceTemplateChunks();
        if(chunks==null||point.getPlane()>=chunks.length||!FogRoutePlanner.loadedTile(
                local.getWorldView().getScene().getTiles()[point.getPlane()],chunks[point.getPlane()],lp.getSceneX(),lp.getSceneY()))return null;
        Point canvas=Perspective.localToCanvas(client,lp,point.getPlane());
        if(canvas==null||canvas.getX()<client.getViewportXOffset()+4||canvas.getY()<client.getViewportYOffset()+4
                ||canvas.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4
                ||canvas.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4)return null;
        JsonObject tile=worldTile(point);tile.addProperty("scene_x",lp.getSceneX());tile.addProperty("scene_y",lp.getSceneY());
        tile.addProperty("x",canvas.getX());tile.addProperty("y",canvas.getY());return tile;
    }

    private int coverCacheTick=-1;
    private WorldPoint coverCacheOwn,coverCacheEnemy;
    private JsonArray coverCachePairs=new JsonArray();
    private void appendLoSCover(JsonObject obj,Player local,Player enemy)
    {
        obj.addProperty("los_cover_version",3);
        obj.addProperty("los_search_radius",LoSCoverSearch.SEARCH_RADIUS);
        obj.addProperty("los_run_enabled",net.runelite.client.plugins.microbot.util.player.Rs2Player.isRunEnabled()&&client.getEnergy()>0);
        obj.addProperty("combat_fixes_version",1);
        JsonArray pairs=new JsonArray();obj.add("los_cover_pairs",pairs);
        String status=local==null||enemy==null?"missing target":freezeRemaining(local)>0?"self frozen":freezeRemaining(enemy)<3?"opponent not frozen":"searching";
        obj.addProperty("los_cover_status",status);
        if(local==null||enemy==null||!client.isInInstancedRegion()||freezeRemaining(local)>0||freezeRemaining(enemy)<3)return;
        WorldPoint own=local.getWorldLocation(),target=enemy.getWorldLocation();
        if(own.getPlane()!=target.getPlane()||own.equals(target)){obj.addProperty("los_cover_status","overlap or different plane");return;}
        if(coverCacheTick==client.getTickCount()&&own.equals(coverCacheOwn)&&target.equals(coverCacheEnemy)){
            obj.add("los_cover_pairs",coverCachePairs);obj.addProperty("los_cover_status",coverCachePairs.size()==0?"no nearby projectile cover":"cover routes available");return;
        }
        Map<WorldPoint,JsonObject> projected=new java.util.HashMap<>();
        java.util.function.Predicate<WorldPoint> loaded=point->{
            if(!projected.containsKey(point))projected.put(point,coverTile(point,local));
            return projected.get(point)!=null;
        };
        WorldArea enemyArea=new WorldArea(target,1,1);
        Map<WorldPoint,Boolean> exposedMemo=new java.util.HashMap<>(),coveredMemo=new java.util.HashMap<>();
        java.util.List<LoSCoverSearch.Pair> found=LoSCoverSearch.find(own,target,loaded,
            (from,to)->new WorldArea(from,1,1).canTravelInDirection(local.getWorldView(),to.getX()-from.getX(),to.getY()-from.getY()),
            point->exposedMemo.computeIfAbsent(point,p->new WorldArea(p,1,1).hasLineOfSightTo(local.getWorldView(),enemyArea)),
            point->coveredMemo.computeIfAbsent(point,p->{WorldArea area=new WorldArea(p,1,1);return !exposedMemo.computeIfAbsent(p,q->area.hasLineOfSightTo(local.getWorldView(),enemyArea))&&!enemyArea.hasLineOfSightTo(local.getWorldView(),area);}));
        for(LoSCoverSearch.Pair candidate:found){
            JsonObject pair=new JsonObject();pair.add("attack",projected.get(candidate.attack));pair.add("cover",projected.get(candidate.cover));
            JsonArray approach=new JsonArray();for(WorldPoint point:candidate.approach)approach.add(projected.get(point));
            pair.add("approach",approach);pairs.add(pair);
        }
        coverCacheTick=client.getTickCount();coverCacheOwn=own;coverCacheEnemy=target;coverCachePairs=pairs;
        obj.addProperty("los_cover_status",pairs.size()==0?"no nearby projectile cover":"cover routes available");
    }

    private void appendUnderApproach(JsonArray tiles,Player local,Player enemy)
    {
        if (local==null || enemy==null || freezeRemaining(local)>0 || freezeRemaining(enemy)<5) return;
        WorldPoint origin=local.getWorldLocation(), goal=enemy.getWorldLocation();
        int distance=origin.distanceTo(goal);
        if (origin.getPlane()!=goal.getPlane() || distance<2 || distance>6) return;
        java.util.ArrayDeque<WorldPoint> queue=new java.util.ArrayDeque<>();
        Map<WorldPoint,Integer> steps=new java.util.HashMap<>();
        queue.add(origin);steps.put(origin,0);
        while (!queue.isEmpty())
        {
            WorldPoint at=queue.removeFirst();
            int depth=steps.get(at);
            if (depth>=3) continue;
            WorldArea area=new WorldArea(at,1,1);
            for (int dx=-1;dx<=1;dx++) for (int dy=-1;dy<=1;dy++)
            {
                if (dx==0 && dy==0) continue;
                WorldPoint next=new WorldPoint(at.getX()+dx,at.getY()+dy,at.getPlane());
                if (steps.containsKey(next)) continue;
                LocalPoint lp=LocalPoint.fromWorld(local.getWorldView(),next);
                if (lp==null || lp.getSceneX()<1 || lp.getSceneY()<1 || lp.getSceneX()>102 || lp.getSceneY()>102
                        || !area.canTravelInDirection(local.getWorldView(),dx,dy)) continue;
                steps.put(next,depth+1);queue.add(next);
                // Existing adjacent candidates are retained. Add short reachable approaches only.
                if (depth<1 || next.distanceTo(goal)>=distance) continue;
                Point point=Perspective.localToCanvas(client,lp,origin.getPlane());
                if (point==null || point.getX()<client.getViewportXOffset()+4 || point.getY()<client.getViewportYOffset()+4
                        || point.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4
                        || point.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4) continue;
                JsonObject tile=worldTile(next);
                tile.addProperty("scene_x",lp.getSceneX());tile.addProperty("scene_y",lp.getSceneY());
                tile.addProperty("x",point.getX());tile.addProperty("y",point.getY());tile.addProperty("path_steps",depth+1);
                tiles.add(tile);
            }
        }
    }

    private static final Prayer[] OFFENSIVE_PRAYERS = {
        Prayer.PIETY,Prayer.RIGOUR,Prayer.AUGURY,
        Prayer.INCREDIBLE_REFLEXES,Prayer.IMPROVED_REFLEXES,Prayer.CLARITY_OF_THOUGHT,
        Prayer.ULTIMATE_STRENGTH,Prayer.SUPERHUMAN_STRENGTH,Prayer.BURST_OF_STRENGTH,
        Prayer.EAGLE_EYE,Prayer.HAWK_EYE,Prayer.SHARP_EYE,
        Prayer.MYSTIC_MIGHT,Prayer.MYSTIC_LORE,Prayer.MYSTIC_WILL
    };

    private void appendOffensivePrayers(JsonObject obj)
    {
        obj.addProperty("offense_version",2);
        JsonObject prayers=new JsonObject();
        for (Prayer prayer:OFFENSIVE_PRAYERS)
        {
            JsonObject state=new JsonObject();
            state.addProperty("active",client.isPrayerActive(prayer));
            String wanted=prayer.name().replace('_',' ').toLowerCase(java.util.Locale.ROOT);
            for (int id=InterfaceID.Prayerbook.PRAYER1; id<=InterfaceID.Prayerbook.PRAYER30; id++)
            {
                Widget widget=client.getWidget(id);
                if (widget==null || widget.getName()==null) continue;
                String name=widget.getName().replaceAll("<[^>]*>"," ").replaceAll("\\s+"," ").trim().toLowerCase(java.util.Locale.ROOT);
                if (!name.contains(wanted)) continue;
                state.addProperty("label_seen",widget.getName());
                state.add("point",widgetBounds(widget));
                break;
            }
            prayers.add(prayer.name(),state);
        }
        obj.add("offensive_prayers",prayers);
    }

    private FogRoutePlanner.Result appendRiverCrossing(JsonObject obj,Tile[][] ground,Player local,WorldPoint goal,FogRoutePlanner.Result walkingRoute){
        WorldPoint origin=local.getWorldLocation();
        java.util.Map<WorldPoint,TileObject> rocks=new java.util.HashMap<>();
        Set<TileObject> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Tile[] row:ground)for(Tile tile:row){
            if(tile==null)continue;
            java.util.List<TileObject> objects=new java.util.ArrayList<>();
            if(tile.getGameObjects()!=null)Collections.addAll(objects,tile.getGameObjects());
            objects.add(tile.getGroundObject());objects.add(tile.getDecorativeObject());objects.add(tile.getWallObject());
            for(TileObject object:objects){
                if(object==null||object.getId()!=net.runelite.api.gameval.ObjectID.BR_CROSSING_ROCK||!seen.add(object))continue;
                ObjectComposition def=client.getObjectDefinition(object.getId());
                if(def==null||def.getActions()==null)continue;
                for(String action:def.getActions())if("Cross-to".equalsIgnoreCase(action))rocks.put(object.getWorldLocation(),object);
            }
        }
        java.util.List<WorldPoint> orderedRocks=new java.util.ArrayList<>(rocks.keySet());
        orderedRocks.sort(java.util.Comparator.comparingInt(WorldPoint::getX).thenComparingInt(WorldPoint::getY));
        RiverApproach pair=RiverApproach.choose(origin,goal,orderedRocks,walkingRoute);
        if(pair==null)return walkingRoute;
        // Do not let a cached riverbank dead end reclaim the next snapshot's route.
        fogPartialTarget.reset();
        obj.addProperty("river_approach_version",1);
        obj.add("fog_crossing_near_rock",worldTile(pair.near));obj.add("fog_crossing_far_rock",worldTile(pair.far));
        boolean atBank=pair.path.isEmpty();
        obj.addProperty("fog_crossing_shortcut",atBank);
        if(!atBank){
            obj.add("fog_route_endpoint",worldTile(pair.path.get(pair.path.size()-1)));
            return new FogRoutePlanner.Result(pair.path,"crossing approach",walkingRoute.reachableTiles,walkingRoute.previous);
        }
        TileObject object=rocks.get(pair.far);int crossingDistance=origin.distanceTo(pair.far);
        if(crossingDistance>18)return walkingRoute;
        JsonObject hint=worldTile(pair.far);hint.addProperty("id",object.getId());hint.addProperty("action","Cross-to");
        obj.add("fog_crossing_hint",hint);
        Shape shape=object.getClickbox();
        if(shape!=null){
            Rectangle box=shape.getBounds();int x=(int)box.getCenterX(),y=(int)box.getCenterY();
            if(shape.contains(x,y)&&x>=client.getViewportXOffset()+4&&y>=client.getViewportYOffset()+4
                    &&x<client.getViewportXOffset()+client.getViewportWidth()-4&&y<client.getViewportYOffset()+client.getViewportHeight()-4){
                Point scene=object instanceof GameObject?((GameObject)object).getSceneMinLocation()
                    :new Point(object.getLocalLocation().getSceneX(),object.getLocalLocation().getSceneY());
                JsonObject rock=hint.deepCopy();rock.addProperty("scene_x",scene.getX());rock.addProperty("scene_y",scene.getY());
                rock.addProperty("distance",crossingDistance);obj.add("fog_crossing",rock);
            }
        }
        JsonObject nearRope=null;int ropeDistance=13;
        for(Tile[] row:ground)for(Tile tile:row){
            if(tile==null)continue;
            WorldPoint at=tile.getWorldLocation();int distance=origin.distanceTo(at);
            if(at.distanceTo(pair.near)>4||distance>=ropeDistance)continue;
            int ropeId=-1;String kind="ground";
            if(tile.getGroundItems()!=null)for(TileItem item:tile.getGroundItems())
                if(RiverCrossingPolicy.ropeItem(item.getId(),client.getItemDefinition(item.getId()).getName()))ropeId=item.getId();
            if(ropeId<0){
                java.util.List<TileObject> pickups=new java.util.ArrayList<>();
                if(tile.getGameObjects()!=null)Collections.addAll(pickups,tile.getGameObjects());
                pickups.add(tile.getGroundObject());pickups.add(tile.getDecorativeObject());
                for(TileObject pickup:pickups)if(pickup!=null){
                    ObjectComposition def=client.getObjectDefinition(pickup.getId());
                    if(!"Rope".equalsIgnoreCase(def.getName())||def.getActions()==null)continue;
                    for(String action:def.getActions())if("Take".equalsIgnoreCase(action)){ropeId=pickup.getId();kind="object";}
                }
            }
            if(ropeId<0)continue;
            java.util.function.BiPredicate<WorldPoint,WorldPoint> canMove=(from,to)->{
                LocalPoint lp=LocalPoint.fromWorld(local.getWorldView(),to);
                return lp!=null&&lp.getSceneX()>=0&&lp.getSceneY()>=0&&lp.getSceneX()<ground.length
                    &&ground[lp.getSceneX()]!=null&&lp.getSceneY()<ground[lp.getSceneX()].length&&ground[lp.getSceneX()][lp.getSceneY()]!=null
                    &&new WorldArea(from,1,1).canTravelInDirection(local.getWorldView(),to.getX()-from.getX(),to.getY()-from.getY());
            };
            if(!RiverCrossingPolicy.reachableRope(origin,at,canMove))continue;
            nearRope=worldTile(at);nearRope.addProperty("scene_x",tile.getSceneLocation().getX());
            nearRope.addProperty("scene_y",tile.getSceneLocation().getY());nearRope.addProperty("id",ropeId);nearRope.addProperty("kind",kind);ropeDistance=distance;
        }
        if(nearRope!=null)obj.add("fog_near_rope",nearRope);
        return walkingRoute;
    }

    private boolean fogDanger(){return lastFogDamageCount>0||client.getTickCount()<fogDamageUntil;}

    private void appendFogNavigation(JsonObject obj)
    {
        obj.addProperty("fog_version",8);
        obj.addProperty("crossing_version",1);
        obj.addProperty("river_approach_version",1);
        obj.remove("fog_crossing");
        obj.remove("fog_crossing_near_rock");obj.remove("fog_crossing_far_rock");
        obj.remove("fog_crossing_hint");
        obj.addProperty("fog_crossing_shortcut",false);
        obj.remove("fog_near_rope");
        obj.addProperty("fog_hint_type",client.getHintArrowType());
        obj.remove("fog_destination");
        obj.remove("fog_step");
        obj.remove("fog_waypoints");
        obj.remove("fog_client_destination");
        Player local=client.getLocalPlayer();
        boolean active=local!=null && client.getBoostedSkillLevel(Skill.HITPOINTS)>0 && client.isInInstancedRegion()
                && client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_INGAME)>0;
        obj.addProperty("lms_match_active",active);
        if(!active){fogSceneMemory.reset();fogCommittedRoute.reset();}
        if (!active || countdownTicks>0 || client.getHintArrowType()!=net.runelite.api.HintArrowType.COORDINATE)
        { fogTravelTarget.reset();fogPartialTarget.reset(); return; }
        WorldPoint rawGoal=client.getHintArrowPoint();
        WorldPoint origin=local.getWorldLocation();
        if (rawGoal==null || rawGoal.getX()<=0 || rawGoal.getY()<=0) return;
        obj.add("fog_raw_destination",worldTile(rawGoal));
        WorldPoint goal=FogRoutePlanner.destination(origin,rawGoal,WorldPoint.toLocalInstance(local.getWorldView(),rawGoal));
        obj.addProperty("fog_destination_source",rawGoal.equals(goal)?"current world":"instance template");
        if (goal==null) { fogTravelTarget.reset();fogPartialTarget.reset();obj.addProperty("fog_route_status","unmapped destination"); return; }
        if (combatEngaged(local) && !fogDanger()) { fogTravelTarget.reset();fogPartialTarget.reset();obj.addProperty("fog_route_status","fighting; travel deferred"); return; }
        obj.add("fog_observed_destination",worldTile(goal));
        WorldPoint observedGoal=goal;
        goal=fogTravelTarget.select(origin,goal);
        obj.add("fog_destination",worldTile(goal));
        obj.add("fog_origin",worldTile(origin));
        obj.addProperty("fog_distance",origin.distanceTo(goal));
        if (origin.distanceTo(goal)<=3) return;
        LocalPoint start=local.getLocalLocation();
        if (start==null) return;
        int baseX=origin.getX()-start.getSceneX(),baseY=origin.getY()-start.getSceneY();
        LocalPoint selectedDestination=client.getLocalDestinationLocation();
        if(selectedDestination!=null)obj.add("fog_client_destination",worldTile(new WorldPoint(baseX+selectedDestination.getSceneX(),baseY+selectedDestination.getSceneY(),origin.getPlane())));
        Tile[][] ground=local.getWorldView().getScene().getTiles()[origin.getPlane()];
        int[][][] templates=local.getWorldView().getInstanceTemplateChunks();
        int[][] chunks=templates==null||origin.getPlane()>=templates.length?null:templates[origin.getPlane()];
        java.util.function.BiPredicate<WorldPoint,WorldPoint> traversable=(from,to)->{
            boolean loaded=FogRoutePlanner.loadedTile(ground,chunks,from.getX()-baseX,from.getY()-baseY)
                &&FogRoutePlanner.loadedTile(ground,chunks,to.getX()-baseX,to.getY()-baseY);
            if(!loaded)return false; // Unloaded is unknown; preserve earlier observations.
            boolean allowed=new WorldArea(from,1,1).canTravelInDirection(local.getWorldView(),to.getX()-from.getX(),to.getY()-from.getY());
            fogSceneMemory.observe(from,to,allowed);return allowed;
        };
        WorldPoint routeGoal=fogPartialTarget.select(origin,goal);
        FogRoutePlanner.Result plan=FogRoutePlanner.plan(origin,routeGoal,baseX+1,baseX+102,baseY+1,baseY+102,routeGoal.equals(goal)?3:0,traversable);
        if("blocked".equals(plan.status)&&!routeGoal.equals(goal)){
            fogPartialTarget.reset();routeGoal=goal;
            plan=FogRoutePlanner.plan(origin,goal,baseX+1,baseX+102,baseY+1,baseY+102,traversable);
        }
        if("blocked".equals(plan.status)){
            WorldPoint refreshed=fogTravelTarget.refreshBlocked(origin,observedGoal);
            if(refreshed!=null&&!refreshed.equals(goal)){
                goal=refreshed;routeGoal=goal;fogPartialTarget.reset();
                obj.add("fog_destination",worldTile(goal));obj.addProperty("fog_distance",origin.distanceTo(goal));
                obj.addProperty("fog_goal_refreshed_after_block",true);
                plan=FogRoutePlanner.plan(origin,goal,baseX+1,baseX+102,baseY+1,baseY+102,traversable);
            }
        }
        if(routeGoal.equals(goal))fogPartialTarget.commit(goal,plan);
        obj.add("fog_route_endpoint",worldTile(fogPartialTarget.select(origin,goal)));
        LocalPoint goalLocal=LocalPoint.fromWorld(local.getWorldView(),goal);
        if("blocked".equals(plan.status)||"partial reachable".equals(plan.status)){
            java.util.List<WorldPoint> remembered=fogSceneMemory.route(origin,goal);
            java.util.List<WorldPoint> prefix=fogSceneMemory.livePrefix(origin,remembered,traversable);
            if(!prefix.isEmpty()){
                // First local segment only: every next hop is revalidated from the live scene.
                plan=new FogRoutePlanner.Result(prefix,"remembered route",plan.reachableTiles);
            }
        }
        plan=fogCommittedRoute.select(origin,goal,plan,traversable);
        if("committed route".equals(plan.status)){
            fogPartialTarget.reset();obj.add("fog_route_endpoint",worldTile(goal));
        }
        obj.addProperty("fog_committed_route_version",1);
        obj.addProperty("fog_memory_tiles",fogSceneMemory.size());
        obj.addProperty("fog_memory_version",1);
        obj.addProperty("fog_goal_loaded",goalLocal!=null&&FogRoutePlanner.loadedTile(ground,chunks,goalLocal.getSceneX(),goalLocal.getSceneY()));
        obj.addProperty("fog_reachable_tiles",plan.reachableTiles);
        obj.addProperty("fog_route_status",plan.status);
        if(!Set.of("complete","arrival area","committed route","remembered route").contains(plan.status))
            plan=appendRiverCrossing(obj,ground,local,goal,plan);
        obj.addProperty("fog_route_status",plan.status);
        obj.addProperty("fog_route_steps",plan.path.size());
        java.util.List<WorldPoint> route=plan.path;
        JsonArray waypoints=new JsonArray();
        JsonObject waypoint=null;
        for (int i=0;i<Math.min(8,route.size());i++)
        {
            WorldPoint step=route.get(i);
            LocalPoint lp=LocalPoint.fromWorld(local.getWorldView(),step);
            Point point=lp==null?null:Perspective.localToMinimap(client,lp);
            Point center=Perspective.localToMinimap(client,start);
            // Stay in the central map area, away from its frame, compass and orbs.
            if (point==null || center==null
                    || Math.hypot(point.getX()-center.getX(),point.getY()-center.getY())>55) continue;
            waypoint=worldTile(step);
            waypoint.addProperty("scene_x",lp.getSceneX()); waypoint.addProperty("scene_y",lp.getSceneY());
            waypoint.addProperty("x",point.getX()); waypoint.addProperty("y",point.getY());
            waypoint.addProperty("surface","minimap");
            waypoints.add(waypoint);
        }
        obj.add("fog_waypoints",waypoints);
        if (waypoint!=null) obj.add("fog_step",waypoint);
    }

    private void appendProtectionPrayers(JsonObject obj)
    {
        obj.addProperty("protection_version",4);
        JsonObject prayers=new JsonObject();
        for (Prayer prayer:new Prayer[]{Prayer.PROTECT_FROM_MELEE,Prayer.PROTECT_FROM_MISSILES,Prayer.PROTECT_FROM_MAGIC})
        {
            String style=prayer==Prayer.PROTECT_FROM_MELEE?"MELEE":prayer==Prayer.PROTECT_FROM_MISSILES?"RANGED":"MAGIC";
            JsonObject state=new JsonObject();
            state.addProperty("active",client.isPrayerActive(prayer));
            String wanted=prayer.name().replace('_',' ').toLowerCase(java.util.Locale.ROOT);
            for (int id=InterfaceID.Prayerbook.PRAYER1;id<=InterfaceID.Prayerbook.PRAYER30;id++)
            {
                Widget widget=client.getWidget(id);
                if (widget==null || widget.getName()==null) continue;
                String label=widget.getName().replaceAll("<[^>]*>"," ").replaceAll("\\s+"," ").trim().toLowerCase(java.util.Locale.ROOT);
                if (label.contains(wanted)) { state.add("point",widgetBounds(widget)); break; }
            }
            prayers.add(style,state);
        }
        obj.add("protection_prayers",prayers);
        obj.remove("enemy_line_of_sight");
        obj.remove("enemy_melee_reachable");
        obj.addProperty("enemy_health_ratio",-1);
        obj.addProperty("enemy_health_scale",0);
        if (trackedOpponent!=null && trackedOpponent.getName()!=null && obj.has("name")
                && trackedOpponent.getName().equals(obj.get("name").getAsString()))
        {
            obj.addProperty("enemy_health_ratio",trackedOpponent.getHealthRatio());
            obj.addProperty("enemy_health_scale",trackedOpponent.getHealthScale());
            obj.addProperty("enemy_style",detectEnemyAttackStyle(trackedOpponent));
            obj.addProperty("enemy_cast_evidence_animation",trackedOpponent==castEvidenceActor?enemyCastEvidence.animation():-1);
            obj.addProperty("enemy_cast_evidence_active",trackedOpponent==castEvidenceActor&&enemyCastEvidence.magic(client.getTickCount()));
            obj.addProperty("enemy_attack_style",trackedOpponent==castEvidenceActor?enemyCastEvidence.attackStyle():"NONE");
            obj.addProperty("enemy_attack_tick",trackedOpponent==castEvidenceActor?enemyCastEvidence.attackTick():-1);
            obj.addProperty("enemy_attack_animation",trackedOpponent==castEvidenceActor?enemyCastEvidence.attackAnimation():-1);
            obj.addProperty("enemy_attack_age_ticks",trackedOpponent==castEvidenceActor&&enemyCastEvidence.attackTick()>=0?client.getTickCount()-enemyCastEvidence.attackTick():999);
            obj.addProperty("enemy_animation_id",trackedOpponent.getAnimation());
            obj.addProperty("enemy_staff_melee_animation",trackedOpponent==staffEvidenceActor?enemyStaffAttack.animation():-1);
            obj.addProperty("enemy_staff_melee_ms",trackedOpponent==staffEvidenceActor?enemyStaffAttack.observedMillis():0);
            Player local=client.getLocalPlayer();
            if (local!=null){
                obj.addProperty("enemy_distance",local.getWorldLocation().distanceTo(trackedOpponent.getWorldLocation()));
                obj.addProperty("enemy_line_of_sight",new WorldArea(local.getWorldLocation(),1,1).hasLineOfSightTo(local.getWorldView(),new WorldArea(trackedOpponent.getWorldLocation(),1,1)));
                WorldPoint own=local.getWorldLocation(),enemy=trackedOpponent.getWorldLocation();
                boolean adjacent=own.getPlane()==enemy.getPlane()&&Math.abs(own.getX()-enemy.getX())+Math.abs(own.getY()-enemy.getY())==1;
                obj.addProperty("enemy_melee_reachable",adjacent&&new WorldArea(own,1,1).canTravelInDirection(local.getWorldView(),enemy.getX()-own.getX(),enemy.getY()-own.getY()));
            }
            PlayerComposition comp=trackedOpponent.getPlayerComposition();
            int id=comp==null?-1:comp.getEquipmentId(KitType.WEAPON);
            obj.addProperty("enemy_weapon_id",id);
            obj.addProperty("enemy_weapon_name",id>0?itemManager.getItemComposition(id).getName():"Unknown");
            obj.addProperty("enemy_equipment_style",id>0?EnemyWeaponStyle.fromName(itemManager.getItemComposition(id).getName()):"NONE");
        }
    }

    private Point virtualMousePosition(){
        net.runelite.client.plugins.microbot.util.mouse.Mouse mouse=net.runelite.client.plugins.microbot.Microbot.getMouse();
        if(!(mouse instanceof net.runelite.client.plugins.microbot.util.mouse.VirtualMouse))return new Point(-1,-1);
        java.awt.Point point=mouse.getMousePosition();return new Point(point.x,point.y);
    }

    private int controlSignature()
    {
        int result=client.getVarcIntValue(VarClientInt.INVENTORY_TAB);
        result=31*result+getActiveProtectionPrayer().hashCode();
        if(trackedOpponent!=null){
            result=31*result+trackedOpponent.getAnimation();
            result=31*result+detectEnemyAttackStyle(trackedOpponent).hashCode();
        }
        if (trackedOpponent!=null) result=31*result+(targetAvailable(trackedOpponent,client.getLocalPlayer())?1:0);
        result=31*result+freezeRemaining(client.getLocalPlayer());
        if (trackedOpponent!=null && trackedOpponent.getPlayerComposition()!=null)
        {
            result=31*result+trackedOpponent.getPlayerComposition().getEquipmentId(KitType.WEAPON);
            Player local=client.getLocalPlayer();
            if (local!=null) result=31*result+local.getWorldLocation().distanceTo(trackedOpponent.getWorldLocation());
        }
        result=31*result+(int)(attackAnimationMillis^(attackAnimationMillis>>>32));
        result=31*result+(int)(localAnimationMillis^(localAnimationMillis>>>32));
        MenuEntry[] hoverEntries=client.getMenuEntries();
        if (hoverEntries.length>0)
        {
            MenuEntry top=hoverEntries[hoverEntries.length-1];
            result=31*result+top.getIdentifier();
            result=31*result+(top.getOption()==null?0:top.getOption().hashCode());
            if (top.getIdentifier()==39640)
            {
                result=31*result+top.getParam0(); result=31*result+top.getParam1();
                Point mouse=virtualMousePosition();
                result=31*result+mouse.getX(); result=31*result+mouse.getY();
            }
        }
        for (Prayer prayer:OFFENSIVE_PRAYERS) result=31*result+(client.isPrayerActive(prayer)?1:0);
        for (InventoryID type:new InventoryID[]{InventoryID.INVENTORY,InventoryID.EQUIPMENT})
        {
            ItemContainer container=client.getItemContainer(type);
            if (container==null) { result=31*result; continue; }
            for (Item item:container.getItems())
            {
                result=31*result+(item==null ? -1 : item.getId());
                result=31*result+(item==null ? 0 : item.getQuantity());
            }
        }
        result=31*result+(client.isWidgetSelected()?1:0);
        result=31*result+client.getVarpValue(VarPlayer.SPECIAL_ATTACK_ENABLED);
        result=31*result+client.getVarpValue(VarPlayer.SPECIAL_ATTACK_PERCENT);
        result=31*result+client.getBoostedSkillLevel(Skill.HITPOINTS);
        Widget inventory=client.getWidget(WidgetInfo.INVENTORY);
        result=31*result+(inventory!=null && !inventory.isHidden()?1:0);
        Widget spell=client.getWidget(InterfaceID.MagicSpellbook.ICE_BARRAGE);
        result=31*result+(spell!=null && !spell.isHidden()?1:0);
        return result;
    }

    @Subscribe
    public void onClientTick(ClientTick event)
    {
        if (lastGameBridge==null) return;
        boolean open=client.isMenuOpen();
        long now=System.currentTimeMillis();
        int signature=controlSignature();
        boolean changed=signature!=lastControlSignature;
        if (!changed && open==lastMenuOpen && (!open || now-lastMenuPublishMillis<100)) return;
        if (now-lastMenuPublishMillis<50) return;
        lastControlSignature=signature;
        lastMenuOpen=open;
        lastMenuPublishMillis=now;
        JsonObject obj=lastGameBridge.deepCopy();
        // Fast UI acknowledgements do not advance the game-state timestamp.
        // Camera/target refresh guards still require a new full game tick.
        appendControlState(obj);
        if(obj.has("loot_priority_active") && obj.get("loot_priority_active").getAsBoolean()){
            obj.addProperty("phase","LOOTING");obj.addProperty("name","None");obj.addProperty("valid",false);
            obj.addProperty("target_available",false);
        }
        obj.addProperty("control_observed_ms",now);
        Canvas canvas=client.getCanvas();
        SwingUtilities.invokeLater(() -> publishBridge(obj,canvas));
    }

    private boolean competitivePassEntry(MenuEntry entry)
    {
        String option=entry.getOption()==null ? "" : entry.getOption().replaceAll("<[^>]*>","").trim();
        MenuAction type=entry.getType();
        boolean objectOption=type==MenuAction.GAME_OBJECT_FIRST_OPTION || type==MenuAction.GAME_OBJECT_SECOND_OPTION
                || type==MenuAction.GAME_OBJECT_THIRD_OPTION || type==MenuAction.GAME_OBJECT_FOURTH_OPTION || type==MenuAction.GAME_OBJECT_FIFTH_OPTION;
        return objectOption && entry.getIdentifier()==39640 && "Pass-Through".equalsIgnoreCase(option);
    }

    private JsonObject passEntry(MenuEntry entry)
    {
        JsonObject result=new JsonObject();
        result.addProperty("id",entry.getIdentifier());
        result.addProperty("scene_x",entry.getParam0());
        result.addProperty("scene_y",entry.getParam1());
        result.addProperty("action","Pass-Through");
        return result;
    }

    private void appendMenuState(JsonObject obj)
    {
        obj.remove("walk_menu");
        obj.remove("drop_menu");
        obj.addProperty("cleanup_version",1);
        obj.remove("chest_menu");
        obj.remove("barrier_menu");
        obj.remove("barrier_hover");
        obj.remove("menu_debug");
        MenuEntry[] hoverEntries=client.getMenuEntries();
        if (!client.isMenuOpen() && hoverEntries.length>0 && competitivePassEntry(hoverEntries[hoverEntries.length-1]))
        {
            JsonObject hover=passEntry(hoverEntries[hoverEntries.length-1]);
            Point mouse=virtualMousePosition();
            hover.addProperty("mouse_x",mouse.getX());
            hover.addProperty("mouse_y",mouse.getY());
            hover.addProperty("observed_ms",System.currentTimeMillis());
            obj.add("barrier_hover",hover);
        }
        obj.remove("menu_bounds");
        obj.addProperty("menu_open", client.isMenuOpen());
        if (!client.isMenuOpen()) return;
        JsonObject bounds = new JsonObject();
        bounds.addProperty("x", client.getMenuX());
        bounds.addProperty("y", client.getMenuY());
        bounds.addProperty("width", client.getMenuWidth());
        bounds.addProperty("height", client.getMenuHeight());
        obj.add("menu_bounds", bounds);
        MenuEntry[] entries = client.getMenuEntries();
        obj.addProperty("menu_entry_count", entries.length);
        JsonArray debug=new JsonArray();
        for (int i=0;i<entries.length && i<40;i++)
        {
            MenuEntry entry=entries[i];
            JsonObject detail=new JsonObject();
            detail.addProperty("option",entry.getOption());
            detail.addProperty("target",entry.getTarget());
            detail.addProperty("type",entry.getType().name());
            detail.addProperty("id",entry.getIdentifier());
            detail.addProperty("scene_x",entry.getParam0());
            detail.addProperty("scene_y",entry.getParam1());
            debug.add(detail);
        }
        obj.add("menu_debug",debug);
        if (client.isMenuScrollable() || entries.length==0 || client.getMenuHeight()!=entries.length*15+22) return;
        Tile selected = client.getSelectedSceneTile();
        Point scene = selected == null ? null : selected.getSceneLocation();
        for (int i=0; i<entries.length; i++)
        {
            MenuEntry entry = entries[i];
            int rowY=client.getMenuY()+26+15*(entries.length-1-i);
            if (("Drop".equalsIgnoreCase(entry.getOption()) || "Discard".equalsIgnoreCase(entry.getOption())) && entry.getParam1()==WidgetInfo.INVENTORY.getId()
                    && entry.getParam0()>=0 && entry.getParam0()<28 && entry.getItemId()>0)
            {
                ItemContainer inv=client.getItemContainer(InventoryID.INVENTORY);
                Item[] contents=inv==null?new Item[0]:inv.getItems();
                int slot=entry.getParam0();
                if (slot<contents.length && contents[slot]!=null && contents[slot].getId()==entry.getItemId())
                {
                    JsonObject drop=new JsonObject();drop.addProperty("item_id",entry.getItemId());
                    drop.addProperty("action",entry.getOption());
                    drop.addProperty("slot",slot+1);drop.addProperty("x",client.getMenuX()+client.getMenuWidth()/2);
                    drop.addProperty("y",rowY);obj.add("drop_menu",drop);
                }
            }
            if (entry.getType()==MenuAction.GAME_OBJECT_FIRST_OPTION && entry.getIdentifier()==29069 && "Open".equalsIgnoreCase(entry.getOption()))
            {
                JsonObject chest = new JsonObject();
                chest.addProperty("id",entry.getIdentifier());
                chest.addProperty("scene_x",entry.getParam0());
                chest.addProperty("scene_y",entry.getParam1());
                chest.addProperty("x",client.getMenuX()+client.getMenuWidth()/2);
                chest.addProperty("y",rowY);
                obj.add("chest_menu",chest);
            }
            if (competitivePassEntry(entry))
            {
                JsonObject barrier=passEntry(entry);
                barrier.addProperty("x",client.getMenuX()+client.getMenuWidth()/2);
                barrier.addProperty("y",rowY);
                obj.add("barrier_menu",barrier);
            }
            if (scene == null || entry.getType()!=MenuAction.WALK || !"Walk here".equalsIgnoreCase(entry.getOption())) continue;
            int y=client.getMenuY()+26+15*(entries.length-1-i);
            JsonObject menu = new JsonObject();
            // WALK entry parameters need not be scene coordinates. Read the
            // actual selected scene tile instead of interpreting menu parameters.
            menu.addProperty("scene_x", scene.getX());
            menu.addProperty("scene_y", scene.getY());
            menu.addProperty("raw_param0", entry.getParam0());
            menu.addProperty("raw_param1", entry.getParam1());
            menu.addProperty("x", client.getMenuX()+client.getMenuWidth()/2);
            menu.addProperty("y", y);
            obj.add("walk_menu", menu);
        }
    }

    private int lmsKeyCount()
    {
        ItemContainer inventory=client.getItemContainer(InventoryID.INVENTORY);
        if (inventory==null) return 0;
        int count=0;
        for (Item item:inventory.getItems())
        {
            if (item==null || item.getId()<0) continue;
            String name=client.getItemDefinition(item.getId()).getName();
            if ("Bloody key".equalsIgnoreCase(name) || "Bloodier key".equalsIgnoreCase(name)) count+=item.getQuantity();
        }
        return count;
    }

    static boolean killLootConfirmed(int keys,int previousKeys,int kills,int previousKills){
        return keys>previousKeys || kills>previousKills;
    }

    private boolean hasLmsKey() { return lmsKeyCount()>0; }

    private boolean postKillLootPending(Player local,int keys)
    {
        return keys>0 && client.getTickCount()<postKillLootUntil && !combatEngagedNow(local);
    }

    private boolean combatEngagedNow(Player local)
    {
        if (local==null) return false;
        Actor actor=local.getInteracting();
        if (actor instanceof Player && !actor.isDead() && actor.getHealthRatio()!=0
                &&(!hasLmsKey()||lockedOpponentName!=null&&lockedOpponentName.equals(actor.getName()))) return true;
        for (Player player:client.getPlayers())
            if (player!=null && player!=local && !player.isDead() && player.getHealthRatio()!=0 && player.getInteracting()==local) return true;
        return false;
    }

    private boolean combatEngaged(Player local)
    {
        if (local==null || !client.isInInstancedRegion()) {lastCombatTick=-100000;return false;}
        boolean engaged=combatEngagedNow(local);
        if (engaged) {lastCombatTick=client.getTickCount();lootReadyTick=client.getTickCount()+2;}
        return engaged || client.getTickCount()-lastCombatTick<10;
    }

    private boolean incomingAttacker(Player local)
    {
        for(Player player:client.getPlayers())
            if(player!=null&&player!=local&&!player.isDead()&&player.getHealthRatio()!=0&&player.getInteracting()==local)return true;
        return false;
    }

    private boolean activeLockedFight(Player local)
    {
        if(local==null||lockedOpponentName==null)return false;
        for(Player player:client.getPlayers())
            if(player!=null&&lockedOpponentName.equals(player.getName())&&!player.isDead()&&player.getHealthRatio()!=0
                    &&(player.getInteracting()==local||local.getInteracting()==player||client.getTickCount()-lastCombatTick<10))return true;
        return false;
    }

    private boolean cratePriority(Player local,int keys)
    {
        return local!=null&&CratePriorityPolicy.reserve(keys,awaitingKillKey&&client.getTickCount()<killKeyWaitUntil,
                incomingAttacker(local),activeLockedFight(local));
    }

    private void appendLootState(JsonObject obj)
    {
        obj.addProperty("loot_version", 2);
        obj.addProperty("crate_navigation_version",1);
        obj.addProperty("crate_open_version",1);
        Player local = client.getLocalPlayer();
        boolean priority=cratePriority(local,lmsKeyCount());
        obj.addProperty("loot_priority_version",1);
        obj.addProperty("loot_priority_active",priority);
        obj.addProperty("awaiting_kill_key",awaitingKillKey&&client.getTickCount()<killKeyWaitUntil);
        obj.addProperty("fog_damage_recent",client.getTickCount()<fogDamageUntil);
        obj.addProperty("fog_danger",fogDanger());
        boolean engaged=combatEngaged(local);
        if (client.getTickCount()<postKillLootUntil && hasLmsKey())
            engaged=combatEngagedNow(local) || client.getTickCount()<lootReadyTick;
        if(priority)engaged=false;
        obj.addProperty("post_kill_loot_window",client.getTickCount()<postKillLootUntil);
        obj.addProperty("combat_engaged", engaged);
        JsonArray chests = new JsonArray();
        obj.add("loot_chests", chests);
        if (local == null || !client.isInInstancedRegion() || !hasLmsKey() || engaged) return;
        Tile[][] tiles = local.getWorldView().getScene().getTiles()[local.getWorldLocation().getPlane()];
        Set<GameObject> seen = Collections.newSetFromMap(new IdentityHashMap<GameObject, Boolean>());
        for (Tile[] row : tiles) for (Tile tile : row)
        {
            if (tile == null) continue;
            for (GameObject object : tile.getGameObjects())
            {
                if (object == null || object.getId()!=29069 || !seen.add(object)) continue;
                int distance = object.getWorldLocation().distanceTo(local.getWorldLocation());
                if (distance>18) continue;
                JsonObject hint=new JsonObject();
                hint.addProperty("id",object.getId());hint.addProperty("distance",distance);
                hint.addProperty("scene_x",object.getSceneMinLocation().getX());
                hint.addProperty("scene_y",object.getSceneMinLocation().getY());
                hint.addProperty("world_x",object.getWorldLocation().getX());
                hint.addProperty("world_y",object.getWorldLocation().getY());
                hint.addProperty("plane",object.getWorldLocation().getPlane());
                Point minimap=Perspective.localToMinimap(client,object.getLocalLocation());
                if(minimap!=null && net.runelite.client.plugins.microbot.util.walker.Rs2MiniMap.isPointInsideMinimap(minimap)
                        && (!obj.has("loot_chest_hint") || distance<obj.getAsJsonObject("loot_chest_hint").get("distance").getAsInt()))
                    obj.add("loot_chest_hint",hint);
                if(distance>12)continue;
                Shape box = object.getClickbox();
                if (box == null) continue;
                Rectangle bounds = box.getBounds();
                int x=(int)bounds.getCenterX(), y=(int)bounds.getCenterY();
                if (!box.contains(x,y)) continue;
                if (x<client.getViewportXOffset()+4 || x>=client.getViewportXOffset()+client.getViewportWidth()-4
                        || y<client.getViewportYOffset()+4 || y>=client.getViewportYOffset()+client.getViewportHeight()-4) continue;
                JsonObject chest = new JsonObject();
                chest.addProperty("id", object.getId());
                chest.addProperty("distance", distance);
                chest.addProperty("scene_x", object.getSceneMinLocation().getX());
                chest.addProperty("scene_y", object.getSceneMinLocation().getY());
                JsonObject point = new JsonObject();
                point.addProperty("x",x); point.addProperty("y",y);
                chest.add("point",point);
                chests.add(chest);
            }
        }
    }

    private JsonObject competitiveBarrier(TileObject object, Player local)
    {
        if (object==null || object.getId()!=39640 || object.getWorldLocation().distanceTo(local.getWorldLocation())>12) return null;
        ObjectComposition definition = client.getObjectDefinition(object.getId());
        boolean pass = false;
        for (String action : definition.getActions())
            if ("Pass-Through".equalsIgnoreCase(action)) pass = true;
        if (!pass) return null;
        JsonObject barrier = new JsonObject();
        barrier.addProperty("id",object.getId());
        barrier.addProperty("action","Pass-Through");
        barrier.addProperty("distance",object.getWorldLocation().distanceTo(local.getWorldLocation()));
        Point scene = object instanceof GameObject ? ((GameObject)object).getSceneMinLocation()
                : new Point(object.getLocalLocation().getSceneX(),object.getLocalLocation().getSceneY());
        barrier.addProperty("scene_x",scene.getX());
        barrier.addProperty("scene_y",scene.getY());
        Point maximum=object instanceof GameObject ? ((GameObject)object).getSceneMaxLocation() : scene;
        barrier.addProperty("scene_max_x",maximum.getX());
        barrier.addProperty("scene_max_y",maximum.getY());
        Shape box=object.getClickbox();
        if (box!=null)
        {
            Rectangle bounds=box.getBounds();
            int x=(int)bounds.getCenterX(),y=(int)bounds.getCenterY();
            if (box.contains(x,y) && x>=client.getViewportXOffset()+4 && x<client.getViewportXOffset()+client.getViewportWidth()-4
                    && y>=client.getViewportYOffset()+4 && y<client.getViewportYOffset()+client.getViewportHeight()-4)
            {
                JsonObject point=new JsonObject();
                point.addProperty("x",x);point.addProperty("y",y);
                barrier.add("point",point);
            }
        }
        return barrier;
    }

    private void appendLobbyReachability(JsonObject obj,Player local)
    {
        WorldPoint origin=local.getWorldLocation();
        obj.add("lobby_tile",worldTile(origin));
        JsonArray reachable=new JsonArray();
        java.util.ArrayDeque<WorldPoint> queue=new java.util.ArrayDeque<>();
        Set<WorldPoint> seen=new java.util.HashSet<>();queue.add(origin);seen.add(origin);
        while (!queue.isEmpty() && seen.size()<1200)
        {
            WorldPoint at=queue.removeFirst();reachable.add(worldTile(at));
            WorldArea area=new WorldArea(at,1,1);
            for (int dx=-1;dx<=1;dx++) for (int dy=-1;dy<=1;dy++)
            {
                if (dx==0 && dy==0) continue;
                WorldPoint next=new WorldPoint(at.getX()+dx,at.getY()+dy,at.getPlane());
                if (seen.contains(next) || next.distanceTo(origin)>16) continue;
                LocalPoint lp=LocalPoint.fromWorld(local.getWorldView(),next);
                if (lp==null || lp.getSceneX()<1 || lp.getSceneY()<1 || lp.getSceneX()>102 || lp.getSceneY()>102
                        || !area.canTravelInDirection(local.getWorldView(),dx,dy)) continue;
                seen.add(next);queue.add(next);
            }
        }
        obj.add("lobby_reachable",reachable);
    }

    private void appendSessionState(JsonObject obj)
    {
        obj.remove("lms_points");
        if(client.getGameState()==GameState.LOGGED_IN){
            long account=client.getAccountHash();
            if(account!=pointsAccountHash){
                lmsRewardPoints=null;pointsVerified=false;pointsWasInMatch=false;pointsAccountHash=account;
                pointsAwardedForMatch=false;pointsReliableBeforeMatch=false;pointsMatchRecentUntil=-1;
            }
            boolean inMatch=client.isInInstancedRegion()&&client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_INGAME)>0;
            if(inMatch&&!pointsWasInMatch){pointsAwardedForMatch=false;pointsReliableBeforeMatch=pointsVerified;}
            if(inMatch)pointsMatchRecentUntil=client.getTickCount()+100;
            if(pointsWasInMatch&&!inMatch&&!pointsAwardedForMatch)pointsVerified=false;
            pointsWasInMatch=inMatch;
            Widget total=client.getWidget(InterfaceID.BrRewardShop.TOTAL);
            Integer observed=total==null||total.isHidden()?null:LMSRewardPoints.parse(total.getText());
            if(observed!=null){lmsRewardPoints=observed;pointsVerified=true;}
            if(lmsRewardPoints!=null)obj.addProperty("lms_points",lmsRewardPoints);
        }
        obj.addProperty("lms_points_verified",pointsVerified&&client.getGameState()==GameState.LOGGED_IN);
        obj.addProperty("travel_version",2);
        obj.addProperty("kills_version",1);
        obj.addProperty("match_kills",client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_KILLCOUNT));
        obj.addProperty("reentry_version",1);
        obj.addProperty("camera_version",1);
        obj.addProperty("camera_recovery_version",1);
        obj.addProperty("camera_yaw",client.getCameraYaw());
        obj.addProperty("camera_pitch",client.getCameraPitch());
        obj.addProperty("in_instance",client.isInInstancedRegion());
        Player local=client.getLocalPlayer();
        if (local==null || client.isInInstancedRegion()) return;
        Tile[][] tiles=local.getWorldView().getScene().getTiles()[local.getWorldLocation().getPlane()];
        for (Tile[] row:tiles) for (Tile tile:row)
        {
            if (tile==null) continue;
            for (GameObject object:tile.getGameObjects())
            {
                JsonObject barrier=competitiveBarrier(object,local);
                if (barrier!=null) { obj.add("competitive_barrier",barrier); appendLobbyReachability(obj,local); return; }
            }
            for (TileObject object:new TileObject[]{tile.getWallObject(),tile.getDecorativeObject(),tile.getGroundObject()})
            {
                JsonObject barrier=competitiveBarrier(object,local);
                if (barrier!=null) { obj.add("competitive_barrier",barrier); appendLobbyReachability(obj,local); return; }
            }
        }
    }

    private int groundOverlayCacheTick=-1;
    private WorldPoint groundOverlayOrigin;
    private JsonArray groundOverlayCache=new JsonArray();
    static boolean groundItemAvailable(TileItem item){return item!=null&&item.getQuantity()>0&&(!item.isPrivate()||item.getOwnership()==TileItem.OWNERSHIP_SELF);}
    private void appendGroundLoot(JsonObject obj){
        obj.addProperty("inventory_room_version",1);
        obj.addProperty("ground_loot_version",1);JsonArray items=new JsonArray();obj.add("ground_loot",items);
        Player local=client.getLocalPlayer();
        if(local==null||!client.isInInstancedRegion()||client.getVarbitValue(net.runelite.api.gameval.VarbitID.BR_INGAME)<=0)return;
        WorldPoint origin=local.getWorldLocation();
        if(groundOverlayCacheTick==client.getTickCount()&&origin.equals(groundOverlayOrigin)){obj.add("ground_loot",groundOverlayCache.deepCopy());return;}
        groundOverlayCacheTick=client.getTickCount();groundOverlayOrigin=origin;groundOverlayCache=items;
        Map<WorldPoint,Integer> reached=new java.util.LinkedHashMap<>();java.util.ArrayDeque<WorldPoint> queue=new java.util.ArrayDeque<>();
        reached.put(origin,0);queue.add(origin);
        while(!queue.isEmpty()){
            WorldPoint point=queue.removeFirst();int steps=reached.get(point);
            LocalPoint lp=LocalPoint.fromWorld(local.getWorldView(),point);if(lp==null)continue;
            Tile[][] scene=local.getWorldView().getScene().getTiles()[point.getPlane()];
            int x=lp.getSceneX(),y=lp.getSceneY();if(x<0||y<0||x>=scene.length||scene[x]==null||y>=scene[x].length||scene[x][y]==null)continue;
            JsonObject projection=coverTile(point,local);
            if(projection!=null&&scene[x][y].getGroundItems()!=null)for(TileItem item:scene[x][y].getGroundItems()){
                if(!groundItemAvailable(item))continue;
                net.runelite.api.ItemComposition definition=itemManager.getItemComposition(item.getId());
                if(definition.getNote()!=-1||MicrobotInputServer.equipmentAction(definition.getInventoryActions())==null)continue;
                JsonObject entry=projection.deepCopy();entry.addProperty("id",item.getId());entry.addProperty("name",definition.getName());
                entry.addProperty("quantity",item.getQuantity());entry.addProperty("available",true);entry.addProperty("path_steps",steps);
                appendEquipmentStats(entry,item.getId());if(entry.has("equip_slot"))items.add(entry);
                if(items.size()>=48)return;
            }
            if(steps>=4)continue;
            for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
                if(dx==0&&dy==0)continue;WorldPoint next=new WorldPoint(point.getX()+dx,point.getY()+dy,point.getPlane());
                if(!reached.containsKey(next)&&new WorldArea(point,1,1).canTravelInDirection(local.getWorldView(),dx,dy)){
                    reached.put(next,steps+1);queue.add(next);
                }
            }
        }
    }

    private void appendEquipmentStats(JsonObject entry, int id)
    {
        ItemStats stats = itemManager.getItemStats(id);
        ItemEquipmentStats equip = stats == null ? null : stats.getEquipment();
        if (equip == null) return;
        entry.addProperty("equip_slot", equip.getSlot());
        entry.addProperty("range_attack", equip.getArange());
        entry.addProperty("magic_attack", equip.getAmagic());
        entry.addProperty("melee_attack", Math.max(equip.getAstab(), Math.max(equip.getAslash(), equip.getAcrush())));
        entry.addProperty("strength_bonus", equip.getStr());
        entry.addProperty("range_strength", equip.getRstr());
        entry.addProperty("magic_damage", equip.getMdmg());
        entry.addProperty("two_handed", equip.isTwoHanded());
        entry.addProperty("attack_speed", equip.getAspeed());
        entry.addProperty("defence_stab", equip.getDstab());
        entry.addProperty("defence_slash", equip.getDslash());
        entry.addProperty("defence_crush", equip.getDcrush());
        entry.addProperty("defence_magic", equip.getDmagic());
        entry.addProperty("defence_range", equip.getDrange());
        entry.addProperty("prayer_bonus", equip.getPrayer());
    }

    private void appendControlState(JsonObject obj)
    {
        obj.addProperty("tick_scheduler_version",1);
        obj.addProperty("game_tick",client.getTickCount());
        obj.addProperty("game_tick_ms",gameTickMillis);
        obj.addProperty("attack_animation_tick",observedAttackTick);
        obj.addProperty("attack_animation_id",observedAttackAnimationId);
        obj.addProperty("recovery_gear_version",1);
        obj.addProperty("control_version", 2);
        obj.addProperty("switch_version",1);
        appendOffensivePrayers(obj);
        appendProtectionPrayers(obj);
        appendTargetAvailability(obj);
        obj.addProperty("widget_selected",client.isWidgetSelected());
        obj.addProperty("spec_energy",client.getVarpValue(VarPlayer.SPECIAL_ATTACK_PERCENT)/10);
        obj.addProperty("my_hp",client.getBoostedSkillLevel(Skill.HITPOINTS));
        obj.addProperty("my_prayer",getActiveProtectionPrayer());
        obj.addProperty("potion_version", 1);
        appendSessionState(obj);
        appendLootState(obj);
        appendGroundLoot(obj);
        obj.addProperty("combat_version", 1);
        appendMovement(obj);
        obj.addProperty("spec_enabled", client.getVarpValue(VarPlayer.SPECIAL_ATTACK_ENABLED) == 1);
        obj.add("spec_button", widgetBounds(client.getWidget(InterfaceID.CombatInterface.SPECIAL_ATTACK)));
        JsonObject skills = new JsonObject();
        for (Skill skill : new Skill[]{Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC, Skill.PRAYER, Skill.HITPOINTS})
        {
            JsonObject levels = new JsonObject();
            levels.addProperty("base", client.getRealSkillLevel(skill));
            levels.addProperty("boosted", client.getBoostedSkillLevel(skill));
            skills.add(skill.name().toLowerCase(java.util.Locale.ROOT), levels);
        }
        obj.add("skills", skills);
        obj.addProperty("menu_open", client.isMenuOpen());
        JsonObject tabs = new JsonObject();
        tabs.add("inventory", widgetBounds(client.getWidget(WidgetInfo.FIXED_VIEWPORT_INVENTORY_TAB)));
        tabs.add("prayer", widgetBounds(client.getWidget(WidgetInfo.FIXED_VIEWPORT_PRAYER_TAB)));
        tabs.add("magic", widgetBounds(client.getWidget(WidgetInfo.FIXED_VIEWPORT_MAGIC_TAB)));
        tabs.add("combat", widgetBounds(client.getWidget(WidgetInfo.FIXED_VIEWPORT_COMBAT_TAB)));
        obj.add("tabs", tabs);
        JsonObject hotkeys=new JsonObject();
        net.runelite.client.plugins.microbot.globval.enums.InterfaceTab[] supported={
            net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.INVENTORY,
            net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.PRAYER,
            net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.MAGIC,
            net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.COMBAT};
        String[] names={"inventory","prayer","magic","combat"};
        int active=client.getVarcIntValue(VarClientInt.INVENTORY_TAB);
        obj.addProperty("active_tab","unknown");
        for(int index=0;index<supported.length;index++){
            hotkeys.addProperty(names[index],tabKeyCode(client.getVarbitValue(supported[index].getHotkeyVarbit())));
            if(active==supported[index].getVarcIntIndex())obj.addProperty("active_tab",names[index]);
        }
        obj.addProperty("tab_hotkey_version",1);
        obj.addProperty("layout_controls_version",1);
        obj.addProperty("equipment_action_version",1);
        obj.addProperty("direct_protection_version",1);
        obj.add("tab_hotkeys",hotkeys);
        Widget inventory = client.getWidget(WidgetInfo.INVENTORY);
        obj.addProperty("inventory_visible", inventory != null && !inventory.isHidden());
        JsonArray items = new JsonArray();
        ItemContainer container = client.getItemContainer(InventoryID.INVENTORY);
        if (container != null)
        {
            Item[] contents = container.getItems();
            for (int slot = 0; slot < contents.length; slot++)
            {
                Item item = contents[slot];
                if (item == null || item.getId() < 0 || item.getQuantity() <= 0) continue;
                JsonObject entry = new JsonObject();
                entry.addProperty("slot", slot + 1);
                entry.addProperty("id", item.getId());
                entry.addProperty("quantity", item.getQuantity());
                entry.addProperty("name", client.getItemDefinition(item.getId()).getName());
                Widget child = inventory == null ? null : inventory.getChild(slot);
                if (child != null && child.getItemId() == item.getId())
                    entry.add("point", widgetBounds(child));
                appendEquipmentStats(entry, item.getId());
                items.add(entry);
            }
        }
        obj.add("inventory", items);
        ItemContainer equipment = client.getItemContainer(InventoryID.EQUIPMENT);
        JsonArray equipped = new JsonArray();
        if (equipment != null)
        {
            Item[] contents = equipment.getItems();
            for (int slot = 0; slot < contents.length; slot++)
            {
                Item item = contents[slot];
                if (item == null || item.getId() < 0 || item.getQuantity() <= 0) continue;
                JsonObject entry = new JsonObject();
                entry.addProperty("id", item.getId());
                entry.addProperty("equip_slot", slot);
                entry.addProperty("quantity", item.getQuantity());
                entry.addProperty("name", client.getItemDefinition(item.getId()).getName());
                appendEquipmentStats(entry, item.getId());
                equipped.add(entry);
            }
        }
        obj.add("equipment", equipped);
        Item weapon = equipment == null ? null : equipment.getItem(3);
        String weaponName = weapon == null || weapon.getId() < 0 ? "None" : client.getItemDefinition(weapon.getId()).getName();
        obj.addProperty("weapon_name", weaponName);
        int equippedInterval=currentWeaponIntervalMillis();
        obj.addProperty("equipped_attack_interval_ms",equippedInterval);
        obj.addProperty("attack_interval_ms", cooldownIntervalMillis(attackAnimationMillis,
                observedAttackIntervalMillis,equippedInterval));
        obj.addProperty("attack_timing_version",1);
        obj.addProperty("weapon_requires_spell", weaponName.toLowerCase(java.util.Locale.ROOT).contains("staff")
                || weaponName.toLowerCase(java.util.Locale.ROOT).contains("wand"));
        Widget selected = client.isWidgetSelected() ? client.getSelectedWidget() : null;
        String selectedName = selected == null ? "" : selected.getName();
        obj.addProperty("selected_spell", selectedName == null ? "" : selectedName.replaceAll("<[^>]*>", "").trim());
        Set<Widget> visited = Collections.newSetFromMap(new IdentityHashMap<Widget, Boolean>());
        obj.addProperty("ice_barrage_selected", selected != null
                && selected.getId() == InterfaceID.MagicSpellbook.ICE_BARRAGE);
        // Prefer the canonical component ID. Label/action searches are a fallback.
        Widget spell = client.getWidget(InterfaceID.MagicSpellbook.ICE_BARRAGE);
        if (spellPoint(spell) == null) spell = null;
        Widget[] roots = client.getWidgetRoots();
        if (spell == null && roots != null)
            for (Widget root : roots)
            {
                spell = findCastSpell(root, "Ice Barrage", visited, 0);
                if (spell != null) break;
            }
        obj.add("ice_barrage", spellPoint(spell));
        obj.addProperty("blood_barrage_version",1);
        obj.addProperty("blood_barrage_selected",selected!=null && selected.getId()==InterfaceID.MagicSpellbook.BLOOD_BARRAGE);
        Widget blood=client.getWidget(InterfaceID.MagicSpellbook.BLOOD_BARRAGE);
        obj.add("blood_barrage",spellPoint(blood));

        Widget spellLayer=client.getWidget(InterfaceID.MagicSpellbook.SPELLLAYER);
        if(spellLayer!=null && !spellLayer.isHidden()){
            Rectangle bounds=spellLayer.getBounds();
            JsonObject panel=new JsonObject();
            panel.addProperty("x",bounds.x);panel.addProperty("y",bounds.y);
            panel.addProperty("width",bounds.width);panel.addProperty("height",bounds.height);
            obj.add("spell_panel",panel);
        }
    }

    private synchronized void writeBridge(
            String name, String phase, int x, int y, boolean valid,
            String enemyStyle, String enemyPrayer, String myPrayer,
            int boostedStr, int boostedRng, int myHp, int specEnergy, int enemyDist
    )
    {
        JsonObject obj = new JsonObject();
        obj.addProperty("schema_version", 2);
        obj.addProperty("microbot_input_version",1);
        obj.addProperty("competitive_entry_version",1);obj.addProperty("combat_walk_version",1);
        obj.addProperty("companion_version",3);
        appendControlState(obj);
        obj.addProperty("timestamp_ms", System.currentTimeMillis());
        obj.addProperty("process_id", ProcessHandle.current().pid());
        obj.addProperty("canvas_width", client.getCanvasWidth());
        obj.addProperty("canvas_height", client.getCanvasHeight());
        obj.addProperty("viewport_x", client.getViewportXOffset());
        obj.addProperty("viewport_y", client.getViewportYOffset());
        obj.addProperty("viewport_width", client.getViewportWidth());
        obj.addProperty("viewport_height", client.getViewportHeight());
        obj.addProperty("resized", client.isResized());
        Player local = client.getLocalPlayer();
        Actor interacting = local == null ? null : local.getInteracting();
        obj.addProperty("interacting_name", interacting == null ? "None" : interacting.getName());
        obj.addProperty("name", name);
        if ("WAITING".equals(phase) && obj.has("competitive_barrier")) phase="REQUEUE";
        obj.addProperty("phase", phase);
        obj.addProperty("x", x);
        obj.addProperty("y", y);
        obj.addProperty("valid", valid);
        obj.addProperty("enemy_style", enemyStyle);
        obj.addProperty("enemy_prayer", enemyPrayer);
        obj.addProperty("my_prayer", myPrayer);
        obj.addProperty("boosted_str", boostedStr);
        obj.addProperty("boosted_rng", boostedRng);
        obj.addProperty("my_hp", myHp);
        obj.addProperty("spec_energy", specEnergy);
        obj.addProperty("enemy_distance", enemyDist);
        appendFogNavigation(obj);
        // An available opponent is not an active fight. Keep travel ownership until
        // an actual interaction/threat interrupts it; retain post-kill chest handling.
        if (("SEARCHING".equals(phase)||"COMBAT".equals(phase)) && obj.has("fog_destination")
                && obj.get("fog_distance").getAsInt()>3 && !combatEngaged(local))
            obj.addProperty("phase","NAVIGATING");
        appendProtectionPrayers(obj);
        appendTargetAvailability(obj);

        // Read Swing geometry on the event dispatch thread. Preserve the game-tick
        // timestamp so an overloaded EDT cannot make old target data appear fresh.
        Canvas canvas = client.getCanvas();
        lastGameBridge = obj.deepCopy();
        SwingUtilities.invokeLater(() -> publishBridge(obj, canvas));
    }

    private void publishBridge(JsonObject obj, Canvas canvas)
    {
        obj.addProperty("input_backend","microbot_virtual");
        obj.addProperty("microbot_paused",inputServer==null||inputServer.paused());
        obj.addProperty("microbot_global_paused",InputPauseState.globalPaused());
        obj.addProperty("microbot_pause_epoch",inputServer==null?0:inputServer.epoch());
        obj.addProperty("microbot_local_dead_flag",client.getLocalPlayer()!=null&&client.getLocalPlayer().isDead());
        obj.addProperty("microbot_game_state",client.getGameState().name());
        obj.addProperty("geometry_valid", false);
        try
        {
            Window window = canvas == null ? null : SwingUtilities.getWindowAncestor(canvas);
            if (window != null && canvas.isShowing())
            {
                java.awt.Point origin = canvas.getLocationOnScreen();
                java.awt.Point frame = window.getLocationOnScreen();
                Insets insets = window.getInsets();
                obj.addProperty("canvas_offset_x", origin.x - frame.x - insets.left);
                obj.addProperty("canvas_offset_y", origin.y - frame.y - insets.top);
                obj.addProperty("display_width", canvas.getWidth());
                obj.addProperty("display_height", canvas.getHeight());
                obj.addProperty("awt_client_width", window.getWidth() - insets.left - insets.right);
                obj.addProperty("awt_client_height", window.getHeight() - insets.top - insets.bottom);
                obj.addProperty("geometry_valid", true);
            }
        }
        catch (IllegalComponentStateException e)
        {
            log.debug("Canvas temporarily unavailable", e);
        }

        obj.addProperty("agent_server_attached",agentRoutes!=null&&agentRoutes.attached());
        // Served from memory by GET /lms/state (Agent Server) or the fallback /state route.
        // No disk I/O on the event dispatch thread any more.
        latestSnapshot=obj;
        if (!firstWriteLogged)
        {
            firstWriteLogged = true;
            log.info("[LMS BRIDGE v3] First snapshot published (agent server attached: {})", agentRoutes!=null&&agentRoutes.attached());
        }
    }
}
