package net.runelite.client.plugins.microbot.scootslms;
import com.google.gson.*;
import java.util.*;
/** Menu receipt is action evidence, not proof of animation or damage. */
final class PlayerActionEvidence {
 private String target;private int index=-1,intentTick=-1000;private long sequence=0;private final ArrayDeque<JsonObject> history=new ArrayDeque<>();
 synchronized void clear(){target=null;index=-1;intentTick=-1000;history.clear();sequence=0;}
 synchronized void intent(String name,int id,int tick){target=name;index=id;intentTick=tick;}
 synchronized boolean recent(String name,int tick){return name!=null&&name.equals(target)&&tick>=intentTick&&tick-intentTick<=6;}
 synchronized void menu(String option,String text,int action,int id,String actualPlayer,int tick,boolean consumed){
  JsonObject e=new JsonObject();e.addProperty("sequence",++sequence);e.addProperty("tick",tick);e.addProperty("option",shortText(option));e.addProperty("target_text",shortText(text));e.addProperty("action_id",action);e.addProperty("player_index",id);e.addProperty("actual_player",actualPlayer);e.addProperty("consumed",consumed);
  boolean bound=target!=null&&tick>=intentTick&&tick-intentTick<=3;
  e.addProperty("expected_player",bound?target:null);e.addProperty("expected_index",bound?index:-1);
  e.addProperty("identity_matches",bound&&id==index&&target.equals(actualPlayer));e.addProperty("association",bound?"recent controller intent; manual action remains possible":"unbound");
  history.addLast(e);while(history.size()>30)history.removeFirst();
 }
 static String shortText(String text){if(text==null)return "";String s=text.replaceAll("<[^>]*>","");return s.substring(0,Math.min(160,s.length()));}
 synchronized JsonArray snapshot(){JsonArray a=new JsonArray();for(JsonObject e:history)a.add(e.deepCopy());return a;}
}
