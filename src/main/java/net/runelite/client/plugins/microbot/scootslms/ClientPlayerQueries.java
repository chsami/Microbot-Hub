package net.runelite.client.plugins.microbot.scootslms;
import net.runelite.api.*;
import java.util.*;
import net.runelite.client.plugins.microbot.Microbot;
/** Query cache actors are reconciled with this frame's live scene before use. */
final class ClientPlayerQueries {
 static List<Player> players(Client client){
  List<Player> live=new ArrayList<>();for(Player p:client.getPlayers())if(p!=null)live.add(p);
  List<Player> result=new ArrayList<>();
  try{
   var cache=Microbot.getRs2PlayerCache();
   if(cache!=null)for(var model:cache.query().toListOnClientThread()){
    Player p=model.getPlayer();if(p!=null&&live.stream().anyMatch(q->q==p)&&!result.contains(p))result.add(p);
   }
  }catch(RuntimeException ignored){} // Cache startup cannot prevent a live-scene lookup.
  for(Player p:live)if(!result.contains(p))result.add(p);
  return result;
 }
 static Player identity(List<Player> players,String name,int index){
  return players.stream().filter(p->name!=null&&name.equals(p.getName())&&(index<0||index==p.getId())).findFirst().orElse(null);
 }
}
