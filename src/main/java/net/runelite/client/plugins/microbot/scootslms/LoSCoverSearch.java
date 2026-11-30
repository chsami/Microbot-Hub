package net.runelite.client.plugins.microbot.scootslms;

import java.util.*;
import java.util.function.*;
import net.runelite.api.coords.WorldPoint;

/** Short local cover routes; every edge must be walkable in both directions. */
final class LoSCoverSearch {
 static final int SEARCH_RADIUS=8;
 static final int MAX_PAIRS=64;
 static final class Pair {
  final WorldPoint attack,cover;final List<WorldPoint> approach;
  Pair(WorldPoint attack,WorldPoint cover,List<WorldPoint> approach){this.attack=attack;this.cover=cover;this.approach=approach;}
 }
 static List<Pair> find(WorldPoint origin,WorldPoint enemy,Predicate<WorldPoint> loaded,
                       BiPredicate<WorldPoint,WorldPoint> step,Predicate<WorldPoint> exposed,Predicate<WorldPoint> covered){
  List<Pair> pairs=new ArrayList<>();
  if(origin.getPlane()!=enemy.getPlane()||origin.equals(enemy)||!loaded.test(origin))return pairs;
  Map<WorldPoint,List<WorldPoint>> paths=new LinkedHashMap<>();ArrayDeque<WorldPoint> queue=new ArrayDeque<>();
  paths.put(origin,Collections.emptyList());queue.add(origin);
  while(!queue.isEmpty()){
   WorldPoint at=queue.remove();List<WorldPoint> path=paths.get(at);
   if(exposed.test(at))for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
    if(dx==0&&dy==0)continue;
    WorldPoint next=new WorldPoint(at.getX()+dx,at.getY()+dy,at.getPlane());
    if(origin.distanceTo(next)<=SEARCH_RADIUS&&!next.equals(enemy)&&loaded.test(next)&&step.test(at,next)&&step.test(next,at)&&covered.test(next))pairs.add(new Pair(at,next,path));
    if(pairs.size()>=MAX_PAIRS)return pairs;
   }
   if(path.size()>=SEARCH_RADIUS)continue;
   for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
    if(dx==0&&dy==0)continue;
    WorldPoint next=new WorldPoint(at.getX()+dx,at.getY()+dy,at.getPlane());
    if(paths.containsKey(next)||next.equals(enemy)||!loaded.test(next)||!step.test(at,next)||!step.test(next,at))continue;
    List<WorldPoint> route=new ArrayList<>(path);route.add(next);paths.put(next,route);queue.add(next);
   }
  }
  return pairs;
 }
}
