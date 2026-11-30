package net.runelite.client.plugins.microbot.scootslms;
import com.google.gson.JsonObject;
import java.util.*;
/** Server feedback is bound only to a recently submitted attack, never player chat. */
final class CombatFeedback {
 private String target;private int submitted=-1000;
 private String noticeTarget,noticeKind,noticeText;private int noticeTick=-1000;
 private final Map<String,Integer> busyUntil=new HashMap<>();
 synchronized void clear(){target=null;submitted=-1000;noticeTarget=null;noticeTick=-1000;busyUntil.clear();}
 synchronized void submitted(String name,int tick){target=name;submitted=tick;}
 static String kind(String text){
  String s=text==null?"":text.replaceAll("<[^>]*>"," ").toLowerCase(Locale.ROOT).trim();
  if(s.contains("someone else")&&s.contains("fighting")||s.contains("already being attacked")||s.contains("already fighting your opponent"))return "target_busy";
  if(s.contains("can't reach")||s.contains("cannot reach"))return "unreachable";
  if(s.contains("not enough")&&s.contains("rune")||s.contains("no ammunition")||s.contains("no ammo")||s.contains("no bolts")||s.contains("no arrows"))return "equipment_or_spell";
  return null;
 }
 synchronized boolean observe(String text,int tick){
  String kind=kind(text);if(kind==null||target==null||tick<submitted||tick-submitted>2)return false;
  noticeTarget=target;noticeKind=kind;noticeText=text.replaceAll("<[^>]*>"," ");noticeTick=tick;
  if(kind.equals("target_busy"))busyUntil.put(target,tick+10);
  return true;
 }
 synchronized boolean busy(String name,int tick){busyUntil.entrySet().removeIf(e->e.getValue()<=tick);return name!=null&&busyUntil.getOrDefault(name,-1)>tick;}
 synchronized JsonObject snapshot(int tick){
  if(noticeTarget==null||tick-noticeTick>6)return null;
  JsonObject o=new JsonObject();o.addProperty("target",noticeTarget);o.addProperty("kind",noticeKind);o.addProperty("message",noticeText);o.addProperty("tick",noticeTick);o.addProperty("age_ticks",tick-noticeTick);return o;
 }
}
