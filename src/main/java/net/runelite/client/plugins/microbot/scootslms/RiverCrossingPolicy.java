package net.runelite.client.plugins.microbot.scootslms;
import net.runelite.api.coords.WorldPoint;
final class RiverCrossingPolicy {
 static boolean ropeItem(int id,String name){return id==net.runelite.api.gameval.ItemID.BR_ROPE||"Rope".equalsIgnoreCase(name);}
 static boolean reachableRope(WorldPoint origin,WorldPoint rope,java.util.function.BiPredicate<WorldPoint,WorldPoint> canMove){
  if(origin.getPlane()!=rope.getPlane()||origin.distanceTo(rope)>12)return false;
  FogRoutePlanner.Result route=FogRoutePlanner.plan(origin,rope,origin.getX()-12,origin.getX()+12,
      origin.getY()-12,origin.getY()+12,canMove);
  if("complete".equals(route.status)&&route.path.size()<=12)return true;
  // A pickup can be reached from a cardinal neighbour when scenery occupies its tile.
  // Check the shared edge as well, so adjacency across the river/wall is not enough.
  for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
   WorldPoint next=new WorldPoint(rope.getX()+d[0],rope.getY()+d[1],rope.getPlane());
   if(!canMove.test(next,rope))continue;
   FogRoutePlanner.Result near=FogRoutePlanner.plan(origin,next,origin.getX()-12,origin.getX()+12,origin.getY()-12,origin.getY()+12,canMove);
   if("complete".equals(near.status)&&near.path.size()<=11)return true;
  }
  return false;
 }
 static boolean shortcut(String status,int walkingSteps,WorldPoint origin,WorldPoint rock,WorldPoint goal){
  if(!helps(origin,rock,goal))return false;
  // The exported committed segment is short, but its full walking route was proven.
  // Do not mistake that bounded prefix for a blocked route and abandon a bridge.
  if("committed route".equals(status))return false;
  if(!"complete".equals(status))return true;
  int estimate=origin.distanceTo(rock)+rock.distanceTo(goal)+4;
  return walkingSteps>estimate+3;
 }
 static boolean helps(WorldPoint origin,WorldPoint rock,WorldPoint goal){
  if(origin.getPlane()!=rock.getPlane()||origin.getPlane()!=goal.getPlane())return false;
  int distance=origin.distanceTo(rock);if(distance<4||distance>18)return false;
  long ax=(long)origin.getX()-goal.getX(),ay=(long)origin.getY()-goal.getY();
  long bx=(long)rock.getX()-goal.getX(),by=(long)rock.getY()-goal.getY();
  return ax*ax+ay*ay-bx*bx-by*by>=9;
 }
}
