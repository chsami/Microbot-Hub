package net.runelite.client.plugins.microbot.scootslms;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.*;
import net.runelite.api.coords.WorldPoint;
final class TargetLockRegression {
 static class Fixture {
  String name;int x;int animation=-1;boolean dead;Player interaction;
  Fixture(String name,int x){this.name=name;this.x=x;}
  Player actor(){return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(p,m,a)->{
   switch(m.getName()){
    case "getId":return name.hashCode()&2047;case "getAnimation":return animation;case "getName":return name;case "getWorldLocation":return new WorldPoint(x,3200,0);
    case "getHealthRatio":return dead?0:-1;case "isDead":return dead;case "getInteracting":return interaction;
    case "hashCode":return System.identityHashCode(p);case "equals":return p==a[0];default:return null;
   }
  });}
 }
 static void run()throws Exception {
  Fixture self=new Fixture("Local",3200),enemy=new Fixture("Enemy",3202),crowd=new Fixture("Bystander",3201);
  Player local=self.actor(),opponent=enemy.actor(),other=crowd.actor();
  OfflineSmokeTest.check(ClientPlayerQueries.identity(Arrays.asList(local,opponent,other),"Enemy",opponent.getId())==opponent,"Live player query matches name and index");
  OfflineSmokeTest.check(ClientPlayerQueries.identity(Arrays.asList(local,opponent,other),"Enemy",other.getId())==null,"Mismatched scene index cannot redirect an attack");
  List<Player> players=new ArrayList<>(Arrays.asList(local,opponent,other));AtomicInteger tick=new AtomicInteger(1);
  Client client=(Client)Proxy.newProxyInstance(Client.class.getClassLoader(),new Class[]{Client.class},(p,m,a)->{
   if(m.getName().equals("getLocalPlayer"))return local;if(m.getName().equals("getPlayers"))return players;if(m.getName().equals("getTickCount"))return tick.get();return null;
  });
  ScootsLMSPlugin plugin=new ScootsLMSPlugin();Field field=ScootsLMSPlugin.class.getDeclaredField("client");field.setAccessible(true);field.set(plugin,client);
  Method select=ScootsLMSPlugin.class.getDeclaredMethod("findBestOpponent",Player.class,boolean.class);select.setAccessible(true);
  self.interaction=opponent;
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Acquire actual opponent");
  self.interaction=other;tick.set(40);
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Crowd/local interaction change must not replace a living locked opponent");
  self.interaction=null;crowd.interaction=local;
  Field auditField=ScootsLMSPlugin.class.getDeclaredField("playerActions");auditField.setAccessible(true);
  PlayerActionEvidence audit=(PlayerActionEvidence)auditField.get(plugin);audit.intent("Enemy",opponent.getId(),tick.get());
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Recent locked-player intent survives brief interaction gap in a crowd");
  crowd.interaction=null;
  self.interaction=null;players.remove(opponent);
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==null,"Missing opponent holds attacks instead of selecting nearby bystander");
  tick.set(45);players.add(opponent);
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Recover same opponent after brief disappearance");
  Field owner=ScootsLMSPlugin.class.getDeclaredField("staffEvidenceActor");owner.setAccessible(true);owner.set(plugin,opponent);
  Field staffField=ScootsLMSPlugin.class.getDeclaredField("enemyStaffAttack");staffField.setAccessible(true);
  EnemyStaffAttack evidence=(EnemyStaffAttack)staffField.get(plugin);evidence.observe(123,412,true,1,50,1000);
  Field tracked=ScootsLMSPlugin.class.getDeclaredField("trackedOpponent");tracked.setAccessible(true);tracked.set(plugin,null);
  Method track=ScootsLMSPlugin.class.getDeclaredMethod("trackOpponent",Player.class);track.setAccessible(true);track.invoke(plugin,opponent);
  OfflineSmokeTest.check(evidence.melee(123,1,51),"Staff melee evidence survives same-opponent tick refresh");
  track.invoke(plugin,other);OfflineSmokeTest.check(evidence.animation()==-1,"Changing opponent clears staff evidence");
  self.animation=7516;self.interaction=opponent;
  net.runelite.api.events.AnimationChanged animationEvent=new net.runelite.api.events.AnimationChanged();animationEvent.setActor(local);
  plugin.onAnimationChanged(animationEvent);
  Field attackStamp=ScootsLMSPlugin.class.getDeclaredField("attackAnimationMillis");attackStamp.setAccessible(true);
  OfflineSmokeTest.check(attackStamp.getLong(plugin)>0,"Elder maul attack classified from actual animation event");
  attackStamp.setLong(plugin,123);self.animation=7517;
  plugin.onAnimationChanged(animationEvent);
  OfflineSmokeTest.check(attackStamp.getLong(plugin)==123,"Elder maul block must not count as attack");
  self.animation=428;plugin.onAnimationChanged(animationEvent);
  OfflineSmokeTest.check(attackStamp.getLong(plugin)>123,"Noxious halberd normal attack classified");
  attackStamp.setLong(plugin,123);self.animation=430;plugin.onAnimationChanged(animationEvent);
  OfflineSmokeTest.check(attackStamp.getLong(plugin)==123,"Halberd block must not count as attack");
  self.animation=1979;plugin.onAnimationChanged(animationEvent);
  Field actualAttackId=ScootsLMSPlugin.class.getDeclaredField("observedAttackAnimationId");actualAttackId.setAccessible(true);
  OfflineSmokeTest.check(actualAttackId.getInt(plugin)==1979,"Confirmed magic animation persists for post-cast tank recovery");
  self.animation=1156;plugin.onAnimationChanged(animationEvent);
  OfflineSmokeTest.check(actualAttackId.getInt(plugin)==1979,"Defence animation cannot overwrite confirmed outgoing attack identity");
  self.interaction=null;
  enemy.dead=true;
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==other,"Confirmed death releases lock for next fight");
  enemy.dead=false;enemy.interaction=local;self.interaction=null;
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Incoming attacker interrupts inactive old target lock during travel");
  crowd.interaction=local;
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Existing active fight retains its target despite another queued attacker");
  Field feedbackField=ScootsLMSPlugin.class.getDeclaredField("combatFeedback");feedbackField.setAccessible(true);
  CombatFeedback feedback=(CombatFeedback)feedbackField.get(plugin);
  enemy.interaction=null;crowd.interaction=null;self.interaction=opponent;
  feedback.submitted("Enemy",tick.get());
  net.runelite.api.events.ChatMessage rejectionChat=new net.runelite.api.events.ChatMessage();
  rejectionChat.setType(net.runelite.api.ChatMessageType.PUBLICCHAT);rejectionChat.setMessage("Someone else is already fighting your opponent.");
  plugin.onChatMessage(rejectionChat);OfflineSmokeTest.check(!feedback.busy("Enemy",tick.get()),"Player chat cannot reject targets");
  rejectionChat.setType(net.runelite.api.ChatMessageType.GAMEMESSAGE);plugin.onChatMessage(rejectionChat);
  OfflineSmokeTest.check(feedback.busy("Enemy",tick.get()),"Game rejection records availability hold");
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==other,"Server-rejected busy target releases acquisition lock");
  enemy.interaction=local;
  OfflineSmokeTest.check(select.invoke(plugin,local,true)==opponent,"Actual incoming attacker overrides a previous busy rejection");

 }
}
