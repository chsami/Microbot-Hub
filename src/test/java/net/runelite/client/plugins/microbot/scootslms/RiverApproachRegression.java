package net.runelite.client.plugins.microbot.scootslms;
import java.util.*;
import net.runelite.api.coords.WorldPoint;
final class RiverApproachRegression {
 static void run(){
  WorldPoint origin=new WorldPoint(8,25,0),near=new WorldPoint(8,0,0),far=new WorldPoint(0,0,0),goal=new WorldPoint(-12,25,0);
  Map<WorldPoint,WorldPoint> previous=new HashMap<>();previous.put(origin,null);
  for(int y=24;y>=1;y--)previous.put(new WorldPoint(8,y,0),new WorldPoint(8,y+1,0));
  var blocked=new FogRoutePlanner.Result(Collections.emptyList(),"blocked",previous.size(),previous);
  OfflineSmokeTest.check(!RiverCrossingPolicy.helps(origin,far,goal),"Reproduce required southward detour rejected by old closer-rock heuristic");
  var approach=RiverApproach.choose(origin,goal,List.of(near,far),blocked);
  OfflineSmokeTest.check(approach!=null&&approach.near.equals(near)&&approach.far.equals(far)
   &&approach.path.size()==24&&approach.path.get(23).equals(new WorldPoint(8,1,0)),
   "Use collision-proven near-bank approach, then the opposite-bank rock despite initial detour");
  var complete=new FogRoutePlanner.Result(List.of(goal),"complete",previous.size(),previous);
  OfflineSmokeTest.check(RiverApproach.choose(origin,goal,List.of(near,far),complete)==null,"Keep proven northern walking route");
  var committed=new FogRoutePlanner.Result(List.of(goal),"committed route",previous.size(),previous);
  OfflineSmokeTest.check(RiverApproach.choose(origin,goal,List.of(near,far),committed)==null,"Do not abandon a committed bridge route");
  OfflineSmokeTest.check(RiverApproach.choose(origin,goal,List.of(near),blocked)==null,"A lone rock does not prove a crossing pair");
  Map<WorldPoint,WorldPoint> bothBanks=new HashMap<>(previous);bothBanks.put(new WorldPoint(0,1,0),origin);
  var reachableFar=new FogRoutePlanner.Result(Collections.emptyList(),"blocked",bothBanks.size(),bothBanks);
  OfflineSmokeTest.check(RiverApproach.choose(origin,goal,List.of(near,far),reachableFar)==null,"Reject a walking-reachable rock as an opposite-bank target");
  OfflineSmokeTest.check(RiverApproach.choose(origin,new WorldPoint(30,25,0),List.of(near,far),blocked)==null,"Reject crossing away from goal from its departure bank");
  WorldPoint atBank=new WorldPoint(8,1,0);Map<WorldPoint,WorldPoint> arrived=new HashMap<>();arrived.put(atBank,null);
  var ready=RiverApproach.choose(atBank,goal,List.of(near,far),new FogRoutePlanner.Result(Collections.emptyList(),"blocked",1,arrived));
  OfflineSmokeTest.check(ready!=null&&ready.path.isEmpty()&&ready.far.equals(far),"Only request crossing after reaching the departure bank");
  WorldPoint diagonal=new WorldPoint(11912,268,0),departure=new WorldPoint(11913,267,0),opposite=new WorldPoint(11919,269,0);
  Map<WorldPoint,WorldPoint> diagonalBank=new HashMap<>();diagonalBank.put(diagonal,null);
  var diagonalReady=RiverApproach.choose(diagonal,new WorldPoint(11920,285,0),List.of(departure,opposite),
   new FogRoutePlanner.Result(Collections.emptyList(),"blocked",1,diagonalBank));
  OfflineSmokeTest.check(diagonalReady!=null&&diagonalReady.path.isEmpty(),"Recorded diagonal near-bank stop exposes rope/crossing instead of demanding another minimap step");
  diagonalBank.put(new WorldPoint(11918,268,0),diagonal);
  OfflineSmokeTest.check(RiverApproach.choose(diagonal,new WorldPoint(11920,285,0),List.of(departure,opposite),
   new FogRoutePlanner.Result(Collections.emptyList(),"blocked",2,diagonalBank))==null,"Diagonal far-bank reachability still prevents inventing a crossing");
 }
}
