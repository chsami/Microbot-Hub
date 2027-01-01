package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.misc.Rs2Potion;

/**
 * Self-contained item classification and drop/loot safety helpers shared by both
 * compile-time analyzers/compilers and the generated standalone plugin runtime.
 * Must stay free of non-template droscriptmaker imports so ASM relocation into
 * standalone JARs remains completely self-contained.
 */
public final class GeneratedDropSafety
{
    private static final Set<String> KNOWN_EDIBLE_FOODS = new LinkedHashSet<>(Arrays.asList(
            "cooked karambwan", "karambwan", "anglerfish", "manta ray", "dark crab", "sea turtle",
            "shark", "tuna potato", "potato with cheese", "potato with butter", "baked potato",
            "chilli potato", "chili potato", "egg potato", "mushroom potato",
            "monkfish", "swordfish", "lobster", "bass", "tuna", "salmon", "trout", "pike",
            "cooked chicken", "cooked meat", "cooked beef", "cooked rabbit", "cooked chompy",
            "roast bird meat", "roast beast meat", "shrimps", "shrimp", "anchovies",
            "sardine", "herring", "mackerel", "cod", "bread", "cake", "chocolate cake",
            "2/3 cake", "slice of cake", "2/3 chocolate cake", "chocolate slice",
            "jug of wine", "wine", "pineapple pizza", "anchovy pizza", "plain pizza", "meat pizza",
            "1/2 pineapple pizza", "1/2 anchovy pizza", "1/2 plain pizza", "1/2 meat pizza",
            "summer pie", "half a summer pie", "meat pie", "half a meat pie",
            "wild pie", "half a wild pie", "admiral pie", "half an admiral pie",
            "apple pie", "redberry pie", "garden pie", "fish pie", "botanical pie", "mushroom pie",
            "dragonfruit pie", "strawberry", "strawberries", "peach", "banana", "orange",
            "pineapple chunks", "pineapple ring", "papaya fruit", "kebab", "ugthanki kebab",
            "super kebab", "stew", "curry", "purple sweets", "saradomin brew", "guthix rest",
            "blighted anglerfish", "blighted karambwan", "blighted manta ray",
            "cooked moonlight antelope", "cooked sunlight antelope", "cooked dashing kebbit",
            "cooked pyre fox", "cooked kyatt", "cooked larupia", "cooked graahk",
            "cooked wild kebbit", "cooked barb-tailed kebbit", "cooked snowy knight",
            "moonlight antelope", "sunlight antelope"));

    private static final Set<String> KNOWN_RUNE_PREFIXES = new LinkedHashSet<>(Arrays.asList(
            "air", "water", "earth", "fire", "mind", "body", "cosmic", "chaos", "astral",
            "nature", "law", "death", "blood", "soul", "wrath", "mist", "dust", "mud",
            "smoke", "steam", "lava", "sunfire", "aether"));

    private GeneratedDropSafety()
    {
    }

    public static String stripChargeOrDose(String raw)
    {
        if (raw == null) return "";
        return raw.trim().replaceAll("\\s*\\(\\d+\\)\\s*$", "").trim();
    }

    public static String normalizeForComparison(String raw)
    {
        if (raw == null) return "";
        return stripChargeOrDose(raw).replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String singularizeForComparison(String lower)
    {
        if (lower == null || lower.isEmpty()) return "";
        if (lower.endsWith("ies") && lower.length() > 5)
        {
            return lower.substring(0, lower.length() - 3) + "y";
        }
        if (lower.endsWith("s") && !lower.endsWith("ss") && !lower.endsWith("us") && lower.length() >= 4)
        {
            return lower.substring(0, lower.length() - 1);
        }
        return lower;
    }

    /**
     * Exact item name match ignoring case, trailing dose/charge suffixes like "(4)", and
     * simple singular/plural variance ("Feather" == "Feathers"), without matching distinct
     * compound items ("Bones" != "Dragon bones", "Cow" != "Cow calf").
     */
    public static boolean sameItemName(String a, String b)
    {
        String na = normalizeForComparison(a);
        String nb = normalizeForComparison(b);
        if (na.isEmpty() || nb.isEmpty()) return false;
        if (na.equals(nb)) return true;
        return singularizeForComparison(na).equals(singularizeForComparison(nb));
    }

    public static boolean matchesAnyItemName(String itemName, Collection<String> list)
    {
        if (itemName == null || itemName.trim().isEmpty() || list == null || list.isEmpty())
        {
            return false;
        }
        for (String candidate : list)
        {
            if (candidate != null && !candidate.trim().isEmpty() && sameItemName(itemName, candidate))
            {
                return true;
            }
        }
        return false;
    }

    public static boolean isBoneItem(String itemName)
    {
        String lower = normalizeForComparison(itemName);
        return lower.equals("bones") || lower.endsWith(" bones");
    }

    public static boolean isKnownFoodName(String itemName)
    {
        String lower = normalizeForComparison(itemName);
        if (lower.isEmpty()) return false;
        if (lower.startsWith("raw ") || lower.startsWith("burnt ")
                || lower.startsWith("uncooked ") || lower.startsWith("unbaked ")
                || lower.equals("pie dish") || lower.equals("pie shell")
                || lower.equals("cake tin") || lower.equals("pizza base"))
        {
            return false;
        }
        if (KNOWN_EDIBLE_FOODS.contains(lower) || KNOWN_EDIBLE_FOODS.contains(singularizeForComparison(lower)))
        {
            return true;
        }
        return lower.endsWith(" pizza") || lower.endsWith(" pie")
                || lower.endsWith(" cake") || lower.endsWith(" kebab")
                || lower.endsWith(" stew") || lower.endsWith(" curry")
                || lower.endsWith(" potato");
    }

    public static boolean isKnownPotionName(String itemName)
    {
        String lower = normalizeForComparison(itemName);
        if (lower.isEmpty() || lower.equals("vial") || lower.equals("vial of water") || lower.equals("empty vial"))
        {
            return false;
        }
        if (lower.contains("prayer potion")
                || lower.contains("super restore")
                || lower.contains("sanfew")
                || lower.contains("moonlight moth")
                || lower.contains("antifire")
                || lower.contains("combat potion")
                || lower.contains("super combat")
                || lower.contains("super strength")
                || lower.contains("super attack")
                || lower.contains("super defence")
                || lower.contains("ranging potion")
                || lower.contains("bastion")
                || lower.contains("battlemage")
                || lower.contains("magic potion")
                || lower.contains("stamina")
                || lower.contains("anti-venom")
                || lower.contains("antivenom")
                || lower.contains("antipoison")
                || lower.contains("antidote")
                || lower.contains("saradomin brew")
                || lower.contains("zamorak brew")
                || lower.contains("ancient brew")
                || lower.contains("forgotten brew")
                || lower.contains("guthix rest")
                || lower.contains("menaphite remedy")
                || lower.contains("overload")
                || lower.contains("absorption"))
        {
            return true;
        }
        return lower.endsWith(" potion") || lower.endsWith(" brew")
                || lower.endsWith(" restore") || lower.endsWith(" mix");
    }

    public static boolean isKnownToolOrSupplyName(String itemName)
    {
        String lower = normalizeForComparison(itemName);
        if (lower.isEmpty()) return false;
        if (lower.endsWith(" rune"))
        {
            String prefix = lower.substring(0, lower.length() - " rune".length()).trim();
            if (KNOWN_RUNE_PREFIXES.contains(prefix))
            {
                return true;
            }
        }
        return lower.contains("axe")
                || lower.contains("pickaxe")
                || lower.contains("fishing rod")
                || lower.contains("fly fishing")
                || lower.contains("barbarian rod")
                || lower.contains("lobster pot")
                || lower.contains("fishing net")
                || lower.contains("harpoon")
                || lower.contains("karambwan vessel")
                || lower.equals("knife")
                || lower.equals("chisel")
                || lower.equals("hammer")
                || lower.equals("tinderbox")
                || lower.equals("needle")
                || lower.equals("thread")
                || lower.contains("mould")
                || lower.equals("pestle and mortar")
                || lower.equals("glassblowing pipe")
                || lower.equals("spade")
                || lower.equals("saw")
                || lower.contains("secateurs")
                || lower.contains("seed dibber")
                || lower.equals("rake")
                || lower.contains("watering can")
                || lower.equals("gardening trowel")
                || lower.contains("rune pouch")
                || lower.contains("looting bag")
                || lower.contains("herb sack")
                || lower.contains("gem bag")
                || lower.contains("coal bag")
                || lower.contains("plank sack")
                || lower.contains("fish barrel")
                || lower.contains("log basket")
                || lower.contains("forestry kit")
                || lower.contains("seed box")
                || lower.contains("tackle box")
                || lower.contains("essence pouch")
                || lower.equals("small pouch")
                || lower.equals("medium pouch")
                || lower.equals("large pouch")
                || lower.equals("giant pouch")
                || lower.equals("colossal pouch")
                || lower.equals("coins")
                || lower.equals("feather")
                || lower.equals("feathers")
                || lower.equals("fishing bait")
                || lower.equals("sandworms")
                || lower.equals("dark fishing bait")
                || lower.equals("spirit flakes")
                || lower.contains("ring of dueling")
                || lower.contains("amulet of glory")
                || lower.contains("games necklace")
                || lower.contains("skills necklace")
                || lower.contains("combat bracelet")
                || lower.contains("ring of wealth")
                || lower.contains("burning amulet")
                || lower.contains("necklace of passage")
                || lower.contains("digsite pendant")
                || lower.contains("slayer ring")
                || lower.contains("teleport")
                || lower.equals("dramen staff")
                || lower.equals("lunar staff")
                || lower.equals("ectophial")
                || lower.equals("royal seed pod");
    }

    /**
     * Name-based drop protection used at both compile time and runtime.
     * Excludes food, potions, tools, required inputs, bank withdrawals, and bones when burying.
     */
    public static boolean isProtectedFromDropName(
            String itemName,
            String configuredFood,
            String configuredPrayerPot,
            Collection<String> keepTools,
            Collection<String> requiredInputs,
            Collection<String> bankWithdrawals,
            boolean buryBones)
    {
        if (itemName == null || itemName.trim().isEmpty()) return true;
        if (isKnownFoodName(itemName)) return true;
        if (configuredFood != null && !configuredFood.trim().isEmpty() && sameItemName(itemName, configuredFood))
        {
            return true;
        }
        if (isKnownPotionName(itemName)) return true;
        if (configuredPrayerPot != null && !configuredPrayerPot.trim().isEmpty()
                && sameItemName(itemName, configuredPrayerPot))
        {
            return true;
        }
        if (isKnownToolOrSupplyName(itemName)) return true;
        if (matchesAnyItemName(itemName, keepTools)) return true;
        if (matchesAnyItemName(itemName, requiredInputs)) return true;
        if (matchesAnyItemName(itemName, bankWithdrawals)) return true;
        if (buryBones && isBoneItem(itemName)) return true;
        return false;
    }

    /**
     * Full runtime drop protection on a live inventory item, combining name/config/blueprint
     * checks with RuneLite/Microbot item metadata (isFood(), Eat/Drink inventory actions, Rs2Potion).
     */
    public static boolean isProtectedInventoryItem(
            Rs2ItemModel item,
            String configuredFood,
            String configuredPrayerPot,
            Collection<String> keepTools,
            Collection<String> requiredInputs,
            Collection<String> bankWithdrawals,
            boolean buryBones)
    {
        if (item == null || item.getName() == null || item.getName().trim().isEmpty())
        {
            return true;
        }
        String name = item.getName();
        if (isProtectedFromDropName(name, configuredFood, configuredPrayerPot,
                keepTools, requiredInputs, bankWithdrawals, buryBones))
        {
            return true;
        }
        try
        {
            if (item.isFood())
            {
                return true;
            }
        }
        catch (Throwable ignored)
        {
        }
        try
        {
            String[] actions = item.getInventoryActions();
            if (actions != null)
            {
                for (String act : actions)
                {
                    if (act != null && (act.equalsIgnoreCase("Eat") || act.equalsIgnoreCase("Drink")))
                    {
                        return true;
                    }
                }
            }
        }
        catch (Throwable ignored)
        {
        }
        try
        {
            String lower = normalizeForComparison(name);
            if (matchesPotionVariant(lower, Rs2Potion.getPrayerPotionsVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getAntifirePotionsVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getCombatPotionsVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getRangePotionsVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getMagicPotionsVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getAntiVenomVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getAntiPoisonVariants())
                    || matchesPotionVariant(lower, Rs2Potion.getRestoreEnergyPotionsVariants()))
            {
                return true;
            }
            String stam = Rs2Potion.getStaminaPotion();
            if (stam != null && !stam.isEmpty() && lower.contains(stam.toLowerCase(Locale.ROOT)))
            {
                return true;
            }
        }
        catch (Throwable ignored)
        {
        }
        return false;
    }

    private static boolean matchesPotionVariant(String lowerName, List<String> variants)
    {
        if (variants == null || variants.isEmpty()) return false;
        for (String v : variants)
        {
            if (v != null && !v.isEmpty() && lowerName.contains(v.toLowerCase(Locale.ROOT)))
            {
                return true;
            }
        }
        return false;
    }

    public static List<String> filterDropItemNames(
            Collection<String> rawDropNames,
            String configuredFood,
            String configuredPrayerPot,
            Collection<String> keepTools,
            Collection<String> requiredInputs,
            Collection<String> bankWithdrawals,
            boolean buryBones)
    {
        List<String> filtered = new ArrayList<>();
        if (rawDropNames == null || rawDropNames.isEmpty()) return filtered;
        for (String name : rawDropNames)
        {
            if (name == null || name.trim().isEmpty()) continue;
            String clean = name.trim();
            if (isProtectedFromDropName(clean, configuredFood, configuredPrayerPot,
                    keepTools, requiredInputs, bankWithdrawals, buryBones))
            {
                continue;
            }
            if (!matchesAnyItemName(clean, filtered))
            {
                filtered.add(clean);
            }
        }
        return filtered;
    }

    public static List<String> extractWithdrawRecipeItemNames(String recipe)
    {
        List<String> out = new ArrayList<>();
        if (recipe == null || recipe.trim().isEmpty()) return out;
        for (String raw : recipe.split(","))
        {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            String itemName = entry;
            int sep = entry.lastIndexOf(':');
            if (sep > 0)
            {
                itemName = entry.substring(0, sep).trim();
            }
            else
            {
                int xIdx = entry.toLowerCase(Locale.ROOT).lastIndexOf(" x");
                if (xIdx > 0)
                {
                    itemName = entry.substring(0, xIdx).trim();
                }
            }
            if (!itemName.isEmpty() && !matchesAnyItemName(itemName, out))
            {
                out.add(itemName);
            }
        }
        return out;
    }

    public static List<String> collectBankWithdrawnItems(
            List<GeneratedBlueprintModels.Step> bankSteps,
            List<GeneratedBlueprintModels.Step> whenFullSteps,
            Collection<String> recordedWithdrawals)
    {
        List<String> out = new ArrayList<>();
        if (recordedWithdrawals != null)
        {
            for (String item : recordedWithdrawals)
            {
                if (item != null && !item.trim().isEmpty() && !matchesAnyItemName(item, out))
                {
                    out.add(item.trim());
                }
            }
        }
        collectWithdrawalsFromSteps(bankSteps, out);
        collectWithdrawalsFromSteps(whenFullSteps, out);
        return out;
    }

    private static void collectWithdrawalsFromSteps(List<GeneratedBlueprintModels.Step> steps, List<String> out)
    {
        if (steps == null) return;
        for (GeneratedBlueprintModels.Step s : steps)
        {
            if (s == null || !s.enabled) continue;
            if ("BANK_WITHDRAW".equals(s.type) && s.targetName != null && !s.targetName.trim().isEmpty())
            {
                if (!matchesAnyItemName(s.targetName, out)) out.add(s.targetName.trim());
            }
            else if ("BANK_WITHDRAW_LIST".equals(s.type))
            {
                for (String n : extractWithdrawRecipeItemNames(s.withdrawRecipe))
                {
                    if (!matchesAnyItemName(n, out)) out.add(n);
                }
            }
        }
    }

    public static boolean isGatheringStep(String stepType, String action, String targetName)
    {
        if (stepType == null) return false;
        String act = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        String tgt = targetName == null ? "" : targetName.trim().toLowerCase(Locale.ROOT);
        if ("INTERACT_OBJECT".equals(stepType))
        {
            return act.contains("chop") || act.contains("mine") || act.contains("fish")
                    || act.equals("net") || act.equals("bait") || act.equals("lure")
                    || act.equals("cage") || act.equals("harpoon") || act.equals("small net")
                    || act.equals("big net") || act.contains("pick") || act.contains("harvest")
                    || act.contains("gather") || act.contains("forage") || act.contains("take")
                    || tgt.contains("tree") || tgt.contains("rocks") || tgt.contains("ore vein")
                    || tgt.contains("fishing spot");
        }
        if ("INTERACT_NPC".equals(stepType))
        {
            if (act.equals("attack") || act.equals("bank") || act.equals("talk-to"))
            {
                return false;
            }
            return act.equals("net") || act.equals("bait") || act.equals("lure")
                    || act.equals("cage") || act.equals("harpoon") || act.equals("small net")
                    || act.equals("big net") || act.contains("fish") || act.equals("shear")
                    || act.equals("milk") || act.equals("catch") || tgt.contains("fishing spot");
        }
        return false;
    }

    /**
     * Infers likely gathered item names from a single work step's action, target, and expectedGainedItem.
     */
    public static List<String> inferGatheredItemsForStep(
            String stepType,
            String action,
            String targetName,
            String expectedGainedItem)
    {
        List<String> out = new ArrayList<>();
        if (expectedGainedItem != null && !expectedGainedItem.trim().isEmpty())
        {
            out.add(expectedGainedItem.trim());
        }
        if (!isGatheringStep(stepType, action, targetName))
        {
            return out;
        }
        String act = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        String tgt = targetName == null ? "" : targetName.trim().toLowerCase(Locale.ROOT);

        if (act.contains("chop") || tgt.contains("tree"))
        {
            if (tgt.contains("oak")) addUnique(out, "Oak logs");
            else if (tgt.contains("willow")) addUnique(out, "Willow logs");
            else if (tgt.contains("teak")) addUnique(out, "Teak logs");
            else if (tgt.contains("maple")) addUnique(out, "Maple logs");
            else if (tgt.contains("mahogany")) addUnique(out, "Mahogany logs");
            else if (tgt.contains("yew")) addUnique(out, "Yew logs");
            else if (tgt.contains("magic")) addUnique(out, "Magic logs");
            else if (tgt.contains("redwood")) addUnique(out, "Redwood logs");
            else if (tgt.contains("achey")) addUnique(out, "Achey tree logs");
            else if (tgt.contains("arctic pine")) addUnique(out, "Arctic pine logs");
            else if (tgt.contains("blisterwood")) addUnique(out, "Blisterwood logs");
            else addUnique(out, "Logs");
        }
        else if (act.contains("mine") || tgt.contains("rock") || tgt.contains("vein"))
        {
            if (tgt.contains("copper")) addUnique(out, "Copper ore");
            else if (tgt.contains("tin")) addUnique(out, "Tin ore");
            else if (tgt.contains("iron")) addUnique(out, "Iron ore");
            else if (tgt.contains("silver")) addUnique(out, "Silver ore");
            else if (tgt.contains("coal")) addUnique(out, "Coal");
            else if (tgt.contains("gold")) addUnique(out, "Gold ore");
            else if (tgt.contains("mithril")) addUnique(out, "Mithril ore");
            else if (tgt.contains("adamant")) addUnique(out, "Adamantite ore");
            else if (tgt.contains("runite")) addUnique(out, "Runite ore");
            else if (tgt.contains("clay")) addUnique(out, "Clay");
            else if (tgt.contains("sandstone"))
            {
                addUnique(out, "Sandstone (1kg)");
                addUnique(out, "Sandstone (2kg)");
                addUnique(out, "Sandstone (5kg)");
                addUnique(out, "Sandstone (10kg)");
            }
            else if (tgt.contains("granite"))
            {
                addUnique(out, "Granite (500g)");
                addUnique(out, "Granite (2kg)");
                addUnique(out, "Granite (5kg)");
            }
            else if (tgt.contains("pure essence") || tgt.contains("rune essence"))
            {
                addUnique(out, "Pure essence");
                addUnique(out, "Rune essence");
            }
            else if (tgt.contains("pay-dirt") || tgt.contains("ore vein"))
            {
                addUnique(out, "Pay-dirt");
            }
            else if (tgt.contains("amethyst"))
            {
                addUnique(out, "Amethyst");
            }
        }
        else if (act.contains("fish") || act.equals("net") || act.equals("bait") || act.equals("lure")
                || act.equals("cage") || act.equals("harpoon") || act.equals("small net")
                || act.equals("big net") || tgt.contains("fishing spot"))
        {
            if (act.equals("lure") || act.equals("bait"))
            {
                addUnique(out, "Raw trout");
                addUnique(out, "Raw salmon");
                addUnique(out, "Raw pike");
                addUnique(out, "Raw sardine");
                addUnique(out, "Raw herring");
            }
            else if (act.equals("cage"))
            {
                addUnique(out, "Raw lobster");
            }
            else if (act.equals("harpoon"))
            {
                addUnique(out, "Raw tuna");
                addUnique(out, "Raw swordfish");
                addUnique(out, "Raw shark");
            }
            else if (act.contains("net"))
            {
                addUnique(out, "Raw shrimps");
                addUnique(out, "Raw anchovies");
                addUnique(out, "Raw monkfish");
            }
            else
            {
                addUnique(out, "Leaping trout");
                addUnique(out, "Leaping salmon");
                addUnique(out, "Leaping sturgeon");
            }
        }
        else if (tgt.equals("flax"))
        {
            addUnique(out, "Flax");
        }
        return out;
    }

    /**
     * Checks whether an item matches the resource family produced by active gathering work steps
     * (e.g. Chop -> logs, Mine -> ore/coal/clay/granite/sandstone/gems, Fish -> raw/leaping fish).
     */
    public static boolean matchesGatheredWorkStepOutput(String itemName, List<GeneratedBlueprintModels.Step> workSteps)
    {
        if (itemName == null || itemName.trim().isEmpty() || workSteps == null || workSteps.isEmpty())
        {
            return false;
        }
        String lower = normalizeForComparison(itemName);
        for (GeneratedBlueprintModels.Step s : workSteps)
        {
            if (s == null || !s.enabled) continue;
            if (s.expectedGainedItem != null && !s.expectedGainedItem.trim().isEmpty()
                    && sameItemName(itemName, s.expectedGainedItem))
            {
                return true;
            }
            if (!isGatheringStep(s.type, s.action, s.targetName)) continue;
            String act = s.action == null ? "" : s.action.trim().toLowerCase(Locale.ROOT);
            String tgt = s.targetName == null ? "" : s.targetName.trim().toLowerCase(Locale.ROOT);

            if (act.contains("chop") || tgt.contains("tree"))
            {
                if (lower.equals("logs") || lower.endsWith(" logs") || lower.equals("bark"))
                {
                    return true;
                }
            }
            if (act.contains("mine") || tgt.contains("rock") || tgt.contains("vein"))
            {
                if (lower.endsWith(" ore") || lower.equals("coal") || lower.equals("clay")
                        || lower.startsWith("sandstone") || lower.startsWith("granite")
                        || lower.equals("rune essence") || lower.equals("pure essence")
                        || lower.equals("pay-dirt") || lower.equals("amethyst")
                        || lower.startsWith("uncut ") || lower.equals("iron"))
                {
                    return true;
                }
            }
            if (act.contains("fish") || act.equals("net") || act.equals("bait") || act.equals("lure")
                    || act.equals("cage") || act.equals("harpoon") || act.equals("small net")
                    || act.equals("big net") || tgt.contains("fishing spot"))
            {
                if (lower.startsWith("raw ") || lower.startsWith("leaping ")
                        || lower.equals("karambwanji") || lower.equals("roe") || lower.equals("caviar"))
                {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Power-drop eligibility: drop ONLY gathered items and explicitly named drop items,
     * never food, potions, tools, required inputs, bank withdrawals, or bones when burying.
     */
    public static boolean isEligiblePowerDropItem(
            Rs2ItemModel item,
            Collection<String> effectiveDropNames,
            Collection<String> compiledGatheredNames,
            Collection<String> runtimeGatheredNames,
            List<GeneratedBlueprintModels.Step> workSteps,
            String configuredFood,
            String configuredPrayerPot,
            Collection<String> keepTools,
            Collection<String> requiredInputs,
            Collection<String> bankWithdrawals,
            boolean buryBones)
    {
        if (isProtectedInventoryItem(item, configuredFood, configuredPrayerPot,
                keepTools, requiredInputs, bankWithdrawals, buryBones))
        {
            return false;
        }
        String name = item.getName();
        return matchesAnyItemName(name, effectiveDropNames)
                || matchesAnyItemName(name, compiledGatheredNames)
                || matchesAnyItemName(name, runtimeGatheredNames)
                || matchesGatheredWorkStepOutput(name, workSteps);
    }

    /**
     * Pure name-only variant of power-drop eligibility (for compile-time and unit testing).
     */
    public static boolean isEligiblePowerDropItemName(
            String itemName,
            Collection<String> effectiveDropNames,
            Collection<String> compiledGatheredNames,
            Collection<String> runtimeGatheredNames,
            List<GeneratedBlueprintModels.Step> workSteps,
            String configuredFood,
            String configuredPrayerPot,
            Collection<String> keepTools,
            Collection<String> requiredInputs,
            Collection<String> bankWithdrawals,
            boolean buryBones)
    {
        if (isProtectedFromDropName(itemName, configuredFood, configuredPrayerPot,
                keepTools, requiredInputs, bankWithdrawals, buryBones))
        {
            return false;
        }
        return matchesAnyItemName(itemName, effectiveDropNames)
                || matchesAnyItemName(itemName, compiledGatheredNames)
                || matchesAnyItemName(itemName, runtimeGatheredNames)
                || matchesGatheredWorkStepOutput(itemName, workSteps);
    }

    private static void addUnique(List<String> list, String value)
    {
        if (value != null && !value.trim().isEmpty() && !matchesAnyItemName(value, list))
        {
            list.add(value.trim());
        }
    }
}
