package net.runelite.client.plugins.microbot.scootslms;
import java.util.*;
import java.util.function.BiPredicate;
import net.runelite.api.coords.WorldPoint;
/** Preserve a proven detour when a scene replan offers only a nearer dead end. */
final class FogCommittedRoute {
 private WorldPoint goal;
 private List<WorldPoint> route=Collections.emptyList();
 void reset(){goal=null;route=Collections.emptyList();}
 FogRoutePlanner.Result select(WorldPoint origin,WorldPoint destination,FogRoutePlanner.Result candidate,BiPredicate<WorldPoint,WorldPoint> live){
  if(!destination.equals(goal)||origin.distanceTo(destination)<=3)reset();
  boolean complete=("complete".equals(candidate.status)||"arrival area".equals(candidate.status))
      &&!candidate.path.isEmpty()&&candidate.path.get(candidate.path.size()-1).distanceTo(destination)<=3;
  if(complete){
   goal=destination;route=new ArrayList<>();route.add(origin);route.addAll(candidate.path);
   return candidate;
  }
  int index=route.indexOf(origin);
  if(index<0){reset();return candidate;}
  List<WorldPoint> prefix=new ArrayList<>();WorldPoint previous=origin;
  for(int i=index+1;i<route.size()&&prefix.size()<8;i++){
   WorldPoint next=route.get(i);
   if(previous.getPlane()!=next.getPlane()||previous.distanceTo(next)!=1||!live.test(previous,next)){
    reset();return candidate;
   }
   prefix.add(next);previous=next;
  }
  if(prefix.isEmpty()){reset();return candidate;}
  return new FogRoutePlanner.Result(prefix,"committed route",candidate.reachableTiles);
 }
}
