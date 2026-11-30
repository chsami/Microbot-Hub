package net.runelite.client.plugins.microbot.scootslms;
import java.util.*;
import java.util.function.BiPredicate;
import net.runelite.api.coords.WorldPoint;
/** Current-match observed collision graph. No guessed terrain or transport edges. */
final class FogSceneMemory {
 private final Map<WorldPoint,Set<WorldPoint>> edges=new HashMap<>();
 static final int LIMIT=32768;
 void reset(){edges.clear();}
 int size(){return edges.size();}
 void observe(WorldPoint from,WorldPoint to,boolean allowed){
  if(from.getPlane()!=to.getPlane()||from.distanceTo(to)!=1)return;
  if(!allowed){Set<WorldPoint> list=edges.get(from);if(list!=null)list.remove(to);return;}
  if(!edges.containsKey(from)&&edges.size()>=LIMIT)return;
  edges.computeIfAbsent(from,k->new HashSet<>()).add(to);
 }
 List<WorldPoint> route(WorldPoint origin,WorldPoint goal){
  if(origin.getPlane()!=goal.getPlane())return Collections.emptyList();
  Map<WorldPoint,WorldPoint> previous=new HashMap<>();ArrayDeque<WorldPoint> queue=new ArrayDeque<>();
  previous.put(origin,null);queue.add(origin);
  while(!queue.isEmpty()&&previous.size()<=LIMIT){
   WorldPoint at=queue.removeFirst();
   if(at.equals(goal)){
    List<WorldPoint> path=new ArrayList<>();for(WorldPoint p=at;!p.equals(origin);p=previous.get(p))path.add(p);
    Collections.reverse(path);return path;
   }
   List<WorldPoint> next=new ArrayList<>(edges.getOrDefault(at,Collections.emptySet()));
   next.sort(Comparator.comparingInt((WorldPoint p)->p.distanceTo(goal)).thenComparingInt(WorldPoint::getX).thenComparingInt(WorldPoint::getY));
   for(WorldPoint p:next)if(!previous.containsKey(p)){previous.put(p,at);queue.addLast(p);}
  }
  return Collections.emptyList();
 }
 List<WorldPoint> livePrefix(WorldPoint origin,List<WorldPoint> route,BiPredicate<WorldPoint,WorldPoint> live){
  List<WorldPoint> prefix=new ArrayList<>();WorldPoint previous=origin;
  for(WorldPoint point:route){
   if(prefix.size()>=8)break;
   if(!live.test(previous,point))break;
   prefix.add(point);previous=point;
  }
  return prefix;
 }
}
