package net.runelite.client.plugins.microbot.scootslms;
import net.runelite.api.*;
import net.runelite.api.events.ChatMessage;
final class RewardPointsRegression {
 static void set(Object obj,String name,Object value)throws Exception{java.lang.reflect.Field f=obj.getClass().getDeclaredField(name);f.setAccessible(true);f.set(obj,value);}
 static Object get(Object obj,String name)throws Exception{java.lang.reflect.Field f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);}
 static void run()throws Exception{
  Client client=(Client)java.lang.reflect.Proxy.newProxyInstance(Client.class.getClassLoader(),new Class[]{Client.class},(p,m,a)->{
   switch(m.getName()){case "getGameState":return GameState.LOGGED_IN;case "getAccountHash":return 123L;case "getTickCount":return 50;default:return null;}
  });
  ScootsLMSPlugin plugin=new ScootsLMSPlugin();set(plugin,"client",client);set(plugin,"lmsRewardPoints",146);set(plugin,"pointsAccountHash",123L);set(plugin,"pointsMatchRecentUntil",100);set(plugin,"pointsReliableBeforeMatch",true);
  ChatMessage event=new ChatMessage();event.setMessage("You have been awarded 3 points.");event.setType(ChatMessageType.PUBLICCHAT);
  plugin.onChatMessage(event);OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(146),"Player chat cannot change points");
  event.setType(ChatMessageType.GAMEMESSAGE);plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(149),"Reported LMS award increments checked balance");
  plugin.onChatMessage(event);OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(149),"One award counted per match");
  set(plugin,"pointsAwardedForMatch",false);set(plugin,"pointsMatchRecentUntil",40);plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(149),"Unrelated awards outside match window ignored");
  set(plugin,"pointsMatchRecentUntil",100);event.setType(ChatMessageType.SPAM);event.setMessage("You now have 152 Last Man Standing points.");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(152),"Server chat total replaces balance without addition");
  set(plugin,"lmsRewardPoints",null);event.setType(ChatMessageType.MESBOX);event.setMessage("You have a total of 155 points.");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(155),"Authoritative total establishes missing baseline");
  event.setType(ChatMessageType.PUBLICCHAT);event.setMessage("You now have 999 points.");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(155),"Player chat total ignored");

  set(plugin,"lmsRewardPoints",null);event.setType(ChatMessageType.GAMEMESSAGE);event.setMessage("You have earned 3 points. Total: 207");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(207),"Actual LMS message establishes exact total without shop baseline");
  plugin.onChatMessage(event);OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(207),"Repeated total cannot double count award");
  OfflineSmokeTest.check(LMSRewardPoints.chatTotal("You have earned <col=ff0000>3</col> points. Total: 1,207")==1207,"Tagged comma total parsed");

  event.setMessage("You have earned <col=ff0000>3 points</col>. Total: <col=ff0000>210</col>.");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(210),"Live colour-tagged message replaces stale balance");
  OfflineSmokeTest.check(LMSRewardPoints.chatTotal("You have earned  3 points . Total:  210 .")==210,"Exact stripped live log whitespace parsed");
  OfflineSmokeTest.check(LMSRewardPoints.award("You have earned  3 points . Total:  210 .")==3,"Formatted award parsed");

  event.setMessage("You earned no points. Total: <col=ff0000>220</col>.");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(220)&&Boolean.TRUE.equals(get(plugin,"pointsVerified")),"Zero-point result verifies reported total");
  set(plugin,"pointsVerified",false);
  event.setMessage("You have earned <col=ff0000>1 point</col>. Total: <col=ff0000>221</col>.");plugin.onChatMessage(event);
  OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(221)&&Boolean.TRUE.equals(get(plugin,"pointsVerified")),"Singular live reward updates and verifies total");
  plugin.onChatMessage(event);OfflineSmokeTest.check(get(plugin,"lmsRewardPoints").equals(221),"Duplicate singular total not added twice");
  OfflineSmokeTest.check(LMSRewardPoints.chatTotal("You earned no points. Total:  220 .")==220,"Exact zero-reward log format");
  OfflineSmokeTest.check(LMSRewardPoints.chatTotal("You have earned  1 point . Total:  221 .")==221,"Exact singular reward log format");
  OfflineSmokeTest.check(LMSRewardPoints.award("You have earned 1 point.")==1,"Singular award without total");
  OfflineSmokeTest.check(LMSRewardPoints.chatTotal("Rune pouch 75 points. Total: 221")==null,"Shop prices do not become authoritative totals");

 }
}
