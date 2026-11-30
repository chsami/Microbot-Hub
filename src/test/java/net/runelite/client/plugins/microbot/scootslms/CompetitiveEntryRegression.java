package net.runelite.client.plugins.microbot.scootslms;
import com.google.gson.JsonObject;
import net.runelite.api.MenuAction;
final class CompetitiveEntryRegression {
 static void run() {
  JsonObject gate=new JsonObject();gate.addProperty("id",39640);gate.addProperty("scene_x",45);gate.addProperty("scene_y",55);gate.addProperty("distance",1);gate.addProperty("action","Pass-Through");
  JsonObject current=new JsonObject();current.addProperty("phase","REQUEUE");current.addProperty("in_instance",false);current.addProperty("lms_match_active",false);current.add("competitive_barrier",gate);
  JsonObject request=gate.deepCopy();
  OfflineSmokeTest.check(CompetitiveEntry.allowed(current,request),"Nearby live Competitive gate admitted without hover menu evidence");
  var entry=CompetitiveEntry.entry(0,45,55);
  OfflineSmokeTest.check(entry.getIdentifier()==39640&&entry.getType()==MenuAction.GAME_OBJECT_FIRST_OPTION
   &&entry.getParam0()==45&&entry.getParam1()==55&&"Pass-Through".equals(entry.getOption()),"Pass-Through binds exact Competitive object and tile");
  current.addProperty("phase","COMBAT");OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Never cross during combat");current.addProperty("phase","REQUEUE");
  current.addProperty("in_instance",true);OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Reject instanced entry");current.addProperty("in_instance",false);
  current.addProperty("lms_match_active",true);OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Reject active match");current.addProperty("lms_match_active",false);
  gate.addProperty("id",39641);OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Reject other game modes");gate.addProperty("id",39640);
  request.addProperty("scene_x",46);OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Reject changed gate tile");request.addProperty("scene_x",45);
  gate.addProperty("distance",13);OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Reject distant gate");gate.addProperty("distance",1);
  gate.addProperty("action","Leave");OfflineSmokeTest.check(!CompetitiveEntry.allowed(current,request),"Reject changed action");
  OfflineSmokeTest.check(!CompetitiveEntry.allowed(new JsonObject(),request),"Fail closed on missing state");
 }
}
