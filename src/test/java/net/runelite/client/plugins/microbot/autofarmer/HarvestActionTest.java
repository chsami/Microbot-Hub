package net.runelite.client.plugins.microbot.autofarmer;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
class HarvestActionTest {
 private static String actionFor(String... actions) {
  Set<String> offered = new HashSet<>(Arrays.asList(actions));
  return HerbPatchState.harvestAction(offered::contains);
 }
 @Test void watermelonPatchUsesHarvest() {
  assertEquals("Harvest", actionFor("Harvest", "Inspect", "Guide"));
 }
 @Test void herbAndFlowerPatchesUsePick() {
  assertEquals("Pick", actionFor("Pick", "Inspect", "Guide"));
 }
 @Test void noHarvestActionReturnsNull() {
  assertNull(actionFor("Rake", "Inspect", "Guide"));
  assertNull(actionFor());
 }
 @Test void everyHarvestableClassificationHasAnAction() {
  for (String action : new String[]{"Pick", "Harvest"}) {
   String[] actions = {action, "Inspect", null, "Guide"};
   assertEquals("Harvestable", HerbPatchState.classify(actions, "Watermelon", 0));
   assertEquals(action, actionFor(action, "Inspect", "Guide"));
  }
 }
}
