package net.runelite.client.plugins.microbot.scootslms;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.mouse.VirtualMouse;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.api.Client;
import net.runelite.api.MenuAction;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.walker.Rs2MiniMap;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;

/** Loopback-only input adapter; all mouse and key input goes through Microbot. */
public final class MicrobotInputServer {
 static final int SPECIAL_ORB_WIDGET=10485795; // Installed Microbot Rs2Combat.setSpecState uses this orb.
 private final Client client;private final Supplier<JsonObject> state;private final Path runtime;
 private final InputRequestGate inputGate=new InputRequestGate();
 private HttpServer server;private PipeServer pipeServer;private ExecutorService executor;private ScheduledExecutorService watchdog;
 private final String token=UUID.randomUUID().toString();private volatile boolean armed=false;
 private volatile long epoch=0,lastHeartbeat=System.nanoTime();
 private static final org.slf4j.Logger stallLog=org.slf4j.LoggerFactory.getLogger(MicrobotInputServer.class);
 private volatile String pauseReason="startup";
 private boolean preparedSkip;
 private final PrayerActivationGuard prayerGuard=new PrayerActivationGuard();
 private final PrayerActivationGuard directPrayerGuard=new PrayerActivationGuard();
 private final PrayerActivationGuard specialStateGuard=new PrayerActivationGuard();
 private Point preparedPoint;
 private NewMenuEntry preparedEntry;
 private net.runelite.api.TileObject preparedRopeRock;
 private boolean preparedRopePickup;
 private String preparedEquipmentAction;
 private java.util.function.Predicate<Player> attackAvailability=player->true;
 void setAttackAvailability(java.util.function.Predicate<Player> predicate){attackAvailability=predicate;}
 private java.util.function.BiConsumer<String,Integer> attackIntentObserver=(target,index)->{};
 void setAttackIntentObserver(java.util.function.BiConsumer<String,Integer> observer){attackIntentObserver=observer;}
 private java.util.function.BiConsumer<String,Integer> attackObserver=(target,tick)->{};
 void setAttackObserver(java.util.function.BiConsumer<String,Integer> observer){attackObserver=observer;}
 private final Set<Integer> held=ConcurrentHashMap.newKeySet();
 public MicrobotInputServer(Client client,Supplier<JsonObject> state,Path runtime){this.client=client;this.state=state;this.runtime=runtime;}
 public synchronized void toggle(){armed=!armed;pauseReason=armed?"running":"F8";epoch++;if(!armed)releaseKeys();}
 public boolean paused(){return !InputPauseState.effectiveArmed(armed,InputPauseState.globalPaused());}
 public long epoch(){return epoch;}
 public void start()throws Exception{
  Files.createDirectories(runtime);
  server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  executor=InputRequestGate.executor();
  server.setExecutor(executor);server.createContext("/input",this::handle);server.createContext("/state",this::handleState);server.start();
  JsonObject endpoint=new JsonObject();endpoint.addProperty("port",server.getAddress().getPort());endpoint.addProperty("token",token);
  endpoint.addProperty("process_id",ProcessHandle.current().pid());
  if(PipeServer.supported()){
   try{pipeServer=new PipeServer(token,state,this::process);pipeServer.start();endpoint.addProperty("pipe",pipeServer.name());stallLog.info("[LMS PIPE] Named pipe ready; controller will prefer it over loopback HTTP");}
   catch(Throwable pipeFailure){pipeServer=null;stallLog.warn("[LMS PIPE] Named pipe unavailable; controller stays on loopback HTTP ({})",pipeFailure.toString());}
  }
  Files.writeString(runtime.resolve("endpoint.json"),endpoint.toString());
  watchdog=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"lms-beta-3-watchdog");t.setDaemon(true);return t;});
  watchdog.scheduleWithFixedDelay(()->{if(HeartbeatClock.expired(System.nanoTime(),lastHeartbeat)&&armed){armed=false;pauseReason="controller heartbeat timeout";epoch++;releaseKeys();recordStall();}},200,200,TimeUnit.MILLISECONDS);
 }
 private void recordStall(){
  try{
   JsonObject evidence=new JsonObject();evidence.addProperty("at_ms",System.currentTimeMillis());
   evidence.addProperty("process_id",ProcessHandle.current().pid());
   evidence.addProperty("heartbeat_gap_ms",HeartbeatClock.ageMillis(System.nanoTime(),lastHeartbeat));
   JsonObject snapshot=state.get();
   if(snapshot!=null){evidence.addProperty("game_tick",string(snapshot,"game_tick","unknown"));
    evidence.addProperty("snapshot_age_ms",System.currentTimeMillis()-snapshot.get("timestamp_ms").getAsLong());}
   long gc=0;for(java.lang.management.GarbageCollectorMXBean bean:java.lang.management.ManagementFactory.getGarbageCollectorMXBeans())gc+=Math.max(0,bean.getCollectionTime());
   evidence.addProperty("gc_total_ms",gc);
   JsonArray threads=new JsonArray();
   for(var entry:Thread.getAllStackTraces().entrySet()){
    String name=entry.getKey().getName();
    if(!(name.equals("Client")||name.startsWith("AWT-EventQueue")||name.startsWith("lms-beta-3-request")))continue;
    if(threads.size()>=8)break;
    JsonObject thread=new JsonObject();thread.addProperty("thread",name);thread.addProperty("state",entry.getKey().getState().name());
    JsonArray stack=new JsonArray();for(int i=0;i<Math.min(12,entry.getValue().length);i++)stack.add(entry.getValue()[i].toString());
    thread.add("stack",stack);threads.add(thread);
   }
   evidence.add("threads",threads);stallLog.warn("[LMS STALL] {}",evidence);
  }catch(RuntimeException diagnosticFailure){stallLog.warn("[LMS STALL] Diagnostic unavailable: {}",diagnosticFailure.toString());}
 }
 public void stop(){armed=false;epoch++;releaseKeys();if(pipeServer!=null)pipeServer.stop();if(server!=null)server.stop(0);if(executor!=null)executor.shutdownNow();if(watchdog!=null)watchdog.shutdownNow();try{Files.deleteIfExists(runtime.resolve("endpoint.json"));}catch(Exception ignored){}}
 private void releaseKeys(){for(Integer key:held){try{Rs2Keyboard.keyRelease(key);}catch(Exception ignored){}}held.clear();}
 private static String string(JsonObject obj,String key,String fallback){try{return obj.get(key).getAsString();}catch(Exception e){return fallback;}}
 private void handle(HttpExchange exchange)throws java.io.IOException{
  JsonObject answer;
  if(!"POST".equals(exchange.getRequestMethod())||!token.equals(exchange.getRequestHeaders().getFirst("X-LMS-Token"))){
   answer=new JsonObject();answer.addProperty("ok",false);answer.addProperty("error","Invalid local controller token");
  }else answer=process(exchange.getRequestBody().readNBytes(16385));
  respond(exchange,answer.get("ok").getAsBoolean()?200:409,answer.toString());
 }
 /** Legacy fallback for the controller when the Agent Server is not running. Served from memory; no bridge file. */
 private void handleState(HttpExchange exchange)throws java.io.IOException{
  if(!"GET".equals(exchange.getRequestMethod())||!token.equals(exchange.getRequestHeaders().getFirst("X-LMS-Token"))){respond(exchange,403,"{\"ok\":false,\"error\":\"Invalid local controller token\"}");return;}
  JsonObject snapshot=state.get();
  respond(exchange,snapshot==null?503:200,snapshot==null?"{\"ok\":false,\"error\":\"No game snapshot yet\"}":snapshot.toString());
 }
 static NewMenuEntry crossingEntry(int actionIndex,int sceneX,int sceneY){
  return new NewMenuEntry().option("Cross-to").target("Rock").type(objectAction(actionIndex)).identifier(29102).param0(sceneX).param1(sceneY).itemId(-1);
 }
 static void respond(HttpExchange exchange,int status,String json)throws java.io.IOException{
  byte[] body=json.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");
  exchange.sendResponseHeaders(status,body.length);try(var out=exchange.getResponseBody()){out.write(body);}
 }
 /** Runs one controller command. Shared by the legacy loopback server and the Agent Server route /lms/input. */
 public JsonObject process(byte[] bytes){
  JsonObject answer=new JsonObject();boolean ownsInput=false;
  try{
   if(bytes.length>16384)throw new IllegalArgumentException("Request too large");
   JsonObject request=new JsonParser().parse(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
   String op=string(request,"op","");
   if(!op.equals("status")){ownsInput=inputGate.enter();if(!ownsInput)throw new IllegalStateException("Input request already in progress; no overlapping control submitted");}
   if(op.equals("status")){
    lastHeartbeat=System.nanoTime();boolean globalPaused=InputPauseState.globalPaused();
    answer.addProperty("native_armed",armed);answer.addProperty("global_paused",globalPaused);
    answer.addProperty("armed",InputPauseState.effectiveArmed(armed,globalPaused));answer.addProperty("epoch",epoch);
    answer.addProperty("pause_reason",InputPauseState.reason(pauseReason,globalPaused));
    answer.addProperty("virtual_mouse",Microbot.getMouse() instanceof VirtualMouse);answer.addProperty("process_id",ProcessHandle.current().pid());
   }else if(op.equals("release")){
    releaseKeys();
   }else{
    if(!armed)throw new IllegalStateException("Microbot controller paused; press F8 in Microbot");
    long requestAge=System.currentTimeMillis()-request.get("created_ms").getAsLong();
    if(requestAge< -250||requestAge>1500)throw new IllegalStateException("Expired input request");
    String error=validateOnClientThread(request);if(error!=null)throw new IllegalStateException(error);
    if(!armed)throw new IllegalStateException("Paused before input submission");
    if(preparedSkip){answer.addProperty("submitted",false);answer.addProperty("reason","Requested state already satisfied or duplicate request suppressed");}
    else if(op.equals("requeue")||op.equals("click")||op.equals("move")||op.equals("walk")||op.equals("crate_walk")||op.equals("crate_open")||op.equals("ground_take")||op.equals("combat_walk")||op.equals("los_walk")||op.equals("cross")){
     if(op.equals("cross"))answer.addProperty("crossing_stage",preparedRopePickup?"pickup":"cross");
     if("true".equals(string(request,"attack","false"))&&preparedEntry!=null)attackIntentObserver.accept(string(request,"target",""),preparedEntry.getIdentifier());
     int x=preparedPoint.getX(),y=preparedPoint.getY();
     if(op.equals("move"))Microbot.getMouse().move(x,y);
     else if(preparedEntry!=null && !"right".equals(string(request,"button","left")))((VirtualMouse)Microbot.getMouse()).quickClick(preparedPoint,preparedEntry);
     else if(op.equals("walk")||op.equals("crate_walk"))((VirtualMouse)Microbot.getMouse()).quickClick(preparedPoint,null);
     else Microbot.getMouse().click(x,y,"right".equals(string(request,"button","left")));
     if("true".equals(string(request,"attack","false")))attackObserver.accept(string(request,"target",""),client.getTickCount());
    }else if(op.equals("cleanup_drop")){
     int id=request.get("old_id").getAsInt();
     String[] actions=client.getItemDefinition(id).getInventoryActions();String action=null;
     if(actions!=null)for(String a:actions)if("Drop".equalsIgnoreCase(a)||"Discard".equalsIgnoreCase(a)){action=a;break;}
     if(action==null||!net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory.interact(id,action))throw new IllegalStateException("Redundant item discard not submitted");
    }else if(op.equals("equip")){
     if(!net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory.interact(request.get("item_id").getAsInt(),preparedEquipmentAction))
      throw new IllegalStateException("Requested equipment no longer available; no replacement slot clicked");
    }else if(op.equals("spec_state")){
     if(!net.runelite.client.plugins.microbot.util.combat.Rs2Combat.setSpecState(request.get("enabled").getAsBoolean(),request.get("minimum_energy").getAsInt()*10))
      throw new IllegalStateException("Native special state not submitted");
    }else if(op.equals("protection")){
     net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer.toggle(protectionControl(string(request,"protection","")));
    }else if(op.equals("tab")){
     if(!Rs2Tab.switchTo(supportedTab(string(request,"tab",""))))throw new IllegalStateException("Microbot tab switch not submitted");
    }else if(op.equals("key_down")){
     int key=request.get("key").getAsInt();if(!Set.of(27,37,38,39,40,112,113,114,115,116,117,118,119,120,121,122,123).contains(key))throw new IllegalArgumentException("Unsupported game key");
     held.add(key);Rs2Keyboard.keyHold(key);
    }else throw new IllegalArgumentException("Unsupported command");
   }
   answer.addProperty("ok",true);
  }catch(Exception exception){answer.addProperty("ok",false);answer.addProperty("error",String.valueOf(exception.getMessage()));}
  finally{if(ownsInput)inputGate.leave();}
  return answer;
 }
 private String validateOnClientThread(JsonObject request)throws Exception{
  CompletableFuture<String> checked=new CompletableFuture<>();
  Microbot.getClientThread().invokeLater(()->{
   if(checked.isDone())return;
   try{checked.complete(validate(request));}catch(Exception e){checked.complete(e.getMessage());}
  });
  try{return checked.get(800,TimeUnit.MILLISECONDS);}
  catch(TimeoutException timeout){checked.cancel(false);throw timeout;}
 }
 String playerNotReadyReason(){
  if(client.getGameState()!=net.runelite.api.GameState.LOGGED_IN)return "Waiting for logged-in game state";
  if(client.getLocalPlayer()==null)return "Waiting for local player";
  // Actor.isDead can remain latched on the respawned local actor in Microbot.
  // Current local HP is the authoritative availability check for local input.
  if(client.getBoostedSkillLevel(net.runelite.api.Skill.HITPOINTS)<=0)return "Waiting for positive HP after death";
  return null;
 }
 static boolean gasDanger(JsonObject data){return (data.has("fog_danger")&&data.get("fog_danger").getAsBoolean())||(data.has("fog_damage_recent")&&data.get("fog_damage_recent").getAsBoolean());}
 static boolean sameTile(JsonObject a,JsonObject b){
  if(a==null||b==null)return false;
  for(String key:new String[]{"world_x","world_y","plane"})if(!a.has(key)||!a.get(key).equals(b.get(key)))return false;
  return true;
 }
 static String specialEnableReason(String phase,boolean targetMatches,boolean available,boolean weaponMatches,int energy,int cost){
  if(!"COMBAT".equals(phase)||!targetMatches||!available)return "Special target or phase changed";
  if(!weaponMatches)return "Special weapon changed before arming";
  if(cost<0||cost>100||energy<cost)return "Insufficient special energy";
  return null;
 }
 static boolean underPlanAllowed(JsonObject planned,JsonObject current){
  return "true".equals(string(planned,"requires_freeze","false"))
      && sameTile(planned.getAsJsonObject("tile"),current.getAsJsonObject("enemy_tile"))
      && sameTile(planned.getAsJsonObject("enemy"),current.getAsJsonObject("enemy_tile"));
 }
 static int tileDistance(JsonObject a,JsonObject b){
  return Math.max(Math.abs(a.get("world_x").getAsInt()-b.get("world_x").getAsInt()),Math.abs(a.get("world_y").getAsInt()-b.get("world_y").getAsInt()));
 }
 static boolean spacingPlanAllowed(JsonObject planned,JsonObject current,JsonObject candidate){
  if(!"false".equals(string(planned,"requires_freeze","true"))||candidate==null
      ||!sameTile(planned.getAsJsonObject("enemy"),current.getAsJsonObject("enemy_tile"))
      ||!candidate.has("enemy_line_of_sight")||!candidate.get("enemy_line_of_sight").getAsBoolean()
      ||current.get("my_hp").getAsInt()<=45||gasDanger(current))return false;
  JsonObject origin=planned.getAsJsonObject("origin"),enemy=current.getAsJsonObject("enemy_tile"),tile=planned.getAsJsonObject("tile");
  if(tileDistance(origin,tile)!=1||tileDistance(tile,enemy)==0||tileDistance(tile,enemy)!=tileDistance(origin,enemy))return false;
  String style=EnemyWeaponStyle.fromName(string(current,"weapon_name",""));
  if(style.equals("MELEE")&&Math.abs(tile.get("world_x").getAsInt()-enemy.get("world_x").getAsInt())+Math.abs(tile.get("world_y").getAsInt()-enemy.get("world_y").getAsInt())!=1)return false;
  return style.equals("MELEE")||style.equals("RANGED")||style.equals("MAGIC");
 }
 static NewMenuEntry groundEntry(Point point){
  // Match installed Rs2WalkerMovement.dispatchSceneWalk: WALK parameters are canvas coordinates.
  return new NewMenuEntry().option("Walk here").type(MenuAction.WALK).identifier(0).itemId(0).param0(point.getX()).param1(point.getY());
 }
 static NewMenuEntry playerEntry(Player player,boolean cast){
  return new NewMenuEntry().option(cast?"Cast":"Attack").target(player.getName()).identifier(player.getId())
      .type(cast?MenuAction.WIDGET_TARGET_ON_PLAYER:MenuAction.PLAYER_SECOND_OPTION)
      .param0(0).param1(0).itemId(-1).actor(player);
 }
 static boolean crossingMatches(JsonObject request,JsonObject current){
  if(!current.has("fog_crossing"))return false;
  JsonObject rock=current.getAsJsonObject("fog_crossing");
  if(!"Cross-to".equals(string(rock,"action",""))||rock.get("id").getAsInt()!=29102)return false;
  for(String key:new String[]{"id","scene_x","scene_y","world_x","world_y","plane"})
   if(!request.has(key)||!rock.has(key)||!request.get(key).equals(rock.get(key)))return false;
  return true;
 }
 static MenuAction objectAction(int index){
  switch(index){case 0:return MenuAction.GAME_OBJECT_FIRST_OPTION;case 1:return MenuAction.GAME_OBJECT_SECOND_OPTION;
   case 2:return MenuAction.GAME_OBJECT_THIRD_OPTION;case 3:return MenuAction.GAME_OBJECT_FOURTH_OPTION;
   case 4:return MenuAction.GAME_OBJECT_FIFTH_OPTION;default:throw new IllegalArgumentException("Invalid object action");}
 }
 static InterfaceTab supportedTab(String name){
  switch(name){case "inventory":return InterfaceTab.INVENTORY;case "prayer":return InterfaceTab.PRAYER;
   case "magic":return InterfaceTab.MAGIC;case "combat":return InterfaceTab.COMBAT;
   default:throw new IllegalArgumentException("Unsupported tab");}
 }
 static String equipmentAction(String[] actions){
  if(actions!=null)for(String action:actions)
   if("Wield".equalsIgnoreCase(action)||"Wear".equalsIgnoreCase(action)||"Equip".equalsIgnoreCase(action))return action;
  return null;
 }
 static void clearInventorySelection(Client client,String tab){
  if("inventory".equals(tab) && client.isWidgetSelected())client.setWidgetSelected(false);
 }
 static net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum protectionControl(String name){
  switch(name){case "MELEE":return net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_MELEE;
   case "RANGED":return net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_RANGE;
   case "MAGIC":return net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_MAGIC;
   default:throw new IllegalArgumentException("Unsupported protection");}
 }
 private String validate(JsonObject request){
  preparedSkip=false;
  preparedRopeRock=null;preparedRopePickup=false;
  if(!armed)return "Microbot controller paused; press F8 in Microbot";
  String playerIssue=playerNotReadyReason();if(playerIssue!=null)return playerIssue;
  if(InputPauseState.globalPaused())return "Microbot global scripts paused; use amber play to resume";
  if(!(Microbot.getMouse() instanceof VirtualMouse))return "Select Microbot Virtual Mouse mode before resuming";
  if(net.runelite.client.plugins.microbot.util.input.InputArbiter.isHuman())return "Microbot is yielding to manual input";
  long age=System.currentTimeMillis()-request.get("created_ms").getAsLong();if(age< -250||age>1500)return "Expired input request";
  JsonObject current=state.get();if(current==null||System.currentTimeMillis()-current.get("timestamp_ms").getAsLong()>1500)return "Stale Microbot game state";
  if(!string(current,"phase","").equals(string(request,"phase", "")))return "Combat phase changed before virtual input";
  String phase=string(current,"phase","");
  if(!"REQUEUE".equals(phase) && (!current.has("lms_match_active")||!current.get("lms_match_active").getAsBoolean()))return "This project only controls active LMS games";
  if("REQUEUE".equals(phase) && current.get("in_instance").getAsBoolean())return "Lobby input rejected inside instance";
  String op=string(request,"op","");
  if(op.equals("spec_state")){
   boolean enabled=request.get("enabled").getAsBoolean();
   boolean active=client.getVarpValue(net.runelite.api.VarPlayer.SPECIAL_ATTACK_ENABLED)==1;
   if(active==enabled){preparedSkip=true;return null;}
   int cost=request.get("minimum_energy").getAsInt();
   if(cost<0||cost>100)return "Invalid special energy requirement";
   if(enabled){
    net.runelite.api.ItemContainer worn=client.getItemContainer(net.runelite.api.InventoryID.EQUIPMENT);
    boolean matches=worn!=null&&worn.getItems().length>3&&worn.getItems()[3]!=null&&worn.getItems()[3].getId()==request.get("weapon_id").getAsInt();
    String reason=specialEnableReason(phase,string(request,"target","").equals(string(current,"name","")),
      current.get("valid").getAsBoolean()&&current.get("target_available").getAsBoolean(),matches,
      client.getVarpValue(net.runelite.api.VarPlayer.SPECIAL_ATTACK_PERCENT)/10,cost);
    if(reason!=null)return reason;
    if(client.isWidgetSelected())return "Clear spell selection before arming special";
   }
   net.runelite.api.widgets.Widget orb=client.getWidget(SPECIAL_ORB_WIDGET);
   if(orb==null||orb.isHidden()||orb.getBounds().width<=0||orb.getBounds().height<=0)return "Native special orb unavailable";
   if(!new java.awt.Rectangle(0,0,client.getCanvas().getWidth(),client.getCanvas().getHeight()).contains(orb.getBounds()))return "Native special orb outside canvas";
   if(client.isMenuOpen())return "Close menu before changing special state";
   if(!specialStateGuard.claim(Boolean.toString(enabled),false,System.nanoTime()/1000000))preparedSkip=true;
   return null;
  }
  if(op.equals("equip")){
   int id=request.get("item_id").getAsInt();
   if(current.get("menu_open").getAsBoolean()||current.get("widget_selected").getAsBoolean())return "Clear menu/spell before equipping";
   if("COMBAT".equals(phase)&&!string(request,"target","").equals(string(current,"name","")))return "Equipment target changed";
   net.runelite.api.ItemContainer worn=client.getItemContainer(net.runelite.api.InventoryID.EQUIPMENT);
   if(worn!=null)for(net.runelite.api.Item item:worn.getItems())if(item!=null&&item.getId()==id){preparedSkip=true;return null;}
   net.runelite.api.ItemContainer bag=client.getItemContainer(net.runelite.api.InventoryID.INVENTORY);
   boolean found=false;
   if(bag!=null)for(net.runelite.api.Item item:bag.getItems())if(item!=null&&item.getId()==id&&item.getQuantity()>0)found=true;
   if(!found)return "Requested equipment item disappeared; refusing replacement slot";
   preparedEquipmentAction=equipmentAction(client.getItemDefinition(id).getInventoryActions());
   return preparedEquipmentAction!=null?null:"Requested item is not equipment";
  }
  if(op.equals("protection")){
   String choice=string(request,"protection","");protectionControl(choice);
   if(!"COMBAT".equals(phase)||!string(request,"target","").equals(string(current,"name","")))return "Protection target or phase changed";
   net.runelite.api.Prayer prayer=choice.equals("MELEE")?net.runelite.api.Prayer.PROTECT_FROM_MELEE:choice.equals("RANGED")?net.runelite.api.Prayer.PROTECT_FROM_MISSILES:net.runelite.api.Prayer.PROTECT_FROM_MAGIC;
   if(client.isPrayerActive(prayer)){preparedSkip=true;return null;}
   if(client.getBoostedSkillLevel(net.runelite.api.Skill.PRAYER)<=0)return "No prayer points";
   if(!directPrayerGuard.claim(choice,false,System.nanoTime()/1000000))preparedSkip=true;
   return null;
  }
  if(op.equals("tab")){
   supportedTab(string(request,"tab",""));
   if(client.isMenuOpen())return "Close menu before changing tabs";
   clearInventorySelection(client,string(request,"tab",""));
   return null;
  }
  if(op.equals("key_down"))return null;
  preparedEntry=null;
  if(op.equals("requeue")){
   if(!CompetitiveEntry.allowed(current,request))return "Competitive gate context changed";
   if(client.isMenuOpen()||client.isWidgetSelected())return "Clear menu or spell before Competitive entry";
   int sx=request.get("scene_x").getAsInt(),sy=request.get("scene_y").getAsInt();
   net.runelite.api.Tile[][] tiles=client.getLocalPlayer().getWorldView().getScene().getTiles()[client.getPlane()];
   if(sx<0||sy<0||sx>=tiles.length||tiles[sx]==null||sy>=tiles[sx].length||tiles[sx][sy]==null)return "Competitive gate unloaded";
   net.runelite.api.Tile tile=tiles[sx][sy];java.util.List<net.runelite.api.TileObject> objects=new java.util.ArrayList<>();
   if(tile.getGameObjects()!=null)Collections.addAll(objects,tile.getGameObjects());
   objects.add(tile.getWallObject());objects.add(tile.getDecorativeObject());objects.add(tile.getGroundObject());
   net.runelite.api.TileObject found=null;
   for(net.runelite.api.TileObject object:objects)if(object!=null&&object.getId()==39640)found=object;
   if(found==null||found.getWorldLocation().distanceTo(client.getLocalPlayer().getWorldLocation())>12)return "Competitive gate no longer nearby";
   net.runelite.api.ObjectComposition definition=client.getObjectDefinition(39640);
   if(definition==null||!"Competitive".equalsIgnoreCase(definition.getName())||definition.getActions()==null)return "Competitive gate definition changed";
   int index=-1;String[] actions=definition.getActions();
   for(int i=0;i<actions.length;i++)if("Pass-Through".equalsIgnoreCase(actions[i]))index=i;
   if(index<0||found.getClickbox()==null)return "Competitive Pass-Through unavailable";
   java.awt.Shape box=found.getClickbox();java.awt.Rectangle bounds=box.getBounds();
   preparedPoint=new Point((int)bounds.getCenterX(),(int)bounds.getCenterY());
   if(!box.contains(preparedPoint.getX(),preparedPoint.getY())||preparedPoint.getX()<0||preparedPoint.getY()<0
       ||preparedPoint.getX()>=client.getCanvasWidth()||preparedPoint.getY()>=client.getCanvasHeight())return "Competitive gate outside view";
   preparedEntry=CompetitiveEntry.entry(index,sx,sy);return null;
  }
  if(op.equals("cleanup_drop")){
   if(!Set.of("COMBAT","SEARCHING","LOOTING","NAVIGATING").contains(phase)||current.get("combat_engaged").getAsBoolean()
       ||current.get("self_freeze_ticks").getAsInt()>0||current.get("fog_damage_recent").getAsBoolean()||current.get("my_hp").getAsInt()<=45
       ||current.get("loot_priority_active").getAsBoolean()||current.get("awaiting_kill_key").getAsBoolean()||client.isMenuOpen()||client.isWidgetSelected())return "Inventory cleanup deferred for combat or safety";
   Player local=client.getLocalPlayer();
   if(client.getPlayers().stream().anyMatch(p->p!=local&&!p.isDead()&&p.getInteracting()==local))return "Incoming attacker interrupts inventory cleanup";
   if(local.getInteracting() instanceof Player&&!local.getInteracting().isDead()&&local.getInteracting().getHealthRatio()!=0)return "Attacking; inventory cleanup cancelled";
   int oldId=request.get("old_id").getAsInt(),slot=request.get("slot").getAsInt()-1;
   net.runelite.api.ItemContainer inv=client.getItemContainer(net.runelite.api.InventoryID.INVENTORY);
   if(inv==null||slot<0||slot>=inv.getItems().length||inv.getItems()[slot]==null||inv.getItems()[slot].getId()!=oldId||inv.getItems()[slot].getQuantity()!=1)return "Discard slot or quantity changed";
   if(java.util.Arrays.stream(inv.getItems()).filter(i->i!=null&&i.getId()==oldId).count()!=1)return "Ambiguous duplicate item; retain gear";
   for(net.runelite.api.Item item:inv.getItems())if(item!=null&&item.getId()>0){String n=client.getItemDefinition(item.getId()).getName();if("Bloody key".equalsIgnoreCase(n)||"Bloodier key".equalsIgnoreCase(n))return "Crate key takes priority over cleanup";}
   JsonObject old=null,kept=null;int newId=request.has("new_id")?request.get("new_id").getAsInt():-1;
   for(JsonElement e:current.getAsJsonArray("inventory")){JsonObject item=e.getAsJsonObject();if(item.get("id").getAsInt()==oldId)old=item;if(item.get("id").getAsInt()==newId)kept=item;}
   for(JsonElement e:current.getAsJsonArray("equipment")){JsonObject item=e.getAsJsonObject();if(item.get("id").getAsInt()==oldId)return "Never discard equipped gear";if(item.get("id").getAsInt()==newId)kept=item;}
   String kind=string(request,"kind","");
   if(!InventoryRoomPolicy.allowed(old,kept,kind))return "No verified redundant inventory item";
   if(!kind.equals("empty_vial")){
    net.runelite.api.ItemContainer eq=client.getItemContainer(net.runelite.api.InventoryID.EQUIPMENT);
    boolean owned=java.util.Arrays.stream(inv.getItems()).anyMatch(i->i!=null&&i.getId()==newId&&i.getQuantity()>0);
    if(eq!=null)owned|=java.util.Arrays.stream(eq.getItems()).anyMatch(i->i!=null&&i.getId()==newId&&i.getQuantity()>0);
    if(!owned)return "Replacement no longer owned; retain gear";
   }
   return null;
  }
  if(op.equals("ground_take")){
   if(!Set.of("COMBAT","SEARCHING","LOOTING","NAVIGATING").contains(phase)||current.get("combat_engaged").getAsBoolean()
       ||current.get("self_freeze_ticks").getAsInt()>0||current.get("my_hp").getAsInt()<=45||current.get("fog_damage_recent").getAsBoolean()
       ||current.get("loot_priority_active").getAsBoolean()||current.get("awaiting_kill_key").getAsBoolean()||client.isMenuOpen()||client.isWidgetSelected())return "Ground pickup deferred for combat, crate, fog or selection";
   Player local=client.getLocalPlayer();
   if(client.getPlayers().stream().anyMatch(p->p!=local&&!p.isDead()&&p.getInteracting()==local))return "Incoming attacker; ground pickup cancelled";
   net.runelite.api.ItemContainer inv=client.getItemContainer(net.runelite.api.InventoryID.INVENTORY);
   long used=inv==null?28:java.util.Arrays.stream(inv.getItems()).filter(i->i!=null&&i.getId()>0&&i.getQuantity()>0).count();
   if(used>=28)return "No empty inventory slot for upgrade";
   if(inv!=null)for(net.runelite.api.Item item:inv.getItems())if(item!=null&&item.getId()>0){String name=client.getItemDefinition(item.getId()).getName();if("Bloody key".equalsIgnoreCase(name)||"Bloodier key".equalsIgnoreCase(name))return "Crate key has priority over ground loot";}
   if(local.getInteracting() instanceof Player&&!local.getInteracting().isDead()&&local.getInteracting().getHealthRatio()!=0)return "Local player is already attacking; ground pickup cancelled";
   JsonObject match=null;for(JsonElement e:current.getAsJsonArray("ground_loot")){
    JsonObject item=e.getAsJsonObject();if(item.get("id").getAsInt()==request.get("id").getAsInt()&&sameTile(item,request))match=item;
   }
   if(match==null||match.get("path_steps").getAsInt()>4)return "Ground upgrade disappeared or route changed";
   int sx=match.get("scene_x").getAsInt(),sy=match.get("scene_y").getAsInt();
   net.runelite.api.Tile[][] scene=local.getWorldView().getScene().getTiles()[local.getWorldLocation().getPlane()];
   if(sx<0||sy<0||sx>=scene.length||scene[sx]==null||sy>=scene[sx].length||scene[sx][sy]==null)return "Ground item tile unloaded";
   net.runelite.api.Tile tile=scene[sx][sy];boolean present=false;
   if(tile.getGroundItems()!=null)for(net.runelite.api.TileItem item:tile.getGroundItems())if(item.getId()==request.get("id").getAsInt()&&ScootsLMSPlugin.groundItemAvailable(item))present=true;
   if(!present)return "Ground item no longer available";
   java.util.ArrayDeque<WorldPoint> route=new java.util.ArrayDeque<>();java.util.Map<WorldPoint,Integer> visited=new java.util.HashMap<>();
   WorldPoint origin=local.getWorldLocation();route.add(origin);visited.put(origin,0);boolean reachable=false;
   while(!route.isEmpty()){
    WorldPoint at=route.remove();int depth=visited.get(at);if(at.equals(tile.getWorldLocation())){reachable=true;break;}if(depth>=4)continue;
    for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
     if(dx==0&&dy==0)continue;WorldPoint next=new WorldPoint(at.getX()+dx,at.getY()+dy,at.getPlane());
     if(!visited.containsKey(next)&&new net.runelite.api.coords.WorldArea(at,1,1).canTravelInDirection(local.getWorldView(),dx,dy)){visited.put(next,depth+1);route.add(next);}
    }
   }
   if(!reachable)return "Ground item route blocked";
   preparedPoint=Perspective.localToCanvas(client,tile.getLocalLocation(),local.getWorldLocation().getPlane());
   if(preparedPoint==null||preparedPoint.getX()<client.getViewportXOffset()+4||preparedPoint.getY()<client.getViewportYOffset()+4||preparedPoint.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4||preparedPoint.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4)return "Ground item outside viewport";
   preparedEntry=new NewMenuEntry().option("Take").target(client.getItemDefinition(request.get("id").getAsInt()).getName()).type(MenuAction.GROUND_ITEM_THIRD_OPTION)
       .identifier(request.get("id").getAsInt()).param0(sx).param1(sy).itemId(request.get("id").getAsInt());return null;
  }
  if(op.equals("crate_open")){
   if(gasDanger(current))return "Toxic gas; crate opening suspended";
   if(!"LOOTING".equals(phase)||current.get("combat_engaged").getAsBoolean()||current.get("menu_open").getAsBoolean())return "Crate opening cancelled for combat or menu";
   int sx=request.get("scene_x").getAsInt(),sy=request.get("scene_y").getAsInt();
   JsonObject match=null;
   for(JsonElement element:current.getAsJsonArray("loot_chests")){
    JsonObject chest=element.getAsJsonObject();
    if(chest.get("id").getAsInt()==29069&&chest.get("scene_x").getAsInt()==sx&&chest.get("scene_y").getAsInt()==sy)match=chest;
   }
   if(match==null)return "Selected LMS chest changed";
   net.runelite.api.Tile[][] tiles=client.getLocalPlayer().getWorldView().getScene().getTiles()[client.getPlane()];
   if(sx<0||sy<0||sx>=tiles.length||tiles[sx]==null||sy>=tiles[sx].length||tiles[sx][sy]==null)return "LMS chest unloaded";
   net.runelite.api.GameObject found=null;
   for(net.runelite.api.GameObject object:tiles[sx][sy].getGameObjects())if(object!=null&&object.getId()==29069)found=object;
   if(found==null)return "LMS chest no longer present";
   String[] actions=client.getObjectDefinition(29069).getActions();int index=-1;
   for(int i=0;i<actions.length;i++)if("Open".equalsIgnoreCase(actions[i])){index=i;break;}
   if(index<0)return "LMS chest Open action missing";
   if(current.get("self_freeze_ticks").getAsInt()>0&&match.get("distance").getAsInt()>1)return "Frozen outside chest reach";
   preparedPoint=new Point(match.getAsJsonObject("point").get("x").getAsInt(),match.getAsJsonObject("point").get("y").getAsInt());
   preparedEntry=new NewMenuEntry().option("Open").target("Chest").type(objectAction(index)).identifier(29069).param0(sx).param1(sy).itemId(-1);
   return null;
  }
  if(op.equals("crate_walk")){
   if(gasDanger(current))return "Toxic gas; crate search suspended";
   if(!"LOOTING".equals(phase)||current.get("combat_engaged").getAsBoolean()||current.get("self_freeze_ticks").getAsInt()>0)return "Crate travel deferred during combat or freeze";
   JsonObject hint=current.has("loot_chest_hint")?current.getAsJsonObject("loot_chest_hint"):null;
   if(hint==null||hint.get("id").getAsInt()!=29069)return "Crate is no longer loaded";
   for(String key:new String[]{"scene_x","scene_y","world_x","world_y","plane"})
    if(!hint.get(key).equals(request.get(key)))return "Crate destination changed";
   if(hint.get("plane").getAsInt()!=client.getPlane())return "Crate plane changed";
   net.runelite.api.coords.LocalPoint lp=net.runelite.api.coords.LocalPoint.fromWorld(client.getLocalPlayer().getWorldView(),
       new WorldPoint(hint.get("world_x").getAsInt(),hint.get("world_y").getAsInt(),client.getPlane()));
   preparedPoint=lp==null?null:Perspective.localToMinimap(client,lp);
   if(preparedPoint==null||!Rs2MiniMap.isPointInsideMinimap(preparedPoint))return "Crate outside minimap";
   return null;
  }
  if(op.equals("cross")){
   if(!"NAVIGATING".equals(phase)&&!"LOOTING".equals(phase)&&!("COMBAT".equals(phase)&&gasDanger(current)))return "River crossing requires travel phase or damaging gas";
   if((current.get("combat_engaged").getAsBoolean()&&!gasDanger(current))||current.get("self_freeze_ticks").getAsInt()>0
       ||current.get("menu_open").getAsBoolean()||(!"blocked".equals(string(current,"fog_route_status",""))&&!(current.has("fog_crossing_shortcut")&&current.get("fog_crossing_shortcut").getAsBoolean())))return "River crossing context changed";
   if(!crossingMatches(request,current))return "Crossing rock changed";
   int sx=request.get("scene_x").getAsInt(),sy=request.get("scene_y").getAsInt();
   net.runelite.api.Tile[][] tiles=client.getLocalPlayer().getWorldView().getScene().getTiles()[client.getPlane()];
   if(sx<0||sy<0||sx>=tiles.length||tiles[sx]==null||sy>=tiles[sx].length||tiles[sx][sy]==null)return "Crossing rock unloaded";
   net.runelite.api.Tile tile=tiles[sx][sy];java.util.List<net.runelite.api.TileObject> objects=new java.util.ArrayList<>();
   if(tile.getGameObjects()!=null)Collections.addAll(objects,tile.getGameObjects());
   objects.add(tile.getGroundObject());objects.add(tile.getDecorativeObject());objects.add(tile.getWallObject());
   net.runelite.api.TileObject rock=null;
   for(net.runelite.api.TileObject object:objects)if(object!=null&&object.getId()==29102){rock=object;break;}
   if(rock==null||rock.getWorldLocation().distanceTo(client.getLocalPlayer().getWorldLocation())>18)return "Crossing rock unavailable";
   String[] actions=client.getObjectDefinition(rock.getId()).getActions();int index=-1;
   for(int n=0;n<actions.length;n++)if("Cross-to".equalsIgnoreCase(actions[n])){index=n;break;}
   if(index<0||rock.getClickbox()==null)return "Cross-to rock action unavailable";
   java.awt.Rectangle box=rock.getClickbox().getBounds();preparedPoint=new Point((int)box.getCenterX(),(int)box.getCenterY());
   if(!rock.getClickbox().contains(preparedPoint.getX(),preparedPoint.getY())
       ||preparedPoint.getX()<client.getViewportXOffset()+4||preparedPoint.getY()<client.getViewportYOffset()+4
       ||preparedPoint.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4
       ||preparedPoint.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4)return "Crossing rock outside viewport";
   net.runelite.api.ItemContainer inventory=client.getItemContainer(net.runelite.api.InventoryID.INVENTORY);
   boolean hasRope=false;int used=0;
   if(inventory!=null)for(net.runelite.api.Item item:inventory.getItems())if(item!=null&&item.getId()>=0&&item.getQuantity()>0){
    used++;if(RiverCrossingPolicy.ropeItem(item.getId(),client.getItemDefinition(item.getId()).getName()))hasRope=true;
   }
   if(hasRope){preparedEntry=crossingEntry(index,sx,sy);return null;}
   if(used>=28)return "Need an empty inventory slot for river rope";
   JsonObject rope=current.has("fog_near_rope")?current.getAsJsonObject("fog_near_rope"):null;
   if(rope==null)return "No rope reachable on this bank";
   int rx=rope.get("scene_x").getAsInt(),ry=rope.get("scene_y").getAsInt();
   if(rx<0||ry<0||rx>=tiles.length||tiles[rx]==null||ry>=tiles[rx].length||tiles[rx][ry]==null)return "Near-bank rope unloaded";
   net.runelite.api.Tile ropeTile=tiles[rx][ry];int ropeId=-1;
   if(!RiverCrossingPolicy.reachableRope(client.getLocalPlayer().getWorldLocation(),ropeTile.getWorldLocation(),
       (from,to)->new net.runelite.api.coords.WorldArea(from,1,1).canTravelInDirection(client.getLocalPlayer().getWorldView(),to.getX()-from.getX(),to.getY()-from.getY())))return "Rope is not reachable on this bank";
   if("object".equals(string(rope,"kind","ground"))){
    java.util.List<net.runelite.api.TileObject> pickups=new java.util.ArrayList<>();
    if(ropeTile.getGameObjects()!=null)Collections.addAll(pickups,ropeTile.getGameObjects());
    pickups.add(ropeTile.getGroundObject());pickups.add(ropeTile.getDecorativeObject());
    for(net.runelite.api.TileObject pickup:pickups)if(pickup!=null&&pickup.getId()==rope.get("id").getAsInt()){
     net.runelite.api.ObjectComposition def=client.getObjectDefinition(pickup.getId());
     if(!"Rope".equalsIgnoreCase(def.getName())||def.getActions()==null||pickup.getClickbox()==null)continue;
     for(int n=0;n<def.getActions().length;n++)if("Take".equalsIgnoreCase(def.getActions()[n])){
      java.awt.Rectangle b=pickup.getClickbox().getBounds();preparedPoint=new Point((int)b.getCenterX(),(int)b.getCenterY());
      if(!pickup.getClickbox().contains(preparedPoint.getX(),preparedPoint.getY())||preparedPoint.getX()<0||preparedPoint.getY()<0||preparedPoint.getX()>=client.getCanvasWidth()||preparedPoint.getY()>=client.getCanvasHeight())return "Near-bank rope outside view";
      preparedEntry=new NewMenuEntry().option("Take").target("Rope").type(MenuAction.of(MenuAction.GAME_OBJECT_FIRST_OPTION.getId()+n)).identifier(pickup.getId()).param0(rx).param1(ry);
      preparedRopePickup=true;return null;
     }
    }
    return "Near-bank rope object disappeared";
   }
   if(ropeTile.getGroundItems()!=null)for(net.runelite.api.TileItem item:ropeTile.getGroundItems())
    if(RiverCrossingPolicy.ropeItem(item.getId(),client.getItemDefinition(item.getId()).getName()))ropeId=item.getId();
   if(ropeId<0)return "Near-bank rope disappeared";
   preparedPoint=Perspective.localToCanvas(client,ropeTile.getLocalLocation(),client.getPlane());
   if(preparedPoint==null||preparedPoint.getX()<0||preparedPoint.getY()<0||preparedPoint.getX()>=client.getCanvasWidth()||preparedPoint.getY()>=client.getCanvasHeight())return "Near-bank rope outside view";
   preparedRopePickup=true;
   preparedEntry=new NewMenuEntry().option("Take").target("Rope").type(MenuAction.GROUND_ITEM_THIRD_OPTION).identifier(ropeId).param0(rx).param1(ry).itemId(-1);
   return null;
  }
  if(op.equals("los_walk")){
   if(!"COMBAT".equals(phase)||!current.get("valid").getAsBoolean()||!current.get("target_available").getAsBoolean()
       ||current.get("self_freeze_ticks").getAsInt()>0||client.isWidgetSelected()||current.get("spec_enabled").getAsBoolean())return "Cover movement unavailable";
   JsonObject planned=request.getAsJsonObject("planned");String kind=string(planned,"kind","");
   String target=string(planned,"target","");
   if(!target.equals(string(current,"name","")))return "Cover opponent changed";
   Player enemy=client.getPlayers().stream().filter(p->target.equals(p.getName())).findFirst().orElse(null);
   if(enemy==null||enemy.isDead()||enemy.getHealthRatio()==0)return "Cover opponent disappeared";
   WorldPoint here=client.getLocalPlayer().getWorldLocation(),there=enemy.getWorldLocation();
   JsonObject origin=planned.getAsJsonObject("origin"),anchor=planned.getAsJsonObject("enemy");
   if(here.getX()!=origin.get("world_x").getAsInt()||here.getY()!=origin.get("world_y").getAsInt()||here.getPlane()!=origin.get("plane").getAsInt())return "Cover movement origin changed";
   if(there.getX()!=anchor.get("world_x").getAsInt()||there.getY()!=anchor.get("world_y").getAsInt()||there.getPlane()!=anchor.get("plane").getAsInt())return "Frozen opponent moved";
   JsonObject pair=null;
   for(JsonElement element:current.getAsJsonArray("los_cover_pairs")){
    JsonObject candidate=element.getAsJsonObject();
    if(sameTile(candidate.getAsJsonObject("attack"),planned.getAsJsonObject("attack"))&&sameTile(candidate.getAsJsonObject("cover"),planned.getAsJsonObject("cover")))pair=candidate;
   }
   if(pair==null)return "Cover pair no longer valid";
   JsonObject tile;
   if("approach".equals(kind)){
    JsonArray route=pair.getAsJsonArray("approach");
    if(route==null||route.size()==0||route.size()>LoSCoverSearch.SEARCH_RADIUS)return "No short cover approach remains";
    boolean running=net.runelite.client.plugins.microbot.util.player.Rs2Player.isRunEnabled()&&client.getEnergy()>0;
    JsonArray fullRoute=route.deepCopy();fullRoute.add(pair.getAsJsonObject("cover"));
    tile=fullRoute.get(Math.min(fullRoute.size(),running?2:1)-1).getAsJsonObject();
    if(!sameTile(tile,planned.getAsJsonObject("destination")))return "Cover run state or next step changed";
   }else{
    tile=pair.getAsJsonObject("hide".equals(kind)?"cover":"attack");
    JsonObject from=pair.getAsJsonObject("hide".equals(kind)?"attack":"cover");
    if(!sameTile(origin,from))return "Cover move must be a single reversible step";
   }
   int recovery=Math.max(0,current.get("attack_animation_tick").getAsInt()+(int)Math.ceil(current.get("attack_interval_ms").getAsDouble()/600)-current.get("game_tick").getAsInt());
   if(!LoSCoverPolicy.timingAllowed(kind,recovery,current.get("enemy_freeze_estimated_ticks").getAsInt()))return "Insufficient cover recovery/freeze window";
   if("approach".equals(kind)&&!LoSCoverPolicy.approachAllowed(recovery,current.get("enemy_freeze_estimated_ticks").getAsInt(),pair.getAsJsonArray("approach").size(),
       net.runelite.client.plugins.microbot.util.player.Rs2Player.isRunEnabled()&&client.getEnergy()>0,"MAGIC".equals(EnemyWeaponStyle.fromName(string(current,"weapon_name","")))))return "Too late to approach cover before next attack";
   WorldPoint to=new WorldPoint(tile.get("world_x").getAsInt(),tile.get("world_y").getAsInt(),tile.get("plane").getAsInt());
   java.util.List<WorldPoint> segment=new java.util.ArrayList<>();
   if("approach".equals(kind)){
    JsonArray fullRoute=pair.getAsJsonArray("approach").deepCopy();fullRoute.add(pair.getAsJsonObject("cover"));
    for(JsonElement element:fullRoute){
     JsonObject entry=element.getAsJsonObject();WorldPoint point=new WorldPoint(entry.get("world_x").getAsInt(),entry.get("world_y").getAsInt(),entry.get("plane").getAsInt());segment.add(point);if(point.equals(to))break;
    }
   }else segment.add(to);
   WorldPoint previous=here;
   for(WorldPoint point:segment){
    int dx=point.getX()-previous.getX(),dy=point.getY()-previous.getY();
    if(Math.max(Math.abs(dx),Math.abs(dy))!=1||point.getPlane()!=here.getPlane()
        ||!new net.runelite.api.coords.WorldArea(previous,1,1).canTravelInDirection(client.getLocalPlayer().getWorldView(),dx,dy)
        ||!new net.runelite.api.coords.WorldArea(point,1,1).canTravelInDirection(client.getLocalPlayer().getWorldView(),-dx,-dy))return "Cover route blocked";
    previous=point;
   }
   JsonObject a=pair.getAsJsonObject("attack"),c=pair.getAsJsonObject("cover");
   net.runelite.api.coords.WorldArea attackArea=new net.runelite.api.coords.WorldArea(new WorldPoint(a.get("world_x").getAsInt(),a.get("world_y").getAsInt(),a.get("plane").getAsInt()),1,1);
   WorldPoint coverPoint=new WorldPoint(c.get("world_x").getAsInt(),c.get("world_y").getAsInt(),c.get("plane").getAsInt());
   net.runelite.api.coords.WorldArea coverArea=new net.runelite.api.coords.WorldArea(coverPoint,1,1),enemyArea=new net.runelite.api.coords.WorldArea(there,1,1);
   if(coverPoint.equals(there)||!attackArea.hasLineOfSightTo(client.getLocalPlayer().getWorldView(),enemyArea)
       ||coverArea.hasLineOfSightTo(client.getLocalPlayer().getWorldView(),enemyArea)
       ||enemyArea.hasLineOfSightTo(client.getLocalPlayer().getWorldView(),coverArea))return "Live cover line of sight changed";
   net.runelite.api.coords.LocalPoint point=net.runelite.api.coords.LocalPoint.fromWorld(client.getLocalPlayer().getWorldView(),to);
   preparedPoint=point==null?null:Perspective.localToCanvas(client,point,here.getPlane());
   if(preparedPoint==null||preparedPoint.getX()<client.getViewportXOffset()+4||preparedPoint.getY()<client.getViewportYOffset()+4
       ||preparedPoint.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4||preparedPoint.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4)return "Cover tile outside viewport";
   preparedEntry=groundEntry(preparedPoint);return null;
  }
  if(op.equals("combat_walk")){
   JsonObject planned=request.getAsJsonObject("planned"),tile=planned.getAsJsonObject("tile");
   boolean under=underPlanAllowed(planned,current);
   if(!"COMBAT".equals(phase)||!current.get("valid").getAsBoolean()||current.get("self_freeze_ticks").getAsInt()>0
       ||current.get("menu_open").getAsBoolean()||current.get("widget_selected").getAsBoolean()||current.get("spec_enabled").getAsBoolean())return "Under movement unavailable";
   if(!string(planned,"target","").equals(string(current,"name","")))return "Movement opponent changed";
   JsonObject origin=planned.getAsJsonObject("origin");WorldPoint here=client.getLocalPlayer().getWorldLocation();
   if(here.getX()!=origin.get("world_x").getAsInt()||here.getY()!=origin.get("world_y").getAsInt()||here.getPlane()!=origin.get("plane").getAsInt())return "Movement origin changed";
   JsonObject candidate=null;
   for(JsonElement element:current.getAsJsonArray("walk_tiles")){
    JsonObject entry=element.getAsJsonObject();
    if(sameTile(entry,tile))candidate=entry;
   }
   if(candidate==null)return "Under tile no longer reachable";
   if(!under&&!spacingPlanAllowed(planned,current,candidate))return "Recovery spacing no longer valid";
   int steps=candidate.has("path_steps")?candidate.get("path_steps").getAsInt():1;
   long remaining=current.get("attack_interval_ms").getAsLong()-(System.currentTimeMillis()-current.get("attack_animation_ms").getAsLong());
   if((under&&current.get("enemy_freeze_estimated_ticks").getAsInt()<Math.max(5,steps+3))
       ||remaining<(under?steps*600+250:1800)||!string(current,"attack_animation_target","").equals(string(current,"name","")))return "Insufficient recovery for combat movement";
   net.runelite.api.coords.LocalPoint local=net.runelite.api.coords.LocalPoint.fromWorld(client.getLocalPlayer().getWorldView(),new WorldPoint(tile.get("world_x").getAsInt(),tile.get("world_y").getAsInt(),tile.get("plane").getAsInt()));
   preparedPoint=local==null?null:Perspective.localToCanvas(client,local,here.getPlane());
   if(preparedPoint==null||preparedPoint.getX()<client.getViewportXOffset()+4||preparedPoint.getY()<client.getViewportYOffset()+4
       ||preparedPoint.getX()>=client.getViewportXOffset()+client.getViewportWidth()-4||preparedPoint.getY()>=client.getViewportYOffset()+client.getViewportHeight()-4)return "Under tile outside viewport";
   preparedEntry=groundEntry(preparedPoint);return null;
  }
  if(op.equals("walk")){
   if(!"LOOTING".equals(phase)&&!"NAVIGATING".equals(phase)&&!("COMBAT".equals(phase)&&gasDanger(current)))return "Safety walking requires travel phase or damaging gas";
   if((current.get("combat_engaged").getAsBoolean()&&!gasDanger(current))||current.get("self_freeze_ticks").getAsInt()>0)return "Travel deferred during combat or freeze";
   int wx=request.get("world_x").getAsInt(),wy=request.get("world_y").getAsInt(),plane=request.get("plane").getAsInt();
   boolean planned=false;
   if(current.has("fog_waypoints"))for(JsonElement element:current.getAsJsonArray("fog_waypoints")){
    JsonObject tile=element.getAsJsonObject();
    if(tile.get("world_x").getAsInt()==wx&&tile.get("world_y").getAsInt()==wy&&tile.get("plane").getAsInt()==plane)planned=true;
   }
   if(!planned||plane!=client.getPlane())return "Safety waypoint changed";
   net.runelite.api.coords.LocalPoint local=net.runelite.api.coords.LocalPoint.fromWorld(client.getLocalPlayer().getWorldView(),new WorldPoint(wx,wy,plane));
   net.runelite.api.WorldView view=client.getLocalPlayer().getWorldView();
   int[][][] chunks=view.getInstanceTemplateChunks();
   if(local==null||chunks==null||plane>=chunks.length||!FogRoutePlanner.loadedTile(view.getScene().getTiles()[plane],chunks[plane],local.getSceneX(),local.getSceneY()))return "Safety waypoint outside loaded playable map";
   preparedPoint=Perspective.localToMinimap(client,local);
   if(preparedPoint==null||!Rs2MiniMap.isPointInsideMinimap(preparedPoint))return "Safety waypoint outside minimap";
   return null;
  }
  int x=request.get("x").getAsInt(),y=request.get("y").getAsInt();
  preparedPoint=new Point(x,y);
  if(x<0||y<0||x>=client.getCanvasWidth()||y>=client.getCanvasHeight())return "Virtual point outside canvas";
  String protection=string(request,"protection","");
  if(protection.equals("MELEE")||protection.equals("RANGED")||protection.equals("MAGIC")){
   net.runelite.api.Prayer prayer=protection.equals("MELEE")?net.runelite.api.Prayer.PROTECT_FROM_MELEE:protection.equals("RANGED")?net.runelite.api.Prayer.PROTECT_FROM_MISSILES:net.runelite.api.Prayer.PROTECT_FROM_MAGIC;
   net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum control=protection.equals("MELEE")?net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_MELEE:protection.equals("RANGED")?net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_RANGE:net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_MAGIC;
   if(client.isPrayerActive(prayer)){preparedSkip=true;return null;}
   net.runelite.api.widgets.Widget widget=client.getWidget(control.getIndex());
   if(widget==null||widget.isHidden())return "Protection prayer widget not visible";
   java.awt.Rectangle bounds=widget.getBounds();
   if(bounds.width<=0||bounds.height<=0||!bounds.contains(x,y))return "Protection prayer widget moved";
   if(!prayerGuard.claim(protection,false,System.nanoTime()/1000000)){preparedSkip=true;return null;}
   preparedPoint=new Point((int)bounds.getCenterX(),(int)bounds.getCenterY());
   preparedEntry=new NewMenuEntry().option("Activate").type(MenuAction.CC_OP).identifier(1).param0(-1).param1(widget.getId()).itemId(-1).widget(widget);
   return null;
  }
  if("true".equals(string(request,"attack","false"))){
   if(current.has("loot_priority_active")&&current.get("loot_priority_active").getAsBoolean())return "Key reserved for crate before acquiring next opponent";
   String target=string(request,"target","");
   if(!target.equals(string(current,"name",""))||!current.get("valid").getAsBoolean()||current.get("target_available").getAsBoolean()==false)return "Opponent changed or unavailable";
   int expectedIndex=current.has("target_player_index")?current.get("target_player_index").getAsInt():-1;
   Player player=ClientPlayerQueries.identity(ClientPlayerQueries.players(client),target,expectedIndex);
   if(player==null)return "Opponent not in current scene";
   if(!attackAvailability.test(player))return "Opponent busy or unavailable in live scene";
   Point point=Perspective.localToCanvas(client,player.getLocalLocation(),client.getPlane(),100);
   if(point==null||point.getX()<0||point.getY()<0||point.getX()>=client.getViewportXOffset()+client.getViewportWidth()||point.getY()>=client.getViewportYOffset()+client.getViewportHeight())return "Opponent outside viewport";
   if(request.has("expected_weapon_id")&&!request.get("expected_weapon_id").isJsonNull()){
    net.runelite.api.ItemContainer equipment=client.getItemContainer(net.runelite.api.InventoryID.EQUIPMENT);
    net.runelite.api.Item weapon=equipment==null?null:equipment.getItem(3);
    if(weapon==null||weapon.getId()!=request.get("expected_weapon_id").getAsInt())return "Committed weapon changed before attack; feint not restored";
   }
   boolean cast="true".equals(string(request,"cast","false"));
   if(cast&&!current.get("ice_barrage_selected").getAsBoolean()&&!(current.has("blood_barrage_selected")&&current.get("blood_barrage_selected").getAsBoolean()))return "Spell selection changed";
   preparedPoint=point;preparedEntry=playerEntry(player,cast);
  }
  return null;
 }
}

