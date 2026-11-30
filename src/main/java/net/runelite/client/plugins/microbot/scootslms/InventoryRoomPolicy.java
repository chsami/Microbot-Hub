package net.runelite.client.plugins.microbot.scootslms;
import com.google.gson.*;
import java.util.*;
/** Native proof for a carried discard: replacement must already be owned. */
final class InventoryRoomPolicy {
 static final String[] STATS={"melee_attack","range_attack","magic_attack","strength_bonus","range_strength","magic_damage","defence_stab","defence_slash","defence_crush","defence_magic","defence_range","prayer_bonus"};
 static int rank(String name){
  String s=name.toLowerCase(Locale.ROOT).trim();
  if(s.equals("voidwaker"))return 6;if(s.equals("dragon claws"))return 5;if(s.equals("burning claws"))return 4;if(s.equals("armadyl godsword"))return 3;if(s.startsWith("granite maul"))return 2;if(s.startsWith("dragon dagger"))return 1;return 0;
 }
 static boolean allowed(JsonObject old,JsonObject kept,String kind){
  if(old==null||!old.has("quantity")||old.get("quantity").getAsInt()!=1)return false;
  String name=old.get("name").getAsString().toLowerCase(Locale.ROOT);
  if("empty_vial".equals(kind))return name.equals("vial")&&!old.has("equip_slot");
  if(kept==null||old.get("id").getAsInt()==kept.get("id").getAsInt())return false;
  if("redundant_spec".equals(kind))return rank(name)>0&&rank(kept.get("name").getAsString())>=rank(name);
  if(!"owned_upgrade".equals(kind)||!old.has("equip_slot")||!kept.has("equip_slot")||old.get("equip_slot").getAsInt()!=kept.get("equip_slot").getAsInt())return false;
  int slot=old.get("equip_slot").getAsInt();
  if(!Set.of(0,2,3,4,5,7,9,10).contains(slot)||rank(name)>0)return false;
  boolean known=false;for(String prefix:new String[]{"rune crossbow","abyssal whip","ancient staff","ghostly ","mystic ","black d'hide","blue d'hide","red d'hide","green d'hide","rune platelegs","rune platebody","rune kiteshield","rune full helm","rune boots","climbing boots","combat bracelet","amulet of strength","amulet of glory"})if(name.startsWith(prefix))known=true;
  if(name.equals("torag's platelegs"))known=true;
  if(name.equals("dragon crossbow"))known=true;
  if(!known)return false;
  if(slot==3){
   String style=EnemyWeaponStyle.fromName(name),other=EnemyWeaponStyle.fromName(kept.get("name").getAsString());
   if(!style.equals(other)||style.equals("NONE")||!old.has("two_handed")||!kept.has("two_handed")||old.get("two_handed").getAsBoolean()!=kept.get("two_handed").getAsBoolean())return false;
   if(name.contains("crossbow")!=kept.get("name").getAsString().toLowerCase(Locale.ROOT).contains("crossbow"))return false;
   if(!old.has("attack_speed")||!kept.has("attack_speed")||old.get("attack_speed").getAsInt()<=0||kept.get("attack_speed").getAsInt()<=0||kept.get("attack_speed").getAsInt()>old.get("attack_speed").getAsInt())return false;
  }
  boolean stronger=false;
  for(String stat:STATS){if(!old.has(stat)||!kept.has(stat))return false;double a=old.get(stat).getAsDouble(),b=kept.get(stat).getAsDouble();if(b<a)return false;if(b>a)stronger=true;}
  return stronger;
 }
}
