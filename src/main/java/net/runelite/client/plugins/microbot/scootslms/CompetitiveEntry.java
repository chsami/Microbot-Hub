package net.runelite.client.plugins.microbot.scootslms;
import com.google.gson.JsonObject;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
/** Competitive-only semantic entry. No input is dispatched by this policy. */
final class CompetitiveEntry {
 static boolean allowed(JsonObject current,JsonObject request) {
  try {
   if(!"REQUEUE".equals(current.get("phase").getAsString()) || current.get("in_instance").getAsBoolean()
       || current.get("lms_match_active").getAsBoolean())return false;
   JsonObject gate=current.getAsJsonObject("competitive_barrier");
   if(gate==null || gate.get("id").getAsInt()!=39640 || gate.get("distance").getAsInt()>12
       || !"Pass-Through".equalsIgnoreCase(gate.get("action").getAsString()))return false;
   for(String key:new String[]{"id","scene_x","scene_y"})
    if(!gate.get(key).equals(request.get(key)))return false;
   return true;
  } catch(RuntimeException missing) {return false;}
 }
 static NewMenuEntry entry(int index,int sx,int sy) {
  return new NewMenuEntry().option("Pass-Through").target("Competitive")
    .type(MicrobotInputServer.objectAction(index)).identifier(39640).param0(sx).param1(sy).itemId(-1);
 }
}
