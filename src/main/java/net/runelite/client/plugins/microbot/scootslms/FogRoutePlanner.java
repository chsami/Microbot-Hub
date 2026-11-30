package net.runelite.client.plugins.microbot.scootslms;
import java.util.*;
import java.util.function.BiPredicate;
import net.runelite.api.coords.WorldPoint;

/** Loaded-scene route search to the marker or its three-tile arrival area. */
public final class FogRoutePlanner {
 public static WorldPoint destination(WorldPoint origin,WorldPoint raw,Collection<WorldPoint> mapped){
  // Client hint coordinates can already belong to the active instance. Never
  // replace a plausible current-world position with another instance chunk.
  if(raw!=null&&raw.getPlane()==origin.getPlane()&&origin.distanceTo(raw)<=128)return raw;
  WorldPoint nearest=null;int distance=129;
  for(WorldPoint point:mapped)if(point.getPlane()==origin.getPlane()&&origin.distanceTo(point)<distance){
   nearest=point;distance=origin.distanceTo(point);
  }
  return nearest;
 }
 public static boolean loadedTile(net.runelite.api.Tile[][] tiles,int[][] chunks,int x,int y){
  if(tiles==null||chunks==null||x<0||y<0||x>=tiles.length||tiles[x]==null||y>=tiles[x].length||tiles[x][y]==null)return false;
  int cx=x/8,cy=y/8;
  return cx<chunks.length&&chunks[cx]!=null&&cy<chunks[cx].length&&chunks[cx][cy]!=-1;
 }
 public static final class Result {
  public final List<WorldPoint> path; public final String status;public final int reachableTiles;
  Result(List<WorldPoint> path,String status){this(path,status,0);}
  final Map<WorldPoint,WorldPoint> previous;
  Result(List<WorldPoint> path,String status,int reachableTiles){this(path,status,reachableTiles,Collections.emptyMap());}
  Result(List<WorldPoint> path,String status,int reachableTiles,Map<WorldPoint,WorldPoint> previous){
   this.path=path;this.status=status;this.reachableTiles=reachableTiles;this.previous=previous;
  }
 }
 public static Result plan(WorldPoint origin,WorldPoint goal,int minX,int maxX,int minY,int maxY,
                           BiPredicate<WorldPoint,WorldPoint> canMove){
  return plan(origin,goal,minX,maxX,minY,maxY,3,canMove);
 }
 static Result plan(WorldPoint origin,WorldPoint goal,int minX,int maxX,int minY,int maxY,
                    int arrivalRadius,BiPredicate<WorldPoint,WorldPoint> canMove){
  if(origin.getPlane()!=goal.getPlane())return new Result(Collections.emptyList(),"blocked");
  boolean inside=goal.getX()>=minX&&goal.getX()<=maxX&&goal.getY()>=minY&&goal.getY()<=maxY;
  ArrayDeque<WorldPoint> queue=new ArrayDeque<>();Map<WorldPoint,WorldPoint> previous=new HashMap<>();
  queue.add(origin);previous.put(origin,null);WorldPoint end=null,frontier=null,arrival=null;long frontierScore=Long.MAX_VALUE;
  int arrivalDistance=Math.max(0,Math.min(3,arrivalRadius))+1,bestDistance=origin.distanceTo(goal);WorldPoint best=origin;
  long initialX=(long)origin.getX()-goal.getX(),initialY=(long)origin.getY()-goal.getY();
  long initialScore=initialX*initialX+initialY*initialY,bestScore=initialScore;
  while(!queue.isEmpty()&&previous.size()<=11000){
   WorldPoint at=queue.removeFirst();
   if(at.equals(goal)){end=at;break;}
   int distance=at.distanceTo(goal);
   long px=(long)at.getX()-goal.getX(),py=(long)at.getY()-goal.getY(),partialScore=px*px+py*py;
   if(distance<bestDistance||(best!=null&&distance==bestDistance&&partialScore<bestScore)){
    bestDistance=distance;bestScore=partialScore;best=at;
   }
   if(inside&&distance<arrivalDistance){arrival=at;arrivalDistance=distance;}
   if(!inside&&(at.getX()==minX||at.getX()==maxX||at.getY()==minY||at.getY()==maxY)){
    long gx=(long)at.getX()-goal.getX(),gy=(long)at.getY()-goal.getY(),score=gx*gx+gy*gy;
    if(score<frontierScore){frontierScore=score;frontier=at;}
   }
   List<int[]> directions=new ArrayList<>();
   for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)if(dx!=0||dy!=0)directions.add(new int[]{dx,dy});
   // Preserve shortest-path BFS, but break equal-length ties toward the goal.
   directions.sort(Comparator.comparingLong(d->{long x=(long)at.getX()+d[0]-goal.getX(),y=(long)at.getY()+d[1]-goal.getY();return x*x+y*y;}));
   for(int[] direction:directions){
    int dx=direction[0],dy=direction[1];
    WorldPoint next=new WorldPoint(at.getX()+dx,at.getY()+dy,at.getPlane());
    if(next.getX()<minX||next.getX()>maxX||next.getY()<minY||next.getY()>maxY||previous.containsKey(next))continue;
    if(!canMove.test(at,next))continue;
    previous.put(next,at);queue.addLast(next);
   }
  }
  String status="complete";
  if(end==null){
   if(inside&&arrival!=null){end=arrival;status="arrival area";}
   else if(!inside&&frontier!=null){end=frontier;status="frontier";}
   else if(best!=null&&(origin.distanceTo(goal)-bestDistance>=4
           || Math.sqrt(initialScore)-Math.sqrt(bestScore)>=4)){
    end=best;status="partial reachable";
   }
   else return new Result(Collections.emptyList(),"blocked",previous.size(),previous);
  }
  ArrayList<WorldPoint> path=new ArrayList<>();
  for(WorldPoint at=end;at!=null&&!at.equals(origin);at=previous.get(at))path.add(at);
  Collections.reverse(path);return new Result(path,status,previous.size(),previous);
 }
}
