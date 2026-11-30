package net.runelite.client.plugins.microbot.scootslms;
/** One-tile cover movement only; never rewrite a weapon cooldown. */
final class LoSCoverPolicy {
 static int travelTicks(int steps,boolean running){return (steps+(running?1:0))/(running?2:1);}
 static boolean approachAllowed(int recovery,int freeze,int steps,boolean running,boolean magic){
  return steps>0&&steps<=LoSCoverSearch.SEARCH_RADIUS&&timingAllowed("approach",recovery,freeze)
      &&recovery>=travelTicks(steps,running)+(magic?2:1);
 }
 static boolean timingAllowed(String kind,int recovery,int enemyFreeze){
  if("approach".equals(kind))return recovery>=3&&enemyFreeze>=Math.max(8,recovery+3);
  if("hide".equals(kind))return recovery>=4&&enemyFreeze>=Math.max(8,recovery+3);
  if("expose".equals(kind))return recovery<=3&&enemyFreeze>=3;
  return false;
 }
}
