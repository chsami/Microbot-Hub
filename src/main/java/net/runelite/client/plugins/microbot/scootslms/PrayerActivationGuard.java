package net.runelite.client.plugins.microbot.scootslms;
/** Deduplicate same-prayer requests; allow immediate switches to another prayer. */
final class PrayerActivationGuard {
 private String last;private long submitted=-10000;
 boolean claim(String prayer,boolean active,long now){
  if(active)return false;
  if(prayer.equals(last)&&now-submitted<900)return false;
  last=prayer;submitted=now;return true;
 }
}
