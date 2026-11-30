package net.runelite.client.plugins.microbot.scootslms;
import net.runelite.api.coords.WorldPoint;
/** Keep a partial-route endpoint fixed while intermediate scene hops update. */
final class FogPartialTarget {
 private WorldPoint goal,endpoint;
 void reset(){goal=null;endpoint=null;}
 WorldPoint select(WorldPoint origin,WorldPoint observed){
  if(observed==null){reset();return null;}
  if(endpoint!=null&&(!observed.equals(goal)||origin.getPlane()!=endpoint.getPlane()||origin.distanceTo(endpoint)<=3||origin.distanceTo(endpoint)>128))reset();
  return endpoint==null?observed:endpoint;
 }
 void commit(WorldPoint observed,FogRoutePlanner.Result plan){
  if(endpoint==null&&"partial reachable".equals(plan.status)&&!plan.path.isEmpty()){
   goal=observed;endpoint=plan.path.get(plan.path.size()-1);
  }
 }
}
