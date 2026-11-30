package net.runelite.client.plugins.microbot.scootslms;
import net.runelite.api.coords.WorldPoint;
import java.util.*;
final class LoSCoverSearchRegression {
 static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
 static void run(){
  WorldPoint origin=new WorldPoint(100,100,0),enemy=new WorldPoint(110,100,0),cover=new WorldPoint(103,100,0);
  java.util.function.Predicate<WorldPoint> loaded=p->p.getX()>=99&&p.getX()<=104&&p.getY()>=99&&p.getY()<=101;
  java.util.function.BiPredicate<WorldPoint,WorldPoint> step=(a,b)->a.distanceTo(b)==1;
  List<LoSCoverSearch.Pair> pairs=LoSCoverSearch.find(origin,enemy,loaded,step,p->!p.equals(cover),p->p.equals(cover));
  check(!pairs.isEmpty(),"Discover cover beyond the current adjacent ring");
  check(pairs.stream().anyMatch(p->p.approach.size()==2)&&pairs.stream().allMatch(p->p.approach.size()<=8),"Search retains short routes within eight steps");
  for(LoSCoverSearch.Pair pair:pairs){
   check(pair.approach.get(pair.approach.size()-1).equals(pair.attack),"Route terminates on exposed attack tile");
   check(pair.cover.equals(cover)&&pair.attack.distanceTo(cover)==1,"Cover adjacent to exposed launch tile");
  }
  check(LoSCoverSearch.find(origin,enemy,loaded,(a,b)->!a.equals(cover),p->!p.equals(cover),p->p.equals(cover)).isEmpty(),"One-way cover step is rejected");
  WorldPoint farCover=new WorldPoint(108,100,0);
  List<LoSCoverSearch.Pair> far=LoSCoverSearch.find(origin,new WorldPoint(115,100,0),p->p.getX()>=99&&p.getX()<=109&&p.getY()==100,step,p->!p.equals(farCover),p->p.equals(farCover));
  check(far.stream().anyMatch(p->p.cover.equals(farCover)&&p.approach.size()==7),"Eight-tile cover is discovered through seven-step approach");
  WorldPoint beyond=new WorldPoint(109,100,0);
  check(LoSCoverSearch.find(origin,new WorldPoint(115,100,0),p->p.getX()>=99&&p.getX()<=110&&p.getY()==100,step,p->!p.equals(beyond),p->p.equals(beyond)).isEmpty(),"Cover beyond eight-tile search radius excluded");
  check(LoSCoverPolicy.approachAllowed(5,12,6,true,true),"Six running tiles fit three travel ticks plus Magic preparation");
  check(!LoSCoverPolicy.approachAllowed(5,12,6,false,true),"Same walking route cannot fit that recovery");
  check(!LoSCoverPolicy.approachAllowed(4,12,8,true,false),"Eight running tiles still need an attack preparation margin");
  check(LoSCoverSearch.find(origin,enemy,p->false,step,p->true,p->true).isEmpty(),"Unloaded origin has no route");
  check(LoSCoverSearch.find(origin,enemy,loaded,step,p->true,p->false).isEmpty(),"No projectile cover means no movement plan");
  check(LoSCoverSearch.find(origin,new WorldPoint(110,100,1),loaded,step,p->true,p->true).isEmpty(),"Other plane cannot provide combat cover");
 }
}
