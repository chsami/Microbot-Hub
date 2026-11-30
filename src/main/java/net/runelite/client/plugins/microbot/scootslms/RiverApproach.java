package net.runelite.client.plugins.microbot.scootslms;
import java.util.*;
import net.runelite.api.coords.WorldPoint;
/** Select a loaded crossing using existing collision-search evidence, never image pixels. */
final class RiverApproach {
 final WorldPoint near,far;final List<WorldPoint> path;
 RiverApproach(WorldPoint near,WorldPoint far,List<WorldPoint> path){this.near=near;this.far=far;this.path=path;}
 static List<WorldPoint> pathToBank(WorldPoint origin,WorldPoint rock,Map<WorldPoint,WorldPoint> previous){
  WorldPoint best=null;List<WorldPoint> path=null;
  for(int[] d:new int[][]{{0,0},{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}}){
   WorldPoint next=new WorldPoint(rock.getX()+d[0],rock.getY()+d[1],rock.getPlane());
   if(!previous.containsKey(next))continue;
   List<WorldPoint> candidate=new ArrayList<>();WorldPoint at=next;int count=0;
   while(at!=null&&!at.equals(origin)&&count++<49){candidate.add(at);at=previous.get(at);}
   if(at==null||!at.equals(origin)||count>48)continue;
   Collections.reverse(candidate);
   if(path==null||candidate.size()<path.size()){best=next;path=candidate;}
  }
  return best==null?null:path;
 }
 static boolean bankAccessible(WorldPoint rock,Map<WorldPoint,WorldPoint> previous){
  for(int[] d:new int[][]{{0,0},{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}})
   if(previous.containsKey(new WorldPoint(rock.getX()+d[0],rock.getY()+d[1],rock.getPlane())))return true;
  return false;
 }
 static RiverApproach choose(WorldPoint origin,WorldPoint goal,List<WorldPoint> rocks,FogRoutePlanner.Result walking){
  if(origin.getPlane()!=goal.getPlane())return null;
  if(Set.of("complete","arrival area","committed route","remembered route").contains(walking.status)
      ||walking.previous.isEmpty())return null;
  Map<WorldPoint,List<WorldPoint>> reachable=new HashMap<>();
  for(WorldPoint rock:rocks)if(rock.getPlane()==origin.getPlane()){
   List<WorldPoint> path=pathToBank(origin,rock,walking.previous);if(path!=null)reachable.put(rock,path);
  }
  RiverApproach best=null;int score=Integer.MAX_VALUE;
  for(WorldPoint near:rocks)for(WorldPoint far:rocks){
   List<WorldPoint> path=reachable.get(near);
   int span=near.distanceTo(far);
   if(path==null||bankAccessible(far,walking.previous)||span<4||span>18||far.getPlane()!=origin.getPlane())continue;
   // The crossing must advance from its departure bank toward the goal; the
   // approach itself may be a necessary detour south away from the goal.
   long nx=(long)near.getX()-goal.getX(),ny=(long)near.getY()-goal.getY();
   long fx=(long)far.getX()-goal.getX(),fy=(long)far.getY()-goal.getY();
   if(nx*nx+ny*ny-fx*fx-fy*fy<9)continue;
   int cost=path.size()+span+far.distanceTo(goal);
   if(cost<score){score=cost;best=new RiverApproach(near,far,path);}
  }
  return best;
 }
}
