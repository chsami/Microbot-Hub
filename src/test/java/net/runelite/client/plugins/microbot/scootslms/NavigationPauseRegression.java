package net.runelite.client.plugins.microbot.scootslms;
import net.runelite.api.coords.WorldPoint;
final class NavigationPauseRegression {
 static void run(){
  WorldPoint origin=new WorldPoint(0,0,0),intermediate=new WorldPoint(3,4,0);
  java.util.function.BiPredicate<WorldPoint,WorldPoint> shortBranch=(a,b)->b.equals(new WorldPoint(0,1,0));
  var tolerant=FogRoutePlanner.plan(origin,intermediate,-5,5,-5,5,shortBranch);
  var exact=FogRoutePlanner.plan(origin,intermediate,-5,5,-5,5,0,shortBranch);
  OfflineSmokeTest.check("arrival area".equals(tolerant.status)&&tolerant.path.size()==1,
    "Reproduce adjacent waypoint incorrectly accepted near an intermediate endpoint");
  OfflineSmokeTest.check("blocked".equals(exact.status)&&exact.path.isEmpty(),
    "Intermediate targets require actual route progress, allowing fallback to the real goal");
  OfflineSmokeTest.check(!InputPauseState.effectiveArmed(true,true),"Global pause suppresses an armed native controller");
  OfflineSmokeTest.check(!InputPauseState.effectiveArmed(false,false),"Global resume never bypasses F8 pause");
  OfflineSmokeTest.check(InputPauseState.effectiveArmed(true,false),"Both controls must permit input");
  OfflineSmokeTest.check(InputPauseState.reason("running",true).contains("amber play"),"Core pause names the correct resume control");
 }
}
