package net.runelite.client.plugins.microbot.scootslms;
/** Reserve post-kill resources without refusing an actual incoming fight. */
final class CratePriorityPolicy {
 static boolean reserve(int keys,boolean awaitingKey,boolean incoming,boolean currentFight){
  return (keys>0||awaitingKey)&&!incoming&&!currentFight;
 }
}
