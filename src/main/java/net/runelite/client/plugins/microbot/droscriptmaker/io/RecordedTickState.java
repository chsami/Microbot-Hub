package net.runelite.client.plugins.microbot.droscriptmaker.io;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lightweight per-tick player and inventory snapshot extracted from session.jsonl(.gz).
 * Deliberately drops mouse vectors, NPC matrices, and collision RLE to stay memory-light.
 */
public class RecordedTickState
{
    public int tick = -1;
    public long sessionMs = 0;
    public int worldX = -1;
    public int worldY = -1;
    public int worldPlane = 0;
    public int animation = -1;
    public int hp = -1;
    public int hpBase = -1;
    public int prayer = -1;
    public int prayerBase = -1;
    public double runEnergyPct = -1;
    public boolean interactingWithNpc = false;
    public String interactingNpcName = "";
    public boolean bankOpen = false;
    public boolean instance = false;
    public int occupiedInventorySlots = 0;
    public Map<Integer, Integer> inventoryById = new LinkedHashMap<>();
    public Map<Integer, String> itemNamesById = new LinkedHashMap<>();
    public Map<Integer, Integer> equipmentById = new LinkedHashMap<>();
    public Map<Integer, String> equipmentNamesById = new LinkedHashMap<>();

    public int countItem(int itemId)
    {
        return inventoryById.getOrDefault(itemId, 0);
    }

    public int countItemByName(String name)
    {
        if (name == null || name.isEmpty())
        {
            return 0;
        }
        int total = 0;
        for (Map.Entry<Integer, Integer> entry : inventoryById.entrySet())
        {
            String itemName = itemNamesById.get(entry.getKey());
            if (itemName != null && itemName.equalsIgnoreCase(name))
            {
                total += entry.getValue();
            }
        }
        return total;
    }
}
