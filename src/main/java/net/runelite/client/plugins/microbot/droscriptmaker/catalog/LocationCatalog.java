package net.runelite.client.plugins.microbot.droscriptmaker.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;

/**
 * Curated everyday OSRS locations + all Microbot BankLocations for one-click selection.
 */
public final class LocationCatalog
{
    public static final class LocationPreset
    {
        public final String id;
        public final String name;
        public final String category;
        public final int x;
        public final int y;
        public final int plane;
        public final String bankEnumName; // non-empty if this is a BankLocation

        public LocationPreset(String id, String name, String category, int x, int y, int plane, String bankEnumName)
        {
            this.id = id;
            this.name = name;
            this.category = category;
            this.x = x;
            this.y = y;
            this.plane = plane;
            this.bankEnumName = bankEnumName == null ? "" : bankEnumName;
        }

        public WorldPoint toWorldPoint()
        {
            return new WorldPoint(x, y, plane);
        }

        @Override
        public String toString()
        {
            return "[" + category + "] " + name;
        }
    }

    private static final List<LocationPreset> ALL_LOCATIONS = buildCatalog();

    private LocationCatalog()
    {
    }

    public static List<LocationPreset> allLocations()
    {
        return ALL_LOCATIONS;
    }

    public static List<String> allBankChoices()
    {
        List<String> banks = new ArrayList<>();
        banks.add("NEAREST");
        List<String> names = new ArrayList<>();
        for (BankLocation b : BankLocation.values())
        {
            names.add(b.name());
        }
        Collections.sort(names);
        banks.addAll(names);
        return banks;
    }

    public static String formatBankName(String enumName)
    {
        if (enumName == null || enumName.trim().isEmpty() || "NEAREST".equalsIgnoreCase(enumName))
        {
            return "Nearest Bank";
        }
        String[] parts = enumName.trim().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts)
        {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.toString();
    }

    /**
     * Finds the nearest Microbot BankLocation within maxDistance tiles of a recorded point, or "NEAREST".
     */
    public static String matchNearestBankLocation(int worldX, int worldY, int plane, int maxDistance)
    {
        if (worldX <= 0 || worldY <= 0)
        {
            return "NEAREST";
        }
        WorldPoint pt = new WorldPoint(worldX, worldY, plane);
        String best = "NEAREST";
        int bestDist = maxDistance + 1;
        for (BankLocation bank : BankLocation.values())
        {
            WorldPoint bp = bank.getWorldPoint();
            if (bp == null || bp.getPlane() != plane)
            {
                continue;
            }
            int d = bp.distanceTo(pt);
            if (d < bestDist)
            {
                bestDist = d;
                best = bank.name();
            }
        }
        return best;
    }

    private static List<LocationPreset> buildCatalog()
    {
        List<LocationPreset> list = new ArrayList<>();

        // Popular combat & money-making spots
        add(list, "green_dragons_west", "Green Dragons (West Wilderness)", "Combat", 2981, 3614, 0);
        add(list, "green_dragons_east", "Green Dragons (East Wilderness)", "Combat", 3340, 3672, 0);
        add(list, "sand_crabs", "Sand Crabs (Hosidius Beach)", "Combat", 1749, 3468, 0);
        add(list, "ammonite_crabs", "Ammonite Crabs (Fossil Island)", "Combat", 3720, 3876, 0);
        add(list, "hill_giants_edge", "Hill Giants (Edgeville Dungeon)", "Combat", 3117, 9852, 0);
        add(list, "chaos_druids_edge", "Chaos Druids (Edgeville Dungeon)", "Combat", 3113, 9929, 0);
        add(list, "blue_dragons_tav", "Blue Dragons (Taverley Dungeon)", "Combat", 2905, 9803, 0);
        add(list, "catacombs_center", "Catacombs of Kourend (Center)", "Combat", 1665, 10048, 0);
        add(list, "slayer_tower", "Slayer Tower (Entrance)", "Combat", 3428, 3538, 0);
        add(list, "vyrewatch_darkmeyer", "Vyrewatch Sentinels (Darkmeyer)", "Combat", 3604, 3366, 0);

        // Popular skilling & processing spots
        add(list, "wc_guild", "Woodcutting Guild", "Skilling", 1658, 3504, 0);
        add(list, "seers_yews", "Seers Village Yews", "Skilling", 2714, 3462, 0);
        add(list, "draynor_willows", "Draynor Village Willows", "Skilling", 3088, 3234, 0);
        add(list, "mining_guild", "Mining Guild", "Skilling", 3046, 9756, 0);
        add(list, "motherlode_mine", "Motherlode Mine", "Skilling", 3748, 5666, 0);
        add(list, "varrock_east_mine", "Varrock East Mine", "Skilling", 3285, 3365, 0);
        add(list, "al_kharid_mine", "Al Kharid Mine", "Skilling", 3298, 3294, 0);
        add(list, "barbarian_fishing", "Barbarian Village Fishing", "Skilling", 3104, 3432, 0);
        add(list, "catherby_fishing", "Catherby Fishing Beach", "Skilling", 2852, 3428, 0);
        add(list, "edgeville_furnace", "Edgeville Furnace", "Skilling", 3109, 3499, 0);
        add(list, "varrock_west_anvil", "Varrock West Anvils", "Skilling", 3188, 3425, 0);
        add(list, "hosidius_kitchen", "Hosidius Clay Oven (Range)", "Skilling", 1677, 3621, 0);
        add(list, "ardougne_market", "Ardougne Market (Knights / Stalls)", "Skilling", 2662, 3305, 0);
        add(list, "chaos_altar_wildy", "Chaos Temple Altar (Wilderness)", "Prayer", 2948, 3820, 0);
        add(list, "rimmington_portal", "Rimmington House Portal", "Prayer", 2954, 3224, 0);

        // All Microbot BankLocations
        List<BankLocation> banks = new ArrayList<>();
        Collections.addAll(banks, BankLocation.values());
        banks.sort(Comparator.comparing(Enum::name));
        for (BankLocation b : banks)
        {
            WorldPoint wp = b.getWorldPoint();
            if (wp != null)
            {
                list.add(new LocationPreset(
                        "bank_" + b.name().toLowerCase(Locale.ROOT),
                        formatBankName(b.name()),
                        "Bank",
                        wp.getX(), wp.getY(), wp.getPlane(),
                        b.name()));
            }
        }
        return Collections.unmodifiableList(list);
    }

    private static void add(List<LocationPreset> list, String id, String name, String category, int x, int y, int plane)
    {
        list.add(new LocationPreset(id, name, category, x, y, plane, ""));
    }
}
