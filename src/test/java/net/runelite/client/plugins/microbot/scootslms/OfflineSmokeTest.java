package net.runelite.client.plugins.microbot.scootslms;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import com.google.gson.*;
import net.runelite.client.plugins.PluginDescriptor;
public class OfflineSmokeTest {
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static HttpResponse<String> send(HttpClient http,JsonObject endpoint,String token,String json)throws Exception{
  return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+endpoint.get("port").getAsInt()+"/input"))
      .header("X-LMS-Token",token).POST(HttpRequest.BodyPublishers.ofString(json)).build(),HttpResponse.BodyHandlers.ofString());
 }
 public static void main(String[] args)throws Exception{
  CompetitiveEntryRegression.run();
  NavigationPauseRegression.run();
  RiverApproachRegression.run();
  if(PipeServer.supported()) {
   PipeServer startupPipe=new PipeServer("offline-smoke-token",JsonObject::new,bytes->new JsonObject());
   // Measure pipe/thread handoff, not first-use extraction/loading of JNA's native DLL.
   // The unchanged deadline and firstCreated assertion still catch a lock-held wait.
   com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentProcessId();
   long startupAt=System.nanoTime();
   try {
    startupPipe.start();
    check((System.nanoTime()-startupAt)/1_000_000<1800,"Pipe startup must release monitor needed by first lane");
    var created=PipeServer.class.getDeclaredField("firstCreated");created.setAccessible(true);
    check(created.getBoolean(startupPipe),"First pipe instance created before startup returns");
   } finally { startupPipe.stop(); }
  }
  JsonObject ghost=new JsonObject();ghost.addProperty("id",27168);ghost.addProperty("name","Ghostly robe");ghost.addProperty("quantity",1);ghost.addProperty("equip_slot",7);
  for(String stat:InventoryRoomPolicy.STATS)ghost.addProperty(stat,0);
  ghost.addProperty("magic_attack",4);ghost.addProperty("defence_magic",4);
  JsonObject elder=ghost.deepCopy();elder.addProperty("id",27175);elder.addProperty("name","Elder chaos robe");elder.addProperty("magic_attack",8);elder.addProperty("defence_magic",8);
  check(InventoryRoomPolicy.allowed(ghost,elder,"owned_upgrade"),"Superior owned robe replaces Ghostly robe");
  elder.addProperty("range_attack",-1);
  check(!InventoryRoomPolicy.allowed(ghost,elder,"owned_upgrade"),"Keep robe with alternative-style advantage");
  FogCommittedRoute commitment=new FogCommittedRoute();
  var ra=new net.runelite.api.coords.WorldPoint(0,0,0);
  var rb=new net.runelite.api.coords.WorldPoint(1,0,0);
  var rc=new net.runelite.api.coords.WorldPoint(2,0,0);
  var rd=new net.runelite.api.coords.WorldPoint(3,0,0);
  var rg=new net.runelite.api.coords.WorldPoint(5,0,0);
  var proven=new FogRoutePlanner.Result(java.util.List.of(rb,rc,rd,new net.runelite.api.coords.WorldPoint(4,0,0),rg),"complete");
  commitment.select(ra,rg,proven,(a,z)->true);
  var reverse=new FogRoutePlanner.Result(java.util.List.of(ra),"complete");
  var continued=commitment.select(rb,rg,reverse,(a,z)->true);
  check(continued.status.equals("committed route")&&continued.path.get(0).equals(rc),"Do not replace proven route with complete route to temporary endpoint");
  check(commitment.select(rb,rg,reverse,(a,z)->false)==reverse,"Live obstruction invalidates remembered commitment");
  commitment.select(ra,rg,proven,(a,z)->true);
  check(commitment.select(rb,new net.runelite.api.coords.WorldPoint(0,6,0),reverse,(a,z)->true)==reverse,"New goal invalidates commitment");
  check(!RiverCrossingPolicy.shortcut("committed route",8,new net.runelite.api.coords.WorldPoint(0,0,0),new net.runelite.api.coords.WorldPoint(8,0,0),new net.runelite.api.coords.WorldPoint(20,0,0)),"Committed walking prefix must not force unnecessary rope crossing");
  FogSceneMemory memory=new FogSceneMemory();
  var m0=new net.runelite.api.coords.WorldPoint(100,100,0);
  var m1=new net.runelite.api.coords.WorldPoint(100,101,0);
  var m2=new net.runelite.api.coords.WorldPoint(101,101,0);
  var m3=new net.runelite.api.coords.WorldPoint(102,101,0);
  memory.observe(m0,m1,true);memory.observe(m1,m2,true);memory.observe(m2,m3,true);
  check(memory.route(m0,m3).size()==3,"Remembered detour can connect previously seen scene segments");
  check(memory.route(m3,m0).isEmpty(),"Do not invent reverse collision edges");
  check(memory.livePrefix(m0,memory.route(m0,m3),(from,to)->!to.equals(m2)).equals(java.util.List.of(m1)),"Live obstruction truncates remembered route");
  memory.observe(m1,m2,false);check(memory.route(m0,m3).isEmpty(),"Changed loaded collision invalidates old edge");
  memory.observe(m0,m3,true);check(memory.route(m0,m3).isEmpty(),"Rivers cannot become guessed movement edges");
  memory.reset();check(memory.size()==0,"New match clears instance-specific map memory");

  check(!HeartbeatClock.expired(1800000000L,0),"Heartbeat boundary remains1800ms");
  check(HeartbeatClock.expired(1801000000L,0),"Actual monotonic timeout still pauses");
  check(HeartbeatClock.ageMillis(9000000000L,8500000000L)==500,"Elapsed liveness independent of wall-clock timestamp");

  var crossRock=MicrobotInputServer.crossingEntry(0,50,51);
  check(crossRock.getIdentifier()==29102 && crossRock.getParam0()==50 && crossRock.getParam1()==51,"Crossing binds far-bank rock ID and exact scene tile");
  check("Cross-to".equals(crossRock.getOption()) && "Rock".equals(crossRock.getTarget()),"Owned rope uses rock Cross-to, never rope-on-rope helper");

  for(java.lang.reflect.Method method:ScootsLMSPlugin.class.getDeclaredMethods()){
   if(!method.isAnnotationPresent(net.runelite.client.eventbus.Subscribe.class))continue;
   check(method.getParameterCount()==1,"Subscriber must accept one event");
   check(method.getName().equals("on"+method.getParameterTypes()[0].getSimpleName()),"EventBus subscriber naming contract: "+method.getName());
  }

  net.runelite.api.TileItem publicItem=(net.runelite.api.TileItem)java.lang.reflect.Proxy.newProxyInstance(net.runelite.api.TileItem.class.getClassLoader(),new Class[]{net.runelite.api.TileItem.class},(p,m,a)->{if(m.getName().equals("getQuantity"))return 1;if(m.getName().equals("isPrivate"))return false;if(m.getName().equals("getOwnership"))return net.runelite.api.TileItem.OWNERSHIP_OTHER;return null;});
  net.runelite.api.TileItem otherPrivate=(net.runelite.api.TileItem)java.lang.reflect.Proxy.newProxyInstance(net.runelite.api.TileItem.class.getClassLoader(),new Class[]{net.runelite.api.TileItem.class},(p,m,a)->{if(m.getName().equals("getQuantity"))return 1;if(m.getName().equals("isPrivate"))return true;if(m.getName().equals("getOwnership"))return net.runelite.api.TileItem.OWNERSHIP_OTHER;return null;});
  check(ScootsLMSPlugin.groundItemAvailable(publicItem),"Public dropped upgrade is available");
  check(!ScootsLMSPlugin.groundItemAvailable(otherPrivate),"Another player's private item cannot be picked up");
  CombatFeedback rejection=new CombatFeedback();
  rejection.submitted("Opponent",100);
  check(rejection.observe("Someone else is already fighting your opponent.",101),"Server rejection binds recent submitted actor click");
  check(rejection.busy("Opponent",102)&&!rejection.busy("Other",102),"Only rejected target is held unavailable");
  check(!rejection.busy("Opponent",111),"Busy target exclusion is bounded");
  rejection.clear();rejection.submitted("Opponent",100);
  check(!rejection.observe("Someone else is already fighting your opponent.",104),"Late unbound message cannot exclude current target");
  check(!rejection.observe("You have earned 3 points. Total: 99",101),"Unrelated game text is not combat feedback");
  check(rejection.observe("I can't reach that!",101)&&!rejection.busy("Opponent",101),"Unreachable notice logged without declaring target busy");
  JsonObject oldRoom=new JsonObject();oldRoom.addProperty("id",1);oldRoom.addProperty("name","Abyssal whip");oldRoom.addProperty("quantity",1);oldRoom.addProperty("equip_slot",3);oldRoom.addProperty("attack_speed",4);oldRoom.addProperty("two_handed",false);
  for(String stat:InventoryRoomPolicy.STATS)oldRoom.addProperty(stat,0);oldRoom.addProperty("melee_attack",10);
  JsonObject keeperRoom=oldRoom.deepCopy();keeperRoom.addProperty("id",2);keeperRoom.addProperty("name","Abyssal tentacle");keeperRoom.addProperty("melee_attack",20);
  check(InventoryRoomPolicy.allowed(oldRoom,keeperRoom,"owned_upgrade"),"Already owned strictly stronger same-role keeper frees carried slot");
  check(!InventoryRoomPolicy.allowed(oldRoom,null,"owned_upgrade"),"A ground wish cannot justify inventory disposal");
  keeperRoom.addProperty("defence_magic",-1);check(!InventoryRoomPolicy.allowed(oldRoom,keeperRoom,"owned_upgrade"),"Stat tradeoffs retain old gear");
    JsonObject toragRoom=oldRoom.deepCopy();toragRoom.addProperty("id",23634);toragRoom.addProperty("name","Torag's platelegs");toragRoom.addProperty("equip_slot",7);
    JsonObject dharokRoom=toragRoom.deepCopy();dharokRoom.addProperty("id",23633);dharokRoom.addProperty("name","Dharok's platelegs");dharokRoom.addProperty("defence_slash",1);
    check(InventoryRoomPolicy.allowed(toragRoom,dharokRoom,"owned_upgrade"),"Known carried tank legs may yield to a fully dominating owned replacement");
    dharokRoom.addProperty("range_attack",-1);check(!InventoryRoomPolicy.allowed(toragRoom,dharokRoom,"owned_upgrade"),"Tank-leg stat tradeoffs still retain carried gear");
    JsonObject dragonBow=oldRoom.deepCopy();dragonBow.addProperty("id",33460);dragonBow.addProperty("name","Dragon crossbow");dragonBow.addProperty("melee_attack",0);dragonBow.addProperty("range_attack",94);dragonBow.addProperty("attack_speed",6);
    JsonObject armaBow=dragonBow.deepCopy();armaBow.addProperty("id",23611);armaBow.addProperty("name","Armadyl crossbow");armaBow.addProperty("range_attack",100);armaBow.addProperty("prayer_bonus",1);
    check(InventoryRoomPolicy.allowed(dragonBow,armaBow,"owned_upgrade"),"Owned Armadyl frees Dragon crossbow inventory slot");
    armaBow.addProperty("attack_speed",7);check(!InventoryRoomPolicy.allowed(dragonBow,armaBow,"owned_upgrade"),"Slower crossbow is not a safe replacement");
    check(!InventoryRoomPolicy.allowed(dragonBow,null,"owned_upgrade"),"Unowned crossbow cannot justify discard");
    JsonObject vialRoom=new JsonObject();vialRoom.addProperty("id",229);vialRoom.addProperty("name","Vial");vialRoom.addProperty("quantity",1);
  check(InventoryRoomPolicy.allowed(vialRoom,null,"empty_vial"),"Empty vial may free a slot");
  vialRoom.addProperty("name","Saradomin brew(1)");check(!InventoryRoomPolicy.allowed(vialRoom,null,"empty_vial"),"A potion dose cannot be discarded as an empty vial");
  LoSCoverSearchRegression.run();
  check(LoSCoverPolicy.timingAllowed("approach",4,8),"Recovery allows short cover approach");
  check(!LoSCoverPolicy.timingAllowed("approach",2,8),"Ready attack is not displaced by cover approach");
  check(LoSCoverPolicy.timingAllowed("hide",4,8),"Four recovery ticks permit reversible cover");
  check(!LoSCoverPolicy.timingAllowed("hide",3,8),"Short recovery cannot hide");
  check(!LoSCoverPolicy.timingAllowed("hide",4,6),"Short freeze cannot hide");
  check(LoSCoverPolicy.timingAllowed("expose",2,3),"Return before ready attack");
  check(!LoSCoverPolicy.timingAllowed("other",4,9),"Unknown cover action rejected");

  check(CratePriorityPolicy.reserve(1,false,false,false),"Held kill key reserves crate before a new target");
  check(CratePriorityPolicy.reserve(0,true,false,false),"Kill confirmation waits for delayed key inventory");
  check(!CratePriorityPolicy.reserve(1,false,true,false),"Incoming attacker interrupts key reservation");
  check(!CratePriorityPolicy.reserve(1,false,false,true),"Existing forced fight keeps combat ownership");
  check(!CratePriorityPolicy.reserve(0,false,false,false),"No key or refresh wait releases normal target selection");
  check(MicrobotInputServer.specialEnableReason("COMBAT",true,true,true,100,50)==null,"Native spec accepts current target/weapon/energy");
  check(MicrobotInputServer.specialEnableReason("REQUEUE",true,true,true,100,50)!=null,"Native spec rejects lobby enable");
  check(MicrobotInputServer.specialEnableReason("COMBAT",false,true,true,100,50)!=null,"Native spec rejects changed target");
  check(MicrobotInputServer.specialEnableReason("COMBAT",true,true,false,100,50)!=null,"Native spec rejects changed weapon");
  check(MicrobotInputServer.specialEnableReason("COMBAT",true,true,true,20,50)!=null,"Native spec rejects insufficient energy");
  check(ScootsLMSPlugin.directDamageHitsplat(net.runelite.api.HitsplatID.DAMAGE_ME),"Own damage is measurable");
  check(ScootsLMSPlugin.directDamageHitsplat(net.runelite.api.HitsplatID.DAMAGE_MAX_ME),"Max hit damage is measurable");
  check(!ScootsLMSPlugin.directDamageHitsplat(net.runelite.api.HitsplatID.HEAL),"Healing is not incoming damage");
  check(!ScootsLMSPlugin.directDamageHitsplat(net.runelite.api.HitsplatID.POISON),"Poison not attributed as a direct attack");
  java.time.Instant freezeNow=java.time.Instant.parse("2026-11-08T00:00:00Z");
  check(ScootsLMSPlugin.freezeTimerTicks("ICEBARRAGE",freezeNow.plusMillis(1250),freezeNow)==3,"Freeze timer rounds remaining time up to ticks");
  check(ScootsLMSPlugin.freezeTimerTicks("ICEBARRAGE",freezeNow.minusSeconds(1),freezeNow)==0,"Expired timer is not a freeze");
  check(ScootsLMSPlugin.freezeTimerTicks("ANTIFIRE",freezeNow.plusSeconds(5),freezeNow)==0,"Unrelated buff timer is not a freeze");
  check(ScootsLMSPlugin.freezeTimerTicks("ENTANGLE",freezeNow.plusSeconds(10),freezeNow)==17,"Entangle timer supplies local freeze state");
  check("Wear".equals(MicrobotInputServer.equipmentAction(new String[]{"Wear",null,"Drop"})),"Armour uses live Wear action");
  check("Wield".equals(MicrobotInputServer.equipmentAction(new String[]{"Wield",null,"Drop"})),"Weapon uses live Wield action");
  check(MicrobotInputServer.equipmentAction(new String[]{"Eat","Drop"})==null,"Food cannot be submitted as equipment");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.HUMAN_AXE_CHOP),"Installed melee chop animation must update attack timing");
  net.runelite.api.coords.WorldPoint bank=new net.runelite.api.coords.WorldPoint(100,100,0);
  JsonObject gas=new JsonObject();gas.addProperty("fog_damage_recent",false);gas.addProperty("fog_danger",false);
  check(!MicrobotInputServer.gasDanger(gas),"Arrow alone must not allow combat safety travel");
  gas.addProperty("fog_damage_recent",true);check(MicrobotInputServer.gasDanger(gas),"Recent gas damage enables emergency escape and blocks crates");
  gas.addProperty("fog_damage_recent",false);gas.addProperty("fog_danger",true);check(MicrobotInputServer.gasDanger(gas),"Active gas danger retains escape priority");
  net.runelite.api.coords.WorldPoint nearCross=new net.runelite.api.coords.WorldPoint(100,100,0),farCross=new net.runelite.api.coords.WorldPoint(108,100,0),crossGoal=new net.runelite.api.coords.WorldPoint(120,100,0);
  check(RiverCrossingPolicy.shortcut("complete",50,nearCross,farCross,crossGoal),"Rope crossing preferred over long river detour");
  check(!RiverCrossingPolicy.shortcut("complete",20,nearCross,farCross,crossGoal),"Short direct walking route retained");
  check(RiverCrossingPolicy.shortcut("partial reachable",5,nearCross,farCross,crossGoal),"Partial same-bank path cannot replace helpful crossing");
  InputRequestGate requestGate=new InputRequestGate();
  java.util.concurrent.ExecutorService requestPool=InputRequestGate.executor();
  java.util.concurrent.CountDownLatch slowStarted=new java.util.concurrent.CountDownLatch(1),slowRelease=new java.util.concurrent.CountDownLatch(1);
  try{
   java.util.concurrent.Future<Boolean> slow=requestPool.submit(()->{if(!requestGate.enter())return false;slowStarted.countDown();try{slowRelease.await();return true;}finally{requestGate.leave();}});
   check(slowStarted.await(1,java.util.concurrent.TimeUnit.SECONDS),"Slow input started");
   check(requestPool.submit(()->true).get(1,java.util.concurrent.TimeUnit.SECONDS),"Heartbeat lane remains responsive while input blocks");
   check(!requestPool.submit(()->{boolean entered=requestGate.enter();if(entered)requestGate.leave();return entered;}).get(1,java.util.concurrent.TimeUnit.SECONDS),"Second input cannot overlap a slow request");
   slowRelease.countDown();check(slow.get(1,java.util.concurrent.TimeUnit.SECONDS),"Slow input completes and releases ownership");
  }finally{slowRelease.countDown();requestPool.shutdownNow();}
  PlayerActionEvidence actionEvidence=new PlayerActionEvidence();actionEvidence.intent("Enemy",7,100);
  actionEvidence.menu("Attack","<col=fff>Enemy",44,7,"Enemy",101,false);
  check(actionEvidence.snapshot().get(0).getAsJsonObject().get("identity_matches").getAsBoolean(),"Menu receipt matches player name and scene index");
  actionEvidence.menu("Attack","Other",44,7,"Other",101,false);
  check(!actionEvidence.snapshot().get(1).getAsJsonObject().get("identity_matches").getAsBoolean(),"Reused player index with another name cannot confirm intended target");
  actionEvidence.menu("Attack","Enemy",44,7,"Enemy",110,false);
  check(actionEvidence.snapshot().get(2).getAsJsonObject().get("expected_index").getAsInt()==-1,"Old intent cannot bind a later manual click");
  for(int n=0;n<40;n++)actionEvidence.menu("Attack","Enemy",44,7,"Enemy",110+n,false);
  check(actionEvidence.snapshot().size()==30,"Menu evidence history is bounded");
  check(RiverCrossingPolicy.ropeItem(20587,null),"LMS rope recognised by id even without display name");
  check(!RiverCrossingPolicy.ropeItem(1,"Rock"),"Unrelated ground item rejected as rope");
  check(RiverCrossingPolicy.reachableRope(bank,new net.runelite.api.coords.WorldPoint(102,100,0),(from,to)->to.getX()<104),"Near-bank rope has complete short walking route");
  check(!RiverCrossingPolicy.reachableRope(bank,new net.runelite.api.coords.WorldPoint(106,100,0),(from,to)->to.getX()<104),"Closer-looking rope across unwalkable river rejected");
  check(!RiverCrossingPolicy.reachableRope(bank,new net.runelite.api.coords.WorldPoint(102,100,1),(from,to)->true),"Rope on different plane rejected");
  java.util.concurrent.atomic.AtomicBoolean selectedSpell=new java.util.concurrent.atomic.AtomicBoolean(true);
  net.runelite.api.Client selectionClient=(net.runelite.api.Client)java.lang.reflect.Proxy.newProxyInstance(
      net.runelite.api.Client.class.getClassLoader(),new Class[]{net.runelite.api.Client.class},
      (proxy,method,values)->{if(method.getName().equals("isWidgetSelected"))return selectedSpell.get();
       if(method.getName().equals("setWidgetSelected")){selectedSpell.set((Boolean)values[0]);return null;}return null;});
  MicrobotInputServer.clearInventorySelection(selectionClient,"magic");
  check(selectedSpell.get(),"Opening spellbook preserves selected spell");
  MicrobotInputServer.clearInventorySelection(selectionClient,"inventory");
  check(!selectedSpell.get(),"Inventory request cancels lingering selected spell even when tab already open");
  check(ScootsLMSPlugin.killLootConfirmed(0,0,1,0),"Kill count confirms before key inventory refresh");
  check(ScootsLMSPlugin.killLootConfirmed(1,0,0,0),"New key confirms loot opportunity");
  check(!ScootsLMSPlugin.killLootConfirmed(1,1,1,1),"Repeated bridge must not reconfirm kill");
  check(!ScootsLMSPlugin.killLootConfirmed(0,1,0,1),"Match reset is not a kill");
  check(MicrobotInputServer.protectionControl("MELEE")==net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_MELEE,"Direct melee prayer mapping");
  check(MicrobotInputServer.protectionControl("RANGED")==net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_RANGE,"Direct ranged prayer mapping");
  check(MicrobotInputServer.protectionControl("MAGIC")==net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum.PROTECT_MAGIC,"Direct magic prayer mapping");
  check(MicrobotInputServer.supportedTab("magic")==net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.MAGIC,"Native magic tab mapping");
  check(MicrobotInputServer.supportedTab("inventory")==net.runelite.client.plugins.microbot.globval.enums.InterfaceTab.INVENTORY,"Native inventory tab mapping");
  check(ScootsLMSPlugin.spellBoundsReady(new java.awt.Rectangle(1200,700,22,22),1440,1000,true,new java.awt.Rectangle(1160,600,200,300)),"Resizable spell inside live panel");
  check(!ScootsLMSPlugin.spellBoundsReady(new java.awt.Rectangle(0,0,22,22),1440,1000,true,new java.awt.Rectangle(1160,600,200,300)),"Resizable placeholder outside live panel rejected");
  check(!ScootsLMSPlugin.spellBoundsReady(new java.awt.Rectangle(1200,700,22,22),1440,1000,true,null),"Resizable spell needs rendered panel");
  check(ScootsLMSPlugin.cooldownIntervalMillis(1000,2400,4200)==2400,"Slow next weapon must not delay previous fast attack");
  check(ScootsLMSPlugin.cooldownIntervalMillis(1000,4200,2400)==4200,"Fast next weapon must not shorten previous slow attack");
  check(ScootsLMSPlugin.cooldownIntervalMillis(1000,3000,2400)==3000,"Barrage timing survives a ranged swap");
  check(ScootsLMSPlugin.cooldownIntervalMillis(0,0,2400)==2400,"Opening attack uses equipped timing without observed evidence");
  PluginDescriptor descriptor=ScootsLMSPlugin.class.getAnnotation(PluginDescriptor.class);
  check(descriptor!=null&&descriptor.name().equals("Scoots LMS"),"Sideload plugin descriptor");
  check(!descriptor.enabledByDefault()&&descriptor.disableOnStartUp(),"Plugin must not start gameplay automatically");
  Path temporary=Files.createTempDirectory(Paths.get("build"),"input-test-");
  MicrobotInputServer server=new MicrobotInputServer(null,JsonObject::new,temporary);
  server.start();
  try{
   JsonObject endpoint=new JsonParser().parse(Files.readString(temporary.resolve("endpoint.json"))).getAsJsonObject();
   HttpClient http=HttpClient.newHttpClient();String token=endpoint.get("token").getAsString();
   check(send(http,endpoint,"bad-token","{\"op\":\"click\"}").statusCode()==409,"Invalid token must reject input");
   HttpResponse<String> response=send(http,endpoint,token,"{\"op\":\"click\"}");
   check(response.statusCode()==409&&response.body().contains("paused"),"Paused controller rejects input without touching Microbot");
   // Isolate the expiry guard from loopback scheduling: a deliberately slow HTTP
   // exchange can legitimately trigger the watchdog first and return "paused".
   // Network authentication/paused rejection remain covered above.
   MicrobotInputServer staleServer=new MicrobotInputServer(null,JsonObject::new,temporary);
   staleServer.toggle(); // No start(): no network worker or watchdog in this unit case.
   JsonObject stale=staleServer.process("{\"op\":\"click\",\"created_ms\":0}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
   check(!stale.get("ok").getAsBoolean()&&stale.get("error").getAsString().contains("Expired"),"Stale requests rejected before any client input");
   check(send(http,endpoint,token,"{\"op\":\"release\"}").statusCode()==200,"Cleanup remains available while paused");
   java.net.URI stateUri=java.net.URI.create("http://127.0.0.1:"+endpoint.get("port").getAsInt()+"/state");
   check(http.send(HttpRequest.newBuilder(stateUri).header("X-LMS-Token","bad-token").GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()==403,"Fallback /state rejects a bad token");
   HttpResponse<String> state=http.send(HttpRequest.newBuilder(stateUri).header("X-LMS-Token",token).GET().build(),HttpResponse.BodyHandlers.ofString());
   check(state.statusCode()==200&&state.body().equals("{}"),"Fallback /state serves the in-memory snapshot");
   check(server.process("{\"op\":\"click\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)).get("ok").getAsBoolean()==false,"Shared command path (used by Agent Server /lms/input) rejects while paused");
  }finally{server.stop();}
  check(!Files.exists(temporary.resolve("endpoint.json")),"Endpoint removed on stop");
  net.runelite.api.Player opponent=(net.runelite.api.Player)java.lang.reflect.Proxy.newProxyInstance(
      net.runelite.api.Player.class.getClassLoader(),new Class[]{net.runelite.api.Player.class},
      (proxy,method,values)->method.getName().equals("getId")?17:method.getName().equals("getName")?"Opponent":null);
  for(boolean cast:new boolean[]{false,true}){
   net.runelite.client.plugins.microbot.util.menu.NewMenuEntry entry=MicrobotInputServer.playerEntry(opponent,cast);
   check(entry.getActor()==opponent&&entry.getIdentifier()==17,"Input must remain bound to selected opponent");
   check(entry.getType()==(cast?net.runelite.api.MenuAction.WIDGET_TARGET_ON_PLAYER:net.runelite.api.MenuAction.PLAYER_SECOND_OPTION),"Correct cast/attack action even on overlap");
  }
  java.util.concurrent.atomic.AtomicInteger hp=new java.util.concurrent.atomic.AtomicInteger(95);
  java.util.concurrent.atomic.AtomicReference<net.runelite.api.GameState> game=new java.util.concurrent.atomic.AtomicReference<>(net.runelite.api.GameState.LOGGED_IN);
  net.runelite.api.Player local=(net.runelite.api.Player)java.lang.reflect.Proxy.newProxyInstance(
      net.runelite.api.Player.class.getClassLoader(),new Class[]{net.runelite.api.Player.class},
      (proxy,method,values)->method.getName().equals("isDead")?true:method.getName().equals("getId")?17:method.getName().equals("getName")?"Opponent":null);
  net.runelite.api.Client client=(net.runelite.api.Client)java.lang.reflect.Proxy.newProxyInstance(
      net.runelite.api.Client.class.getClassLoader(),new Class[]{net.runelite.api.Client.class},(proxy,method,values)->{
       switch(method.getName()){
        case "getGameState":return game.get();
        case "getLocalPlayer":return local;
        case "getBoostedSkillLevel":return hp.get();
        default:return null;
       }
      });
  MicrobotInputServer readiness=new MicrobotInputServer(client,JsonObject::new,temporary);
  check(local.isDead(),"Regression fixture keeps stale local death flag");
  check(readiness.playerNotReadyReason()==null,"Respawned lobby player with95 HP must be available despite stale dead flag");
  hp.set(0);check(readiness.playerNotReadyReason()!=null,"Actual zero HP still blocks input");
  hp.set(95);game.set(net.runelite.api.GameState.LOGIN_SCREEN);
  check(readiness.playerNotReadyReason()!=null,"Login screen still blocks input");
  for(int binding=1;binding<=12;binding++)check(ScootsLMSPlugin.tabKeyCode(binding)==(binding==8?-1:111+binding),"F-key binding mapping and reserved F8");
  check(ScootsLMSPlugin.tabKeyCode(0)==-1&&ScootsLMSPlugin.tabKeyCode(13)==-1,"Unbound/Escape tabs fall back to click");
  check(EnemyWeaponStyle.fromName("Osmumten's fang").equals("MELEE"),"Fang classified as melee");
  check(EnemyWeaponStyle.fromName("Blade of saeldor (c)").equals("MELEE"),"Saeldor classified as melee");
  check(EnemyWeaponStyle.fromName("Noxious halberd").equals("MELEE"),"Halberd classified as melee");
  check(EnemyWeaponStyle.fromName("Dragon crossbow").equals("RANGED"),"Crossbow remains ranged");
  check(EnemyWeaponStyle.fromName("Unrecognized relic").equals("NONE"),"Unknown gear is not guessed");
  net.runelite.client.plugins.microbot.util.menu.NewMenuEntry ground=MicrobotInputServer.groundEntry(new net.runelite.api.Point(120,220));
  check(ground.getType()==net.runelite.api.MenuAction.WALK&&ground.getParam0()==120&&ground.getParam1()==220,"Direct ground action matches installed native canvas WALK format");
  JsonObject enemyTile=new JsonParser().parse("{\"world_x\":10,\"world_y\":20,\"plane\":0}").getAsJsonObject();
  JsonObject currentUnder=new JsonObject();currentUnder.add("enemy_tile",enemyTile);
  JsonObject under=new JsonObject();under.addProperty("requires_freeze",true);under.add("tile",enemyTile.deepCopy());under.add("enemy",enemyTile.deepCopy());
  check(MicrobotInputServer.underPlanAllowed(under,currentUnder),"Frozen-opponent under tile allowed");
  under.addProperty("requires_freeze",false);check(!MicrobotInputServer.underPlanAllowed(under,currentUnder),"General spacing rejected");
  under.addProperty("requires_freeze",true);under.getAsJsonObject("tile").addProperty("world_x",11);
  check(!MicrobotInputServer.underPlanAllowed(under,currentUnder),"Lateral tile rejected even with a freeze flag");
  JsonObject spacingCurrent=new JsonParser().parse("{\"my_hp\":90,\"weapon_name\":\"Rune crossbow\",\"enemy_tile\":{\"world_x\":14,\"world_y\":10,\"plane\":0}}").getAsJsonObject();
  JsonObject spacingPlan=new JsonParser().parse("{\"requires_freeze\":false,\"origin\":{\"world_x\":10,\"world_y\":10,\"plane\":0},\"enemy\":{\"world_x\":14,\"world_y\":10,\"plane\":0},\"tile\":{\"world_x\":10,\"world_y\":11,\"plane\":0}}").getAsJsonObject();
  JsonObject spacingTile=spacingPlan.getAsJsonObject("tile").deepCopy();spacingTile.addProperty("enemy_line_of_sight",true);
  check(MicrobotInputServer.spacingPlanAllowed(spacingPlan,spacingCurrent,spacingTile),"Native recovery spacing preserves range and LoS");
  spacingTile.addProperty("enemy_line_of_sight",false);check(!MicrobotInputServer.spacingPlanAllowed(spacingPlan,spacingCurrent,spacingTile),"No spacing into blocked LoS");
  spacingTile.addProperty("enemy_line_of_sight",true);spacingCurrent.addProperty("fog_danger",true);check(!MicrobotInputServer.spacingPlanAllowed(spacingPlan,spacingCurrent,spacingTile),"Gas escape outranks optional combat spacing");
  spacingCurrent.addProperty("fog_danger",false);spacingCurrent.addProperty("my_hp",35);check(!MicrobotInputServer.spacingPlanAllowed(spacingPlan,spacingCurrent,spacingTile),"Urgent healing outranks spacing");
  EnemyStaffAttack staffMelee=new EnemyStaffAttack();
  staffMelee.observe(23613,440,true,1,50,1000);
  check(staffMelee.melee(23613,1,50),"Staff of the Dead melee sweep is melee, not casting");
  staffMelee.observe(23613,440,false,1,51,1600);
  check(!staffMelee.melee(23613,1,51),"Attack on another target cannot sustain staff evidence");
  staffMelee.observe(23613,440,true,1,52,2000);staffMelee.observe(23613,1979,true,1,53,2600);
  check(!staffMelee.melee(23613,1,53),"Real cast clears staff melee evidence");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.AGS_SPECIAL_PLAYER),"AGS special supplies observed attack timing");
  EnemyCastEvidence agsEvidence=new EnemyCastEvidence();agsEvidence.observe(1979,true,100);agsEvidence.observe(net.runelite.api.gameval.AnimationID.AGS_SPECIAL_PLAYER,true,101);
  check(agsEvidence.attackStyle().equals("MELEE")&&!agsEvidence.magic(101),"Observed AGS special overrides stale casting evidence");
  EnemyCastEvidence casts=new EnemyCastEvidence();
  casts.observe(1979,true,40);casts.observe(440,true,41);
  check(casts.attackStyle().equals("MELEE")&&!casts.magic(41),"Melee sweep clears older magic evidence");
  casts.observe(1979,true,100);check(casts.magic(100),"Ancient cast overrides crossbow equipment");
  check(casts.magic(102)&&!casts.magic(103),"Casting evidence expires without polling refresh");
  casts.observe(1979,true,110);casts.observe(-1,true,111);check(casts.magic(111),"Idle does not erase newly launched spell");
  casts.observe(4230,true,111);check(!casts.magic(111),"Actual crossbow attack clears magic override");
  casts.observe(1979,false,120);check(!casts.magic(120),"Cast targeting another player ignored");
  casts.observe(7855,true,130);check(casts.magic(130),"Surge casting evidence supported");
  casts.clear();check(!casts.magic(130),"Target reset clears casting evidence");
  casts.observe(1979,true,140);check(casts.attackStyle().equals("MAGIC")&&casts.attackTick()==140,"Real cast produces attack-style evidence");
  casts.observe(-1,true,141);check(casts.attackTick()==140,"Idle cannot refresh attack evidence");
  casts.observe(4230,true,142);check(casts.attackStyle().equals("RANGED")&&casts.attackTick()==142,"Actual crossbow firing produces ranged evidence");
  casts.observe(1658,true,143);check(casts.attackStyle().equals("MELEE"),"Whip attack supplies melee evidence");
  casts.clear();check(casts.attackStyle().equals("NONE")&&casts.attackTick()==-1,"Target change clears attack history");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(7045)&&ScootsLMSPlugin.isTrackedAttackAnimation(7054),"Godsword slash/smash count as attacks");
  check(!ScootsLMSPlugin.isTrackedAttackAnimation(7055)&&!ScootsLMSPlugin.isTrackedAttackAnimation(7056),"Godsword defence cannot count as an attack");
  check(EnemyWeaponStyle.fromName("Dual macuahuitl").equals("MELEE"),"Dual macuahuitl must select melee protection");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_KNIFE),"Dragon knife normal throw updates attack timing");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_KNIFE_P),"Poisoned Dragon knife normal throw tracked");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_TKNIVES_SPEC),"Dragon knife special throw tracked");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.HUMAN_DRAGON_TKNIVES_SPEC_POISON),"Poisoned Dragon knife special throw tracked");
  check(!ScootsLMSPlugin.isTrackedAttackAnimation(net.runelite.api.gameval.AnimationID.DRAGON_TKNIVES_SPEC),"Knife projectile animation is not a local player attack");
  check(ScootsLMSPlugin.isTrackedAttackAnimation(10989),"Dual macuahuitl crush tracked as an attack");
  casts.observe(10989,true,150);check(casts.attackStyle().equals("MELEE"),"Macuahuitl attack evidence is melee");
  net.runelite.api.coords.WorldPoint riverStart=new net.runelite.api.coords.WorldPoint(14018,9296,0),riverGoal=new net.runelite.api.coords.WorldPoint(14032,9309,0);
  check(RiverCrossingPolicy.helps(riverStart,new net.runelite.api.coords.WorldPoint(14029,9296,0),riverGoal),"Crossing toward diagonal safe goal allowed");
  check(!RiverCrossingPolicy.helps(riverStart,new net.runelite.api.coords.WorldPoint(14010,9296,0),riverGoal),"Rock leading away from safety rejected");
  check(!RiverCrossingPolicy.helps(riverStart,new net.runelite.api.coords.WorldPoint(14029,9296,1),riverGoal),"Wrong-plane crossing rejected");
  JsonObject crossing=new JsonParser().parse("{\"id\":29102,\"action\":\"Cross-to\",\"scene_x\":50,\"scene_y\":51,\"world_x\":14029,\"world_y\":9296,\"plane\":0}").getAsJsonObject();
  JsonObject crossingState=new JsonObject();crossingState.add("fog_crossing",crossing);
  check(MicrobotInputServer.crossingMatches(crossing.deepCopy(),crossingState),"Exact exported crossing binds request");
  JsonObject wrongCross=crossing.deepCopy();wrongCross.addProperty("scene_x",49);
  check(!MicrobotInputServer.crossingMatches(wrongCross,crossingState),"Changed crossing location rejected");
  check(MicrobotInputServer.objectAction(1)==net.runelite.api.MenuAction.GAME_OBJECT_SECOND_OPTION,"Cross-to uses live action index, not mining default");
  casts.observe(7514,true,160);check(casts.attackStyle().equals("MELEE"),"Dragon claw special is melee attack evidence");
  casts.observe(7552,true,161);check(casts.attackStyle().equals("RANGED"),"Alternative crossbow firing is ranged evidence");
  casts.observe(1062,true,170);check(casts.attackStyle().equals("MELEE")&&casts.attackAnimation()==1062,"Dagger spec retains exact attack evidence after equipment swap");
  casts.observe(4230,true,171);check(casts.attackStyle().equals("RANGED")&&casts.attackAnimation()==4230,"New ranged attack replaces prior dagger spec evidence");
  check(!ScootsLMSPlugin.spellBoundsReady(new java.awt.Rectangle(0,0,22,22),765,503,false,null),"Observed 11,11 placeholder spell point rejected");
  check(ScootsLMSPlugin.spellBoundsReady(new java.awt.Rectangle(607,422,22,22),765,503,false,null),"Rendered Ice Barrage bounds inside fixed spellbook accepted");
  check(!ScootsLMSPlugin.spellBoundsReady(new java.awt.Rectangle(607,100,22,22),765,503,false,null),"Tab row cannot be a spell point");
  FogTravelTarget blockedHop=new FogTravelTarget();
  net.runelite.api.coords.WorldPoint blockedOrigin=new net.runelite.api.coords.WorldPoint(13064,3941,0),oldHop=new net.runelite.api.coords.WorldPoint(13059,3947,0),liveHint=new net.runelite.api.coords.WorldPoint(13031,3987,0);
  blockedHop.select(blockedOrigin,oldHop);
  check(blockedHop.select(blockedOrigin,liveHint).equals(oldHop),"Normal moving hint keeps stable hop");
  check(blockedHop.refreshBlocked(blockedOrigin,liveHint).equals(liveHint),"Blocked stale river hop refreshes to current hint");
  TargetLockRegression.run();
  FogBoundaryRegression.run();
  RewardPointsRegression.run();
  PrayerActivationGuard prayerGuard=new PrayerActivationGuard();
  check(!prayerGuard.claim("MELEE",true,1000),"Active protection must never be toggled");
  check(prayerGuard.claim("MELEE",false,1000),"Inactive protection can be activated");
  check(!prayerGuard.claim("MELEE",false,1600),"Stale snapshot must not cause duplicate activation");
  check(prayerGuard.claim("MAGIC",false,1601),"A different protection switch remains immediate");
  check(prayerGuard.claim("MELEE",false,1602),"Switching back after another prayer is allowed");
  check(prayerGuard.claim("MELEE",false,2600),"Unconfirmed activation can be retried after bounded delay");
  check(LMSRewardPoints.award("You have been awarded <col=ff0000>3</col> points.")==3,"Tagged game reward parsing");
  check(LMSRewardPoints.award("You have earned 5 Last Man Standing points!")==5,"Explicit LMS award parsing");
  check(LMSRewardPoints.award("Rune pouch 75 points")==null,"Item prices must never count as awards");
  check(LMSRewardPoints.award("You have 146 points.")==null,"Totals must not be added as rewards");
  System.out.println("Microbot descriptor and loopback input safeguards passed; no game input executed.");
 }
}
