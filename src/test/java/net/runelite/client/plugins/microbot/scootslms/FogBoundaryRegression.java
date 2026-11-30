package net.runelite.client.plugins.microbot.scootslms;
import java.util.*;
import net.runelite.api.Tile;
import net.runelite.api.coords.WorldPoint;
final class FogBoundaryRegression {
 static void run(){
  Tile[][] tiles=new Tile[24][24];int[][] chunks=new int[3][3];
  for(int[] column:chunks)Arrays.fill(column,-1);chunks[1][1]=0;
  Tile ground=(Tile)java.lang.reflect.Proxy.newProxyInstance(Tile.class.getClassLoader(),new Class[]{Tile.class},(p,m,a)->null);
  for(int x=8;x<16;x++)for(int y=8;y<16;y++)tiles[x][y]=ground;
  OfflineSmokeTest.check(FogRoutePlanner.loadedTile(tiles,chunks,10,10),"Loaded instance ground is navigable");
  tiles[16][10]=ground;
  OfflineSmokeTest.check(!FogRoutePlanner.loadedTile(tiles,chunks,16,10),"A tile in an unallocated instance chunk is rejected");
  tiles[10][10]=null;
  OfflineSmokeTest.check(!FogRoutePlanner.loadedTile(tiles,chunks,10,10),"Missing scene terrain is rejected");tiles[10][10]=ground;
  WorldPoint origin=new WorldPoint(10,10,0),outside=new WorldPoint(21,10,0);
  FogRoutePlanner.Result blocked=FogRoutePlanner.plan(origin,outside,1,22,1,22,(a,b)->FogRoutePlanner.loadedTile(tiles,chunks,b.getX(),b.getY()));
  OfflineSmokeTest.check(blocked.status.equals("partial reachable")&&!blocked.path.isEmpty(),"Unreachable exact goal can use a safe partial route");
  for(WorldPoint step:blocked.path)OfflineSmokeTest.check(FogRoutePlanner.loadedTile(tiles,chunks,step.getX(),step.getY()),"Partial route never enters empty chunks");
  WorldPoint edge=blocked.path.get(blocked.path.size()-1);
  FogRoutePlanner.Result stopped=FogRoutePlanner.plan(edge,outside,1,22,1,22,(a,b)->FogRoutePlanner.loadedTile(tiles,chunks,b.getX(),b.getY()));
  OfflineSmokeTest.check(stopped.path.isEmpty()&&stopped.status.equals("blocked"),"Do not repeatedly click the dead-end frontier");
  FogRoutePlanner.Result direct=FogRoutePlanner.plan(new WorldPoint(50,80,0),new WorldPoint(60,30,0),1,100,1,100,(a,b)->true);
  OfflineSmokeTest.check(!direct.path.isEmpty()&&direct.path.get(0).getX()>=50&&direct.path.get(0).getY()<80,"Equal-length routes should head toward goal rather than west by default");
  OfflineSmokeTest.check(direct.path.size()==50,"Goal-directed tie break preserves shortest path length");
  WorldPoint room=new WorldPoint(10,10,0),marker=new WorldPoint(24,10,0);
  FogRoutePlanner.Result exit=FogRoutePlanner.plan(room,marker,1,30,1,30,(a,b)->{
   int x=b.getX(),y=b.getY();
   if(Math.abs(a.getX()-x)+Math.abs(a.getY()-y)!=1||x>=19)return false;
   boolean wall=((x==8||x==12)&&y>=8&&y<=12)||((y==8||y==12)&&x>=8&&x<=12);
   return !wall||(x==8&&y==10);
  });
  OfflineSmokeTest.check(exit.status.equals("partial reachable")&&exit.path.contains(new WorldPoint(8,10,0)),"Partial route exits through doorway even when first steps go away from marker");
  OfflineSmokeTest.check(exit.path.get(exit.path.size()-1).getX()==18,"Partial route makes real progress through reachable terrain");
  FogPartialTarget commitment=new FogPartialTarget();WorldPoint finalGoal=new WorldPoint(13096,13807,0),partialEnd=new WorldPoint(13079,13807,0);
  commitment.commit(finalGoal,new FogRoutePlanner.Result(Arrays.asList(partialEnd),"partial reachable"));
  OfflineSmokeTest.check(commitment.select(new WorldPoint(13071,13791,0),finalGoal).equals(partialEnd),"Hold partial endpoint across intermediate hops rather than reverse toward a newly chosen frontier");
  commitment.commit(finalGoal,new FogRoutePlanner.Result(Arrays.asList(new WorldPoint(13075,13797,0)),"partial reachable"));
  OfflineSmokeTest.check(commitment.select(new WorldPoint(13071,13791,0),finalGoal).equals(partialEnd),"New candidate cannot replace committed detour mid-route");
  OfflineSmokeTest.check(commitment.select(partialEnd,finalGoal).equals(finalGoal),"Reaching partial endpoint releases it for replanning");
  WorldPoint diagonalStart=new WorldPoint(100,100,0),diagonalGoal=new WorldPoint(127,126,0);
  java.util.function.BiPredicate<WorldPoint,WorldPoint> northCorridor=(from,to)->to.getX()==100&&to.getY()>=100&&to.getY()<=123;
  FogRoutePlanner.Result northProgress=FogRoutePlanner.plan(diagonalStart,diagonalGoal,1,200,1,200,northCorridor);
  OfflineSmokeTest.check(northProgress.status.equals("partial reachable"),"Northward progress toward diagonal hint remains valid even when grid distance is unchanged");
  WorldPoint northEnd=northProgress.path.get(northProgress.path.size()-1);
  OfflineSmokeTest.check(northEnd.equals(new WorldPoint(100,123,0)),"Partial route advances along reachable corridor");
  for(WorldPoint step:northProgress.path)OfflineSmokeTest.check(northCorridor.test(diagonalStart,step),"Diagonal progress never bypasses collision predicate");
  FogRoutePlanner.Result noMore=FogRoutePlanner.plan(northEnd,diagonalGoal,1,200,1,200,northCorridor);
  OfflineSmokeTest.check(noMore.status.equals("blocked")&&noMore.path.isEmpty(),"No repeated movement into a true dead end after partial progress");
 }
}
