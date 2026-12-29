package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exact mappings from [Dro] Recorder spell/prayer labels to Microbot Rs2Spells, Rs2CombatSpells,
 * and Rs2PrayerEnum names.
 */
public final class SpellAndPrayerCatalog
{
    private static final Map<String, String> SPELL_BY_LABEL = new HashMap<>();
    private static final Set<String> COMBAT_SPELL_ENUMS = new HashSet<>();
    private static final Map<String, String> PRAYER_BY_KEY = new HashMap<>();

    static
    {
        // Standard spellbook
        spell("high level alchemy", "HIGH_LEVEL_ALCHEMY");
        spell("low level alchemy", "LOW_LEVEL_ALCHEMY");
        spell("superheat item", "SUPERHEAT_ITEM");
        spell("bones to bananas", "BONES_TO_BANANAS");
        spell("bones to peaches", "BONES_TO_PEACHES");
        spell("telekinetic grab", "TELEKINETIC_GRAB");
        spell("varrock teleport", "VARROCK_TELEPORT");
        spell("lumbridge teleport", "LUMBRIDGE_TELEPORT");
        spell("lumbridge home teleport", "LUMBRIDGE_HOME_TELEPORT");
        spell("falador teleport", "FALADOR_TELEPORT");
        spell("teleport to house", "TELEPORT_TO_HOUSE");
        spell("camelot teleport", "CAMELOT_TELEPORT");
        spell("ardougne teleport", "ARDOUGNE_TELEPORT");
        spell("watchtower teleport", "WATCHTOWER_TELEPORT");
        spell("trollheim teleport", "TROLLHEIM_TELEPORT");
        spell("kourend castle teleport", "KOUREND_CASTLE_TELEPORT");
        spell("civitas illa fortis teleport", "CIVITAS_ILLA_FORTIS_TELEPORT");
        spell("lvl-1 enchant", "ENCHANT_SAPPHIRE_JEWELLERY");
        spell("lvl-2 enchant", "ENCHANT_EMERALD_JEWELLERY");
        spell("lvl-3 enchant", "ENCHANT_RUBY_JEWELLERY");
        spell("lvl-4 enchant", "ENCHANT_DIAMOND_JEWELLERY");
        spell("lvl-5 enchant", "ENCHANT_DRAGONSTONE_JEWELLERY");
        spell("lvl-6 enchant", "ENCHANT_ONYX_JEWELLERY");
        spell("lvl-7 enchant", "ENCHANT_ZENYTE_JEWELLERY");
        spell("charge water orb", "CHARGE_WATER_ORB");
        spell("charge earth orb", "CHARGE_EARTH_ORB");
        spell("charge fire orb", "CHARGE_FIRE_ORB");
        spell("charge air orb", "CHARGE_AIR_ORB");
        spell("confuse", "CONFUSE");
        spell("weaken", "WEAKEN");
        spell("curse", "CURSE");
        spell("bind", "BIND");
        spell("snare", "SNARE");
        spell("entangle", "ENTANGLE");
        spell("vulnerability", "VULNERABILITY");
        spell("enfeeble", "ENFEEBLE");
        spell("stun", "STUN");

        // Lunar spellbook
        spell("bake pie", "BAKE_PIE");
        spell("humidify", "HUMIDIFY");
        spell("superglass make", "SUPERGLASS_MAKE");
        spell("string jewellery", "STRING_JEWELLERY");
        spell("plank make", "PLANK_MAKE");
        spell("spin flax", "SPIN_FLAX");
        spell("tan leather", "TAN_LEATHER");
        spell("recharge dragonstone", "RECHARGE_DRAGONSTONE");
        spell("vengeance", "VENGEANCE");
        spell("cure me", "CURE_ME");
        spell("npc contact", "NPC_CONTACT");
        spell("moonclan teleport", "MOONCLAN_TELEPORT");
        spell("ourania teleport", "OURANIA_TELEPORT");
        spell("waterbirth teleport", "WATERBIRTH_TELEPORT");
        spell("barbarian teleport", "BARBARIAN_TELEPORT");
        spell("khazard teleport", "KHAZARD_TELEPORT");
        spell("fishing guild teleport", "FISHING_GUILD_TELEPORT");
        spell("catherby teleport", "CATHERBY_TELEPORT");

        // Ancient teleports
        spell("paddewwa teleport", "PADDEWWA_TELEPORT");
        spell("senntisten teleport", "SENNTISTEN_TELEPORT");
        spell("kharyrll teleport", "KHARYRLL_TELEPORT");
        spell("lassar teleport", "LASSAR_TELEPORT");
        spell("dareeyak teleport", "DAREEYAK_TELEPORT");
        spell("carrallanger teleport", "CARRALLANGER_TELEPORT");
        spell("annakarl teleport", "ANNAKARL_TELEPORT");
        spell("ghorrock teleport", "GHORROCK_TELEPORT");

        // Standard & Ancient combat spells (Rs2CombatSpells)
        combatSpell("wind strike", "WIND_STRIKE");
        combatSpell("water strike", "WATER_STRIKE");
        combatSpell("earth strike", "EARTH_STRIKE");
        combatSpell("fire strike", "FIRE_STRIKE");
        combatSpell("wind bolt", "WIND_BOLT");
        combatSpell("water bolt", "WATER_BOLT");
        combatSpell("earth bolt", "EARTH_BOLT");
        combatSpell("fire bolt", "FIRE_BOLT");
        combatSpell("wind blast", "WIND_BLAST");
        combatSpell("water blast", "WATER_BLAST");
        combatSpell("earth blast", "EARTH_BLAST");
        combatSpell("fire blast", "FIRE_BLAST");
        combatSpell("wind wave", "WIND_WAVE");
        combatSpell("water wave", "WATER_WAVE");
        combatSpell("earth wave", "EARTH_WAVE");
        combatSpell("fire wave", "FIRE_WAVE");
        combatSpell("wind surge", "WIND_SURGE");
        combatSpell("water surge", "WATER_SURGE");
        combatSpell("earth surge", "EARTH_SURGE");
        combatSpell("fire surge", "FIRE_SURGE");
        combatSpell("smoke rush", "SMOKE_RUSH");
        combatSpell("shadow rush", "SHADOW_RUSH");
        combatSpell("blood rush", "BLOOD_RUSH");
        combatSpell("ice rush", "ICE_RUSH");
        combatSpell("smoke burst", "SMOKE_BURST");
        combatSpell("shadow burst", "SHADOW_BURST");
        combatSpell("blood burst", "BLOOD_BURST");
        combatSpell("ice burst", "ICE_BURST");
        combatSpell("smoke blitz", "SMOKE_BLITZ");
        combatSpell("shadow blitz", "SHADOW_BLITZ");
        combatSpell("blood blitz", "BLOOD_BLITZ");
        combatSpell("ice blitz", "ICE_BLITZ");
        combatSpell("smoke barrage", "SMOKE_BARRAGE");
        combatSpell("shadow barrage", "SHADOW_BARRAGE");
        combatSpell("blood barrage", "BLOOD_BARRAGE");
        combatSpell("ice barrage", "ICE_BARRAGE");

        // RuneLite Prayer enum & display names -> Rs2PrayerEnum names
        prayer("THICK_SKIN", "THICK_SKIN", "Thick Skin");
        prayer("BURST_OF_STRENGTH", "BURST_STRENGTH", "Burst of Strength");
        prayer("CLARITY_OF_THOUGHT", "CLARITY_THOUGHT", "Clarity of Thought");
        prayer("SHARP_EYE", "SHARP_EYE", "Sharp Eye");
        prayer("MYSTIC_WILL", "MYSTIC_WILL", "Mystic Will");
        prayer("ROCK_SKIN", "ROCK_SKIN", "Rock Skin");
        prayer("SUPERHUMAN_STRENGTH", "SUPERHUMAN_STRENGTH", "Superhuman Strength");
        prayer("IMPROVED_REFLEXES", "IMPROVED_REFLEXES", "Improved Reflexes");
        prayer("RAPID_RESTORE", "RAPID_RESTORE", "Rapid Restore");
        prayer("RAPID_HEAL", "RAPID_HEAL", "Rapid Heal");
        prayer("PROTECT_ITEM", "PROTECT_ITEM", "Protect Item");
        prayer("HAWK_EYE", "HAWK_EYE", "Hawk Eye");
        prayer("MYSTIC_LORE", "MYSTIC_LORE", "Mystic Lore");
        prayer("STEEL_SKIN", "STEEL_SKIN", "Steel Skin");
        prayer("ULTIMATE_STRENGTH", "ULTIMATE_STRENGTH", "Ultimate Strength");
        prayer("INCREDIBLE_REFLEXES", "INCREDIBLE_REFLEXES", "Incredible Reflexes");
        prayer("PROTECT_FROM_MAGIC", "PROTECT_MAGIC", "Protect from Magic");
        prayer("PROTECT_FROM_MISSILES", "PROTECT_RANGE", "Protect from Missiles");
        prayer("PROTECT_FROM_MELEE", "PROTECT_MELEE", "Protect from Melee");
        prayer("EAGLE_EYE", "EAGLE_EYE", "Eagle Eye");
        prayer("DEADEYE", "DEAD_EYE", "Deadeye");
        prayer("MYSTIC_MIGHT", "MYSTIC_MIGHT", "Mystic Might");
        prayer("MYSTIC_VIGOUR", "MYSTIC_VIGOUR", "Mystic Vigour");
        prayer("RETRIBUTION", "RETRIBUTION", "Retribution");
        prayer("REDEMPTION", "REDEMPTION", "Redemption");
        prayer("SMITE", "SMITE", "Smite");
        prayer("PRESERVE", "PRESERVE", "Preserve");
        prayer("CHIVALRY", "CHIVALRY", "Chivalry");
        prayer("PIETY", "PIETY", "Piety");
        prayer("RIGOUR", "RIGOUR", "Rigour");
        prayer("AUGURY", "AUGURY", "Augury");
    }

    private SpellAndPrayerCatalog()
    {
    }

    private static void spell(String label, String rs2SpellEnum)
    {
        SPELL_BY_LABEL.put(label.toLowerCase(Locale.ROOT), rs2SpellEnum);
    }

    private static void combatSpell(String label, String rs2CombatSpellEnum)
    {
        SPELL_BY_LABEL.put(label.toLowerCase(Locale.ROOT), rs2CombatSpellEnum);
        COMBAT_SPELL_ENUMS.add(rs2CombatSpellEnum);
    }

    public static boolean isCombatSpell(String spellName)
    {
        if (spellName == null || spellName.trim().isEmpty())
        {
            return false;
        }
        String normalized = spellName.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        return COMBAT_SPELL_ENUMS.contains(normalized);
    }

    private static void prayer(String runeliteName, String rs2EnumName, String displayName)
    {
        PRAYER_BY_KEY.put(runeliteName.toLowerCase(Locale.ROOT), rs2EnumName);
        PRAYER_BY_KEY.put(rs2EnumName.toLowerCase(Locale.ROOT), rs2EnumName);
        PRAYER_BY_KEY.put(displayName.toLowerCase(Locale.ROOT), rs2EnumName);
    }

    public static String matchRs2Spell(String cleanTarget)
    {
        if (cleanTarget == null || cleanTarget.trim().isEmpty())
        {
            return "";
        }
        String norm = cleanTarget.trim().toLowerCase(Locale.ROOT);
        int arrow = norm.indexOf("->");
        if (arrow > 0)
        {
            norm = norm.substring(0, arrow).trim();
        }
        return SPELL_BY_LABEL.getOrDefault(norm, "");
    }

    public static String matchRs2Prayer(String raw)
    {
        if (raw == null || raw.trim().isEmpty())
        {
            return "";
        }
        return PRAYER_BY_KEY.getOrDefault(raw.trim().toLowerCase(Locale.ROOT), "");
    }
}
