package net.runelite.client.plugins.microbot.droscriptmaker.io;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Complete parsed session containing discrete events, lightweight tick timeline, and item/XP catalogs.
 */
public class ParsedRecording
{
    public Path sourcePath;
    public String sessionName = "";
    public String recorderVersion = "";
    public boolean compressed = false;
    public boolean truncatedStream = false;
    public boolean hasSessionStart = false;
    public boolean hasSessionStop = false;
    public long durationMs = 0;
    public long droppedLines = 0;
    public long essentialRecordsLost = 0;

    public final List<RecordedEvent> events = new ArrayList<>();
    public final TreeMap<Integer, RecordedTickState> ticks = new TreeMap<>();
    public final Map<Integer, String> itemNameCatalog = new LinkedHashMap<>();
    public final Map<String, Integer> skillXpGain = new LinkedHashMap<>();
    public final List<Integer> mistakeTicks = new ArrayList<>();
    public final List<RecordedEvent> anchorAnnotations = new ArrayList<>();

    public int instanceTickCount = 0;
    public int prayerTransitionCount = 0;
    public int inventoryEventCount = 0;
    public int menuClickCount = 0;
    public int mouseExitCount = 0;
    public String detectedQuestName = "";
    public boolean sawQuestComplete = false;
    public final List<Integer> cameraPitches = new ArrayList<>();
    public final List<Integer> cameraScales = new ArrayList<>();
    public final java.util.Set<Integer> startingEquipmentIds = new java.util.LinkedHashSet<>();
    public final java.util.Set<Integer> startingInventoryIds = new java.util.LinkedHashSet<>();

    public RecordedTickState tickAtOrBefore(int tick)
    {
        Map.Entry<Integer, RecordedTickState> entry = ticks.floorEntry(tick);
        return entry == null ? null : entry.getValue();
    }

    public RecordedTickState tickAtOrAfter(int tick)
    {
        Map.Entry<Integer, RecordedTickState> entry = ticks.ceilingEntry(tick);
        return entry == null ? null : entry.getValue();
    }

    public List<RecordedTickState> ticksInRange(int fromTickInclusive, int toTickInclusive)
    {
        if (ticks.isEmpty() || toTickInclusive < fromTickInclusive)
        {
            return List.of();
        }
        return new ArrayList<>(ticks.subMap(fromTickInclusive, true, toTickInclusive, true).values());
    }

    /**
     * Computes net inventory quantity deltas per item ID between two ticks,
     * falling back to item_container_changed events if tick snapshots are sparse.
     */
    public Map<Integer, Integer> inventoryDelta(int startTick, int endTick)
    {
        Map<Integer, Integer> before = inventoryAtOrBefore(startTick);
        Map<Integer, Integer> after = inventoryAtOrBefore(endTick);
        Map<Integer, Integer> delta = new LinkedHashMap<>();
        for (Map.Entry<Integer, Integer> e : after.entrySet())
        {
            int diff = e.getValue() - before.getOrDefault(e.getKey(), 0);
            if (diff != 0)
            {
                delta.put(e.getKey(), diff);
            }
        }
        for (Map.Entry<Integer, Integer> e : before.entrySet())
        {
            if (!after.containsKey(e.getKey()) && e.getValue() != 0)
            {
                delta.put(e.getKey(), -e.getValue());
            }
        }
        return delta;
    }

    public Map<Integer, Integer> inventoryAtOrBefore(int tick)
    {
        RecordedTickState state = tickAtOrBefore(tick);
        if (state != null && (!state.inventoryById.isEmpty() || state.occupiedInventorySlots == 0))
        {
            return state.inventoryById;
        }
        Map<Integer, Integer> latest = new LinkedHashMap<>();
        for (RecordedEvent event : events)
        {
            if (event.tick > tick)
            {
                break;
            }
            if ("item_container_changed".equals(event.type) && "inventory".equals(event.container))
            {
                latest = event.itemQuantities;
            }
        }
        return latest;
    }

    public Map<Integer, Integer> equipmentDelta(int startTick, int endTick)
    {
        RecordedTickState before = tickAtOrBefore(startTick);
        RecordedTickState after = tickAtOrBefore(endTick);
        Map<Integer, Integer> delta = new LinkedHashMap<>();
        if (before == null || after == null) return delta;
        for (Map.Entry<Integer, Integer> e : after.equipmentById.entrySet())
        {
            int diff = e.getValue() - before.equipmentById.getOrDefault(e.getKey(), 0);
            if (diff != 0) delta.put(e.getKey(), diff);
        }
        return delta;
    }

    public String resolveItemName(int itemId, String fallback)
    {
        if (itemId > 0)
        {
            String known = itemNameCatalog.get(itemId);
            if (known != null && !known.isEmpty())
            {
                return known;
            }
        }
        return fallback == null ? "" : fallback;
    }
}
