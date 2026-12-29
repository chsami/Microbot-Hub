package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.SettingsBlueprintAssembler;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.LocationCatalog;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;

/**
 * Offline, zero-dependency natural-language intent analyzer for [Dro] Script Maker.
 * Lets users describe adjustments in plain English (e.g. "only kill cows, loot feathers and
 * cowhides over 5k, eat lobster below 60%, drop bones and burnt chicken, bank at lumbridge")
 * and merges those instructions cleanly with what was auto-detected from the recording.
 */
public final class UserInstructionAnalyzer
{
    public static final class ParsedIntent
    {
        public String rawText = "";
        public String scriptName;
        public Boolean enableBanking;
        public Boolean useNearestBank;
        public BankLocation bankLocation;
        public Boolean powerDrop;
        public Boolean enableAutoEat;
        public String foodName;
        public Integer eatAtHpPercent;
        public Boolean enableAutoPrayer;
        public String prayerPotionName;
        public Boolean enableAutoPotions;
        public Boolean enableLooting;
        public final List<String> lootItems = new ArrayList<>();
        public Integer minLootGeValue;
        public Boolean buryBones;
        public final List<String> dropItems = new ArrayList<>();
        public final List<String> onlyKillTargets = new ArrayList<>();
        public final List<String> skipTargets = new ArrayList<>();
        public Boolean skipCooking;
        public Integer loopLimit;
        public Boolean runOnce;
        public Boolean useInventorySetup;
        public String inventorySetupName;
        public Boolean hopIfCrowded;
        public Integer hopPlayersThreshold;
        public Boolean useEfficientWalker;
        public Boolean humanLikeBehavior;
        public final List<String> summaryNotes = new ArrayList<>();

        public boolean isEmpty()
        {
            return summaryNotes.isEmpty()
                    && scriptName == null
                    && enableBanking == null
                    && useNearestBank == null
                    && bankLocation == null
                    && powerDrop == null
                    && enableAutoEat == null
                    && foodName == null
                    && eatAtHpPercent == null
                    && enableAutoPrayer == null
                    && enableAutoPotions == null
                    && enableLooting == null
                    && lootItems.isEmpty()
                    && minLootGeValue == null
                    && buryBones == null
                    && dropItems.isEmpty()
                    && onlyKillTargets.isEmpty()
                    && skipTargets.isEmpty()
                    && skipCooking == null
                    && loopLimit == null
                    && runOnce == null
                    && useInventorySetup == null
                    && hopIfCrowded == null
                    && useEfficientWalker == null
                    && humanLikeBehavior == null;
        }
    }

    private static final Pattern BANK_AT_PATTERN = Pattern.compile(
            "\\b(?:bank(?:ing)?\\s+(?:at|in|near)?|use\\s+(?:the\\s+)?)\\s*([a-zA-Z][a-zA-Z ]{1,30}?)(?:\\s+bank)?(?=$|[,.;\\n]|\\s+(?:when|if|and|then|to|for|after|every)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME_PATTERN = Pattern.compile(
            "(?:call\\s+it|name\\s+it|named|script\\s+name\\s*[:=]?|title\\s*[:=])\\s+[\"']?([a-zA-Z0-9][a-zA-Z0-9 _'-]{1,40})[\"']?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HP_PERCENT_PATTERN = Pattern.compile(
            "(?:eat\\s+(?:[a-zA-Z ]{1,24}\\s+)?)?(?:below|under|at|<=?|less\\s+than)\\s*(\\d{1,2})\\s*(?:%|hp|percent)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EAT_FOOD_PATTERN = Pattern.compile(
            "\\beat\\s+([a-zA-Z][a-zA-Z '\\-]{1,28})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FOOD_COLON_PATTERN = Pattern.compile(
            "\\bfood\\s*[:=]\\s*([a-zA-Z][a-zA-Z '\\-]{1,28})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOT_CLAUSE_PATTERN = Pattern.compile(
            "\\b(?:loot|pick\\s*up|pickup|collect|grab)\\s+(?!nothing\\b|none\\b)([^.;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DROP_CLAUSE_PATTERN = Pattern.compile(
            "\\bdrop\\s+(?!all\\b|everything\\b)([^.;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GP_VALUE_PATTERN = Pattern.compile(
            "(?:over|above|worth(?:\\s+at\\s+least)?|>=?|at\\s+least|loot\\s+>?\\s*)\\s*(\\d+(?:\\.\\d+)?)\\s*([km])?\\s*(?:gp|\\+)?\\b|\\b(\\d+(?:\\.\\d+)?)\\s*([km])\\s*\\+",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOP_LIMIT_PATTERN = Pattern.compile(
            "(?:stop\\s+after|max|only|do|run|for)\\s+(\\d{1,5})\\s*(?:loops?|runs?|trips?|times?|laps?)|\\b(\\d{1,5})\\s*(?:loops?|trips?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ONLY_KILL_PATTERN = Pattern.compile(
            "\\b(?:only|just)\\s+(?:kill|attack|fight|slay)\\s+([^.,;\\n]+)|\\bfocus\\s+(?:only\\s+)?on\\s+(?:killing\\s+)?([^.,;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SKIP_TARGET_PATTERN = Pattern.compile(
            "\\b(?:skip|ignore|avoid|don't\\s+(?:kill|attack|fight)|do\\s+not\\s+(?:kill|attack|fight))\\s+([^.,;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SETUP_NAME_PATTERN = Pattern.compile(
            "\\buse\\s+(?:my\\s+)?(?:inventory\\s+setup\\s+[\"']?([a-zA-Z0-9 _'-]{1,36})[\"']?|[\"']?([a-zA-Z0-9 _'-]{1,36})[\"']?\\s+(?:inventory\\s+)?setup)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HOP_PLAYERS_PATTERN = Pattern.compile(
            "\\bhop(?:\\s+worlds?)?(?:\\s+if|\\s+when)\\s+(?:crowded|(\\d{1,2})\\+?\\s*players?)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern NO_LOOT_ALL_PATTERN = Pattern.compile(
            "\\b(?:no\\s+loot(?:ing)?|never\\s+loot|(?:don't|dont|do\\s+not)\\s+loot(?:ing)?(?:\\s+(?:anything|nothing|items?|drops?))?(?=$|[,.;\\n]|\\s+(?:and|but|then|just|only|bank|eat|drop|kill|stop)\\b))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATION_PREFIX_PATTERN = Pattern.compile(
            "(?:don't|dont|do\\s+not|never|no|not)\\s+$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CLAUSE_STOP_WORDS = Pattern.compile(
            "\\b(?:and\\s+(?:bank|eat|drink|drop|bury|loot|pick\\s*up|kill|attack|cook|stop|use|walk|hop|skip|only|just|no|don't|do\\s+not)|"
                    + "bank(?:ing)?|eat(?:ing)?|drink(?:ing)?|drop(?:ping)?|bury(?:ing)?|kill(?:ing)?|attack(?:ing)?|cook(?:ing)?|"
                    + "stop(?:ping)?|use|walk(?:ing)?|hop(?:ping)?|when\\s+full|if\\s+full|below|under|over|above|worth|at\\s+\\d|for\\s+\\d|"
                    + "no\\s+bank|don't|do\\s+not|power\\s*drop|call\\s+it|name\\s+it|named)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final List<String> KNOWN_FOODS = Arrays.asList(
            "cooked karambwan", "karambwan", "anglerfish", "manta ray", "dark crab", "sea turtle",
            "shark", "tuna potato", "potato with cheese", "monkfish", "swordfish", "lobster",
            "bass", "tuna", "salmon", "trout", "pike", "cooked chicken", "cooked meat", "cooked beef",
            "shrimps", "shrimp", "bread", "chocolate cake", "cake", "jug of wine", "wine",
            "pineapple pizza", "anchovy pizza", "plain pizza", "summer pie", "meat pie",
            "strawberry", "saradomin brew", "sardine", "herring", "mackerel", "cod");

    private static final Set<String> KEEP_PLURAL_ITEMS = new LinkedHashSet<>(Arrays.asList(
            "bones", "big bones", "dragon bones", "wyvern bones", "superior dragon bones", "babydragon bones",
            "logs", "oak logs", "willow logs", "maple logs", "yew logs", "magic logs", "redwood logs",
            "coins", "shrimps", "anchovies", "grapes", "herbs", "ashes", "fiendish ashes", "vile ashes",
            "malicious ashes", "abyssal ashes", "infernal ashes", "gloves", "boots", "chaps", "platelegs",
            "legs", "bolts", "darts", "knives", "javelins", "scales", "zulrah's scales", "berries", "seeds"));

    private static final Map<String, String> BANK_ALIASES = buildBankAliases();

    private UserInstructionAnalyzer()
    {
    }

    public static ParsedIntent parse(String rawInstructions)
    {
        ParsedIntent intent = new ParsedIntent();
        if (rawInstructions == null || rawInstructions.trim().isEmpty())
        {
            return intent;
        }
        String text = rawInstructions.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        intent.rawText = text;

        parseScriptName(text, intent);
        parseBankingAndDropMode(lower, intent);
        parseFood(text, lower, intent);
        parsePotionsAndPrayer(lower, intent);
        parseLooting(text, lower, intent);
        parseDrops(text, intent);
        parseTargetFilters(text, lower, intent);
        parseLoopAndCompletion(lower, intent);
        parseSetupWalkerAndHumanization(text, lower, intent);
        parseHopping(lower, intent);

        buildSummaryNotes(intent);
        return intent;
    }

    /**
     * Applies user-option level intents onto UserOptions BEFORE SettingsBlueprintAssembler.apply().
     */
    public static void applyToOptions(ParsedIntent intent, SettingsBlueprintAssembler.UserOptions opt)
    {
        if (intent == null || opt == null || intent.isEmpty())
        {
            return;
        }
        if (intent.scriptName != null && !intent.scriptName.isEmpty())
        {
            opt.scriptName = intent.scriptName;
        }
        if (Boolean.FALSE.equals(intent.enableBanking) || Boolean.TRUE.equals(intent.powerDrop))
        {
            opt.autoBankWhenFull = false;
        }
        else if (Boolean.TRUE.equals(intent.enableBanking))
        {
            opt.autoBankWhenFull = true;
        }
        if (intent.bankLocation != null)
        {
            opt.useNearestBank = false;
            opt.bankLocation = intent.bankLocation;
            opt.autoBankWhenFull = true;
        }
        else if (Boolean.TRUE.equals(intent.useNearestBank))
        {
            opt.useNearestBank = true;
        }
        if (intent.enableAutoEat != null)
        {
            opt.enableAutoEat = intent.enableAutoEat;
        }
        if (intent.foodName != null && !intent.foodName.isEmpty())
        {
            opt.foodName = intent.foodName;
            if (intent.enableAutoEat == null) opt.enableAutoEat = true;
        }
        if (intent.eatAtHpPercent != null)
        {
            opt.eatAtHpPercent = intent.eatAtHpPercent;
            if (intent.enableAutoEat == null) opt.enableAutoEat = true;
        }
        if (intent.enableAutoPrayer != null)
        {
            opt.enableAutoPrayer = intent.enableAutoPrayer;
        }
        if (intent.enableAutoPotions != null)
        {
            opt.enableAutoPotions = intent.enableAutoPotions;
        }
        if (Boolean.FALSE.equals(intent.enableLooting))
        {
            opt.lootItemNames = "";
            opt.minLootGeValue = 0;
        }
        else
        {
            if (!intent.lootItems.isEmpty())
            {
                opt.lootItemNames = String.join(", ", intent.lootItems);
            }
            if (intent.minLootGeValue != null)
            {
                opt.minLootGeValue = intent.minLootGeValue;
            }
        }
        if (intent.loopLimit != null)
        {
            opt.loopLimit = intent.loopLimit;
        }
        if (intent.useInventorySetup != null)
        {
            opt.useInventorySetup = intent.useInventorySetup;
        }
        if (intent.inventorySetupName != null && !intent.inventorySetupName.isEmpty())
        {
            opt.useInventorySetup = true;
            opt.inventorySetupName = intent.inventorySetupName;
        }
        if (intent.useEfficientWalker != null)
        {
            opt.useEfficientWalker = intent.useEfficientWalker;
        }
        if (intent.humanLikeBehavior != null)
        {
            opt.humanLikeBehavior = intent.humanLikeBehavior;
        }
    }

    /**
     * Applies blueprint-level intents AFTER SettingsBlueprintAssembler.apply() (target filtering,
     * power-drop / no-bank overrides, junk drops, bone burying, world hopping, run-once, prayer pot name).
     */
    public static void applyToBlueprint(ParsedIntent intent, ScriptBlueprint bp)
    {
        if (intent == null || bp == null || intent.isEmpty())
        {
            return;
        }
        if (intent.prayerPotionName != null && !intent.prayerPotionName.isEmpty())
        {
            bp.defaults.prayerPotionName = intent.prayerPotionName;
        }
        if (Boolean.FALSE.equals(intent.enableLooting))
        {
            bp.stateMachine.hasLooting = false;
            bp.defaults.lootItemNames = "";
            bp.defaults.minLootGeValue = 0;
        }
        if (Boolean.TRUE.equals(intent.buryBones))
        {
            if (bp.defaults.lootItemNames == null || !bp.defaults.lootItemNames.toLowerCase(Locale.ROOT).contains("bone"))
            {
                bp.defaults.lootItemNames = (bp.defaults.lootItemNames == null || bp.defaults.lootItemNames.trim().isEmpty())
                        ? "Bones"
                        : bp.defaults.lootItemNames + ", Bones";
            }
            bp.stateMachine.hasLooting = true;
            // Ensure buryLootedBones is active via an explicit LOOT_AREA or bone bury step
            boolean updatedExisting = false;
            for (ScriptStep s : bp.steps)
            {
                if (s.type == StepActionType.LOOT_AREA)
                {
                    s.buryLootedBones = true;
                    updatedExisting = true;
                }
            }
            if (!updatedExisting)
            {
                ScriptStep bury = new ScriptStep();
                bury.id = "intent_bury";
                bury.type = StepActionType.INVENTORY_INTERACT;
                bury.targetName = "Bones";
                bury.action = "Bury";
                bury.label = "Bury Bones";
                bury.sourceTag = "PROMPT";
                bp.steps.add(bury);
            }
        }
        if (!intent.dropItems.isEmpty())
        {
            for (String drop : intent.dropItems)
            {
                if (!containsIgnoreCase(bp.stateMachine.dropItemNames, drop))
                {
                    bp.stateMachine.dropItemNames.add(drop);
                }
            }
        }
        if (Boolean.TRUE.equals(intent.powerDrop))
        {
            bp.stateMachine.archetype = ScriptArchetype.GATHER_DROP;
            bp.stateMachine.hasBanking = false;
            bp.stateMachine.bankSteps.clear();
            bp.stateMachine.returnToBankSteps.clear();
            bp.whenFullSteps.clear();
        }
        else if (Boolean.FALSE.equals(intent.enableBanking))
        {
            bp.stateMachine.hasBanking = false;
            bp.stateMachine.bankSteps.clear();
            bp.stateMachine.returnToBankSteps.clear();
            bp.whenFullSteps.clear();
        }
        if (Boolean.TRUE.equals(intent.runOnce))
        {
            bp.stateMachine.stopOnCompletion = true;
            if (bp.defaults.loopLimit <= 0)
            {
                bp.defaults.loopLimit = 1;
            }
        }
        if (Boolean.TRUE.equals(intent.hopIfCrowded))
        {
            boolean alreadyHasHop = false;
            for (ScriptStep s : bp.steps)
            {
                if (s.type == StepActionType.HOP_WORLD_IF_CROWDED)
                {
                    alreadyHasHop = true;
                    if (intent.hopPlayersThreshold != null) s.maxPlayersNearby = intent.hopPlayersThreshold;
                }
            }
            if (!alreadyHasHop)
            {
                ScriptStep hop = new ScriptStep();
                hop.id = "intent_hop";
                hop.type = StepActionType.HOP_WORLD_IF_CROWDED;
                hop.maxPlayersNearby = intent.hopPlayersThreshold != null ? intent.hopPlayersThreshold : 3;
                hop.searchRadius = 10;
                hop.label = "Hop World If Crowded (" + hop.maxPlayersNearby + "+ players)";
                hop.sourceTag = "PROMPT";
                bp.steps.add(0, hop);
            }
        }

        // Filter work steps if user requested "only kill X", "skip Y", or "don't cook"
        boolean filteredSteps = filterWorkSteps(intent, bp);
        if (filteredSteps)
        {
            recomputeWorkBounds(bp);
        }
    }

    private static boolean filterWorkSteps(ParsedIntent intent, ScriptBlueprint bp)
    {
        if (bp.steps == null || bp.steps.isEmpty())
        {
            return false;
        }
        boolean hasOnlyKill = !intent.onlyKillTargets.isEmpty();
        boolean hasSkipTargets = !intent.skipTargets.isEmpty();
        boolean skipCook = Boolean.TRUE.equals(intent.skipCooking);
        if (!hasOnlyKill && !hasSkipTargets && !skipCook)
        {
            return false;
        }

        List<ScriptStep> kept = new ArrayList<>();
        for (ScriptStep s : bp.steps)
        {
            if (skipCook && isCookingStep(s))
            {
                continue;
            }
            boolean isAttack = s.type == StepActionType.INTERACT_NPC
                    && s.action != null && "Attack".equalsIgnoreCase(s.action.trim());
            if (isAttack && hasOnlyKill && !matchesAnyTarget(s.targetName, intent.onlyKillTargets))
            {
                continue;
            }
            if (hasSkipTargets && matchesAnyTarget(s.targetName, intent.skipTargets))
            {
                continue;
            }
            kept.add(s);
        }
        // Safety: never wipe out every single step if user mistyped a target name
        if (!kept.isEmpty() && kept.size() != bp.steps.size())
        {
            bp.steps = kept;
            return true;
        }
        return false;
    }

    private static boolean isCookingStep(ScriptStep s)
    {
        if (s == null) return false;
        if (s.type == StepActionType.USE_ITEM_ON_OBJECT || s.type == StepActionType.MAKE_ALL_DIALOG)
        {
            String t = s.targetName == null ? "" : s.targetName.toLowerCase(Locale.ROOT);
            String sec = s.secondaryItemName == null ? "" : s.secondaryItemName.toLowerCase(Locale.ROOT);
            String act = s.action == null ? "" : s.action.toLowerCase(Locale.ROOT);
            return act.contains("cook") || t.contains("cooking") || t.contains("range") || t.contains("fire")
                    || t.contains("raw ") || sec.contains("raw ");
        }
        return false;
    }

    private static void recomputeWorkBounds(ScriptBlueprint bp)
    {
        List<ScriptStep> anchored = new ArrayList<>();
        for (ScriptStep s : bp.steps)
        {
            if (s != null && s.enabled && s.hasWorldAnchor())
            {
                anchored.add(s);
            }
        }
        if (anchored.isEmpty())
        {
            return;
        }
        int plane = anchored.get(0).worldPlane;
        long sx = 0;
        long sy = 0;
        int n = 0;
        for (ScriptStep s : anchored)
        {
            if (s.worldPlane == plane)
            {
                sx += s.worldX;
                sy += s.worldY;
                n++;
            }
        }
        int cx = (int) Math.round((double) sx / Math.max(1, n));
        int cy = (int) Math.round((double) sy / Math.max(1, n));
        bp.stateMachine.workAnchorX = cx;
        bp.stateMachine.workAnchorY = cy;
        bp.stateMachine.workAnchorPlane = plane;
        int maxDist = 0;
        for (ScriptStep s : anchored)
        {
            if (s.worldPlane == plane)
            {
                maxDist = Math.max(maxDist, Math.max(Math.abs(s.worldX - cx), Math.abs(s.worldY - cy)));
            }
        }
        bp.stateMachine.workRadius = Math.max(18, Math.min(90, maxDist + 10));
    }

    // ---- Individual Intent Parsers ----

    private static void parseScriptName(String text, ParsedIntent intent)
    {
        Matcher m = NAME_PATTERN.matcher(text);
        if (m.find())
        {
            String raw = trimAtClauseBoundary(m.group(1));
            if (!raw.isEmpty())
            {
                intent.scriptName = raw;
            }
        }
    }

    private static void parseBankingAndDropMode(String lower, ParsedIntent intent)
    {
        if (lower.contains("power drop") || lower.contains("powerdrop")
                || lower.contains("drop everything") || lower.contains("drop all"))
        {
            intent.powerDrop = true;
            intent.enableBanking = false;
        }
        if (lower.contains("no bank") || lower.contains("don't bank") || lower.contains("dont bank")
                || lower.contains("do not bank") || lower.contains("never bank") || lower.contains("without banking"))
        {
            intent.enableBanking = false;
        }
        if (lower.contains("nearest bank") || lower.contains("closest bank"))
        {
            intent.useNearestBank = true;
            if (intent.enableBanking == null) intent.enableBanking = true;
        }
        else if (lower.contains("bank when full") || lower.contains("auto bank"))
        {
            if (intent.enableBanking == null) intent.enableBanking = true;
        }

        // Only match a specific bank if banking wasn't explicitly disabled and user mentioned banking
        if (!Boolean.FALSE.equals(intent.enableBanking)
                && (lower.contains("bank") || lower.contains("deposit") || lower.contains("restock") || lower.contains("resupply")))
        {
            BankLocation matchedBank = null;
            Matcher bm = BANK_AT_PATTERN.matcher(lower);
            while (bm.find())
            {
                matchedBank = matchBankInText(bm.group(1).trim());
                if (matchedBank != null) break;
            }
            if (matchedBank == null)
            {
                matchedBank = matchBankInText(lower);
            }
            if (matchedBank != null)
            {
                intent.bankLocation = matchedBank;
                intent.useNearestBank = false;
                intent.enableBanking = true;
            }
        }
    }

    private static void parseFood(String text, String lower, ParsedIntent intent)
    {
        if (lower.contains("don't eat") || lower.contains("dont eat") || lower.contains("do not eat")
                || lower.contains("no food") || lower.contains("no eating") || lower.contains("disable eat"))
        {
            intent.enableAutoEat = false;
            return;
        }

        Matcher hpM = HP_PERCENT_PATTERN.matcher(lower);
        if (hpM.find())
        {
            try
            {
                int pct = Integer.parseInt(hpM.group(1));
                intent.eatAtHpPercent = Math.max(10, Math.min(95, pct));
                intent.enableAutoEat = true;
            }
            catch (NumberFormatException ignored)
            {
            }
        }

        // Check known OSRS food names explicitly mentioned alongside eat/food intent
        boolean mentionsFoodContext = lower.contains("eat") || lower.contains("food") || intent.eatAtHpPercent != null;
        if (mentionsFoodContext)
        {
            for (String known : KNOWN_FOODS)
            {
                if (containsWord(lower, known) || containsWord(lower, known + "s"))
                {
                    intent.foodName = sentenceCase(known);
                    intent.enableAutoEat = true;
                    break;
                }
            }
        }

        // Fallback: extract food name directly from "food: X" or "eat X"
        if (intent.foodName == null)
        {
            Matcher fm = FOOD_COLON_PATTERN.matcher(text);
            if (fm.find())
            {
                String candidate = normalizeItemName(trimAtClauseBoundary(fm.group(1)));
                if (!candidate.isEmpty())
                {
                    intent.foodName = candidate;
                    intent.enableAutoEat = true;
                }
            }
            else
            {
                Matcher em = EAT_FOOD_PATTERN.matcher(text);
                if (em.find())
                {
                    String candidate = trimAtClauseBoundary(em.group(1));
                    candidate = candidate.replaceAll("(?i)\\b(?:food|below|under|at|when|if)\\b.*", "").trim();
                    if (!candidate.isEmpty() && !candidate.equalsIgnoreCase("any") && !candidate.equalsIgnoreCase("food"))
                    {
                        intent.foodName = normalizeItemName(candidate);
                        intent.enableAutoEat = true;
                    }
                    else if (lower.contains("eat food") || lower.contains("auto eat") || lower.contains("eat any"))
                    {
                        intent.enableAutoEat = true;
                    }
                }
            }
        }
    }

    private static void parsePotionsAndPrayer(String lower, ParsedIntent intent)
    {
        if (lower.contains("no prayer") || lower.contains("don't drink prayer") || lower.contains("dont drink prayer")
                || lower.contains("no prayer pot"))
        {
            intent.enableAutoPrayer = false;
        }
        else if (lower.contains("super restore"))
        {
            intent.enableAutoPrayer = true;
            intent.prayerPotionName = "Super restore";
        }
        else if (lower.contains("moonlight moth"))
        {
            intent.enableAutoPrayer = true;
            intent.prayerPotionName = "Moonlight moth";
        }
        else if (lower.contains("prayer pot") || lower.contains("prayer potion") || lower.contains("drink prayer")
                || lower.contains("restore prayer"))
        {
            intent.enableAutoPrayer = true;
            intent.prayerPotionName = "Prayer potion";
        }

        if (lower.contains("no potion") || lower.contains("don't drink potion") || lower.contains("dont drink potion"))
        {
            intent.enableAutoPotions = false;
        }
        else if (lower.contains("antifire") || lower.contains("combat pot") || lower.contains("super combat")
                || lower.contains("ranging pot") || lower.contains("bastion") || lower.contains("stamina")
                || lower.contains("antivenom") || lower.contains("antipoison") || lower.contains("drink potion")
                || lower.contains("use potion") || lower.contains("boost potion"))
        {
            intent.enableAutoPotions = true;
        }
    }

    private static void parseLooting(String text, String lower, ParsedIntent intent)
    {
        if (NO_LOOT_ALL_PATTERN.matcher(lower).find())
        {
            intent.enableLooting = false;
            return;
        }

        if (lower.contains("bury bone") || lower.contains("bury big bone") || lower.contains("bury dragon bone"))
        {
            intent.buryBones = true;
            intent.enableLooting = true;
        }

        Matcher gpM = GP_VALUE_PATTERN.matcher(lower);
        if (gpM.find())
        {
            String numStr = gpM.group(1) != null ? gpM.group(1) : gpM.group(3);
            String unit = gpM.group(2) != null ? gpM.group(2) : gpM.group(4);
            if (numStr != null)
            {
                try
                {
                    double val = Double.parseDouble(numStr);
                    if ("m".equalsIgnoreCase(unit)) val *= 1_000_000.0;
                    else if ("k".equalsIgnoreCase(unit)) val *= 1_000.0;
                    int gp = (int) Math.round(val);
                    if (gp > 0)
                    {
                        intent.minLootGeValue = Math.min(10_000_000, gp);
                        intent.enableLooting = true;
                    }
                }
                catch (NumberFormatException ignored)
                {
                }
            }
        }

        Matcher lm = LOOT_CLAUSE_PATTERN.matcher(text);
        int searchFrom = 0;
        while (searchFrom < text.length() && lm.find(searchFrom))
        {
            if (isNegatedBefore(text, lm.start()))
            {
                searchFrom = lm.start() + 4;
                continue;
            }
            String rawClause = lm.group(1);
            int stopIdx = clauseStopIndex(rawClause);
            String clause = rawClause.substring(0, stopIdx).replaceAll("[,.;:!]+$", "").trim();
            // Strip trailing GP phrases like "and drops over 5k" or "items worth 10k"
            clause = clause.replaceAll("(?i)(?:and\\s+)?(?:any\\s+)?(?:items?|drops?)\\s+(?:over|above|worth).*$", "").trim();
            for (String item : splitItemList(clause))
            {
                String norm = normalizeItemName(item);
                if (!norm.isEmpty() && !isGenericFiller(norm) && !containsIgnoreCase(intent.lootItems, norm))
                {
                    intent.lootItems.add(norm);
                    intent.enableLooting = true;
                }
            }
            searchFrom = Math.max(lm.start() + 4, lm.start(1) + stopIdx);
        }
    }

    private static void parseDrops(String text, ParsedIntent intent)
    {
        Matcher dm = DROP_CLAUSE_PATTERN.matcher(text);
        int searchFrom = 0;
        while (searchFrom < text.length() && dm.find(searchFrom))
        {
            if (isNegatedBefore(text, dm.start()))
            {
                searchFrom = dm.start() + 4;
                continue;
            }
            String rawClause = dm.group(1);
            int stopIdx = clauseStopIndex(rawClause);
            String clause = rawClause.substring(0, stopIdx).replaceAll("[,.;:!]+$", "").trim();
            for (String item : splitItemList(clause))
            {
                String norm = normalizeItemName(item);
                if (!norm.isEmpty() && !isGenericFiller(norm) && !containsIgnoreCase(intent.dropItems, norm))
                {
                    intent.dropItems.add(norm);
                }
            }
            searchFrom = Math.max(dm.start() + 4, dm.start(1) + stopIdx);
        }
    }

    private static boolean isNegatedBefore(String text, int startIdx)
    {
        if (text == null || startIdx <= 0)
        {
            return false;
        }
        String prefix = text.substring(Math.max(0, startIdx - 16), startIdx);
        return NEGATION_PREFIX_PATTERN.matcher(prefix).find();
    }

    private static void parseTargetFilters(String text, String lower, ParsedIntent intent)
    {
        if (lower.contains("don't cook") || lower.contains("dont cook") || lower.contains("do not cook")
                || lower.contains("no cooking") || lower.contains("skip cooking"))
        {
            intent.skipCooking = true;
        }

        Matcher okM = ONLY_KILL_PATTERN.matcher(text);
        while (okM.find())
        {
            String raw = okM.group(1) != null ? okM.group(1) : okM.group(2);
            String clause = trimAtClauseBoundary(raw);
            for (String target : splitItemList(clause))
            {
                String norm = normalizeTargetName(target);
                if (!norm.isEmpty() && !isGenericFiller(norm) && !containsIgnoreCase(intent.onlyKillTargets, norm))
                {
                    intent.onlyKillTargets.add(norm);
                }
            }
        }

        Matcher skM = SKIP_TARGET_PATTERN.matcher(text);
        while (skM.find())
        {
            String clause = trimAtClauseBoundary(skM.group(1));
            for (String target : splitItemList(clause))
            {
                String lowerT = target.trim().toLowerCase(Locale.ROOT);
                if (lowerT.startsWith("cook") || lowerT.startsWith("bank") || lowerT.startsWith("loot"))
                {
                    continue;
                }
                String norm = normalizeTargetName(target);
                if (!norm.isEmpty() && !isGenericFiller(norm) && !containsIgnoreCase(intent.skipTargets, norm))
                {
                    intent.skipTargets.add(norm);
                }
            }
        }
    }

    private static void parseLoopAndCompletion(String lower, ParsedIntent intent)
    {
        if (lower.contains("run once") || lower.contains("one time") || lower.contains("stop when done")
                || lower.contains("single run"))
        {
            intent.runOnce = true;
            intent.loopLimit = 1;
            return;
        }
        if (lower.contains("run forever") || lower.contains("infinite") || lower.contains("until stopped"))
        {
            intent.loopLimit = 0;
            return;
        }
        Matcher lm = LOOP_LIMIT_PATTERN.matcher(lower);
        if (lm.find())
        {
            String num = lm.group(1) != null ? lm.group(1) : lm.group(2);
            if (num != null)
            {
                try
                {
                    int n = Integer.parseInt(num);
                    if (n >= 0 && n <= 100000)
                    {
                        intent.loopLimit = n;
                    }
                }
                catch (NumberFormatException ignored)
                {
                }
            }
        }
    }

    private static void parseSetupWalkerAndHumanization(String text, String lower, ParsedIntent intent)
    {
        if (lower.contains("worn gear") || lower.contains("current gear") || lower.contains("no inventory setup"))
        {
            intent.useInventorySetup = false;
        }
        else
        {
            Matcher sm = SETUP_NAME_PATTERN.matcher(text);
            if (sm.find())
            {
                String raw = sm.group(1) != null ? sm.group(1) : sm.group(2);
                String clean = trimAtClauseBoundary(raw);
                if (!clean.isEmpty() && !clean.equalsIgnoreCase("inventory"))
                {
                    intent.useInventorySetup = true;
                    intent.inventorySetupName = clean;
                }
            }
            else if (lower.contains("use inventory setup"))
            {
                intent.useInventorySetup = true;
            }
        }

        if (lower.contains("no efficient walker") || lower.contains("use rs2walker") || lower.contains("disable efficient walker"))
        {
            intent.useEfficientWalker = false;
        }
        if (lower.contains("no humanization") || lower.contains("fast mode") || lower.contains("disable human"))
        {
            intent.humanLikeBehavior = false;
        }
    }

    private static void parseHopping(String lower, ParsedIntent intent)
    {
        Matcher hm = HOP_PLAYERS_PATTERN.matcher(lower);
        if (hm.find())
        {
            intent.hopIfCrowded = true;
            if (hm.group(1) != null)
            {
                try
                {
                    intent.hopPlayersThreshold = Math.max(1, Math.min(20, Integer.parseInt(hm.group(1))));
                }
                catch (NumberFormatException ignored)
                {
                }
            }
        }
        else if (lower.contains("hop world") || lower.contains("world hop"))
        {
            intent.hopIfCrowded = true;
        }
    }

    private static void buildSummaryNotes(ParsedIntent intent)
    {
        if (intent.scriptName != null) intent.summaryNotes.add("Name: " + intent.scriptName);
        if (!intent.onlyKillTargets.isEmpty()) intent.summaryNotes.add("Only kill: " + String.join(", ", intent.onlyKillTargets));
        if (!intent.skipTargets.isEmpty()) intent.summaryNotes.add("Skip: " + String.join(", ", intent.skipTargets));
        if (Boolean.TRUE.equals(intent.skipCooking)) intent.summaryNotes.add("Skip cooking");
        if (Boolean.FALSE.equals(intent.enableLooting)) intent.summaryNotes.add("No looting");
        else
        {
            if (!intent.lootItems.isEmpty()) intent.summaryNotes.add("Loot: " + String.join(", ", intent.lootItems));
            if (intent.minLootGeValue != null) intent.summaryNotes.add("Loot >= " + intent.minLootGeValue + " gp");
            if (Boolean.TRUE.equals(intent.buryBones)) intent.summaryNotes.add("Bury bones");
        }
        if (!intent.dropItems.isEmpty()) intent.summaryNotes.add("Drop: " + String.join(", ", intent.dropItems));
        if (Boolean.TRUE.equals(intent.powerDrop)) intent.summaryNotes.add("Power-drop (no bank)");
        else if (Boolean.FALSE.equals(intent.enableBanking)) intent.summaryNotes.add("No banking");
        else if (intent.bankLocation != null) intent.summaryNotes.add("Bank: " + LocationCatalog.formatBankName(intent.bankLocation.name()));
        else if (Boolean.TRUE.equals(intent.useNearestBank)) intent.summaryNotes.add("Bank: Nearest");

        if (Boolean.FALSE.equals(intent.enableAutoEat)) intent.summaryNotes.add("No eating");
        else if (intent.foodName != null || intent.eatAtHpPercent != null || Boolean.TRUE.equals(intent.enableAutoEat))
        {
            String f = intent.foodName != null ? intent.foodName : "Food";
            String pct = intent.eatAtHpPercent != null ? (" <" + intent.eatAtHpPercent + "%") : "";
            intent.summaryNotes.add("Eat " + f + pct);
        }
        if (Boolean.TRUE.equals(intent.enableAutoPrayer)) intent.summaryNotes.add("Drink prayer pots");
        else if (Boolean.FALSE.equals(intent.enableAutoPrayer)) intent.summaryNotes.add("No prayer pots");
        if (Boolean.TRUE.equals(intent.enableAutoPotions)) intent.summaryNotes.add("Drink potions");
        if (intent.inventorySetupName != null) intent.summaryNotes.add("Setup: " + intent.inventorySetupName);
        else if (Boolean.FALSE.equals(intent.useInventorySetup)) intent.summaryNotes.add("Worn gear");
        if (Boolean.TRUE.equals(intent.hopIfCrowded)) intent.summaryNotes.add("Hop if crowded");
        if (Boolean.TRUE.equals(intent.runOnce)) intent.summaryNotes.add("Run once");
        else if (intent.loopLimit != null && intent.loopLimit > 0) intent.summaryNotes.add("Stop after " + intent.loopLimit + " loops");
    }

    // ---- Helpers ----

    static BankLocation matchBankInText(String lower)
    {
        if (lower == null || lower.isEmpty()) return null;
        // 1. Check explicit player aliases first (prefer longest match)
        for (Map.Entry<String, String> alias : BANK_ALIASES.entrySet())
        {
            if (containsWord(lower, alias.getKey()))
            {
                BankLocation found = findBankByEnumSubstring(alias.getValue());
                if (found != null) return found;
            }
        }
        // 2. Dynamically match any Microbot BankLocation enum display name (longest first)
        BankLocation best = null;
        int bestLen = 0;
        for (BankLocation b : BankLocation.values())
        {
            String display = b.name().toLowerCase(Locale.ROOT).replace('_', ' ');
            if (display.length() >= 4 && display.length() > bestLen && containsWord(lower, display))
            {
                best = b;
                bestLen = display.length();
            }
        }
        return best;
    }

    private static BankLocation findBankByEnumSubstring(String preferredSpec)
    {
        String[] candidates = preferredSpec.split("\\|");
        for (String candidate : candidates)
        {
            String needle = candidate.trim().toUpperCase(Locale.ROOT);
            if (needle.isEmpty()) continue;
            try
            {
                return BankLocation.valueOf(needle);
            }
            catch (IllegalArgumentException ignored)
            {
            }
            for (BankLocation b : BankLocation.values())
            {
                if (b.name().contains(needle))
                {
                    return b;
                }
            }
        }
        return null;
    }

    private static Map<String, String> buildBankAliases()
    {
        // Ordered longest-first so "varrock west" matches before "varrock"
        Map<String, String> map = new LinkedHashMap<>();
        map.put("grand exchange", "GRAND_EXCHANGE");
        map.put("ferox enclave", "FEROX");
        map.put("varrock west", "VARROCK_WEST");
        map.put("varrock east", "VARROCK_EAST");
        map.put("falador west", "FALADOR_WEST");
        map.put("falador east", "FALADOR_EAST");
        map.put("farming guild", "FARMING_GUILD");
        map.put("woodcutting guild", "WOODCUTTING_GUILD");
        map.put("wc guild", "WOODCUTTING_GUILD");
        map.put("mining guild", "MINING_GUILD");
        map.put("crafting guild", "CRAFTING_GUILD");
        map.put("castle wars", "CASTLE_WARS");
        map.put("motherlode mine", "MOTHERLODE");
        map.put("barbarian assault", "BARBARIAN_ASSAULT");
        map.put("port phasmatys", "PORT_PHASMATYS");
        map.put("fossil island", "FOSSIL_ISLAND");
        map.put("al kharid", "AL_KHARID");
        map.put("seers village", "SEERS|CAMELOT");
        map.put("ardougne north", "ARDOUGNE_NORTH");
        map.put("ardougne south", "ARDOUGNE_SOUTH");
        map.put("lumbridge", "LUMBRIDGE");
        map.put("lumby", "LUMBRIDGE");
        map.put("edgeville", "EDGEVILLE");
        map.put("draynor", "DRAYNOR");
        map.put("camelot", "CAMELOT|SEERS");
        map.put("seers", "SEERS|CAMELOT");
        map.put("catherby", "CATHERBY");
        map.put("ferox", "FEROX");
        map.put("canifis", "CANIFIS");
        map.put("yanille", "YANILLE");
        map.put("hosidius", "HOSIDIUS");
        map.put("kourend", "KOUREND");
        map.put("wintertodt", "WINTERTODT");
        map.put("prifddinas", "PRIFDDINAS");
        map.put("prif", "PRIFDDINAS");
        map.put("cwars", "CASTLE_WARS");
        map.put("varlamore", "CIVITAS");
        map.put("civitas", "CIVITAS");
        map.put("mlm", "MOTHERLODE");
        map.put("ge", "GRAND_EXCHANGE");
        return map;
    }

    private static int clauseStopIndex(String raw)
    {
        if (raw == null || raw.isEmpty()) return 0;
        Matcher m = CLAUSE_STOP_WORDS.matcher(raw);
        return m.find() ? m.start() : raw.length();
    }

    private static String trimAtClauseBoundary(String raw)
    {
        if (raw == null) return "";
        String s = raw.trim();
        int stop = clauseStopIndex(s);
        s = s.substring(0, stop).trim();
        return s.replaceAll("[,.;:!]+$", "").trim();
    }

    private static List<String> splitItemList(String clause)
    {
        List<String> out = new ArrayList<>();
        if (clause == null || clause.trim().isEmpty()) return out;
        String[] parts = clause.split("\\s*(?:,|\\band\\b|&|\\+)\\s*");
        for (String p : parts)
        {
            String clean = p.replaceAll("(?i)^(?:the|any|all|some|my)\\s+", "").trim();
            clean = clean.replaceAll("[,.;:!]+$", "").trim();
            if (!clean.isEmpty())
            {
                out.add(clean);
            }
        }
        return out;
    }

    static String normalizeItemName(String raw)
    {
        if (raw == null) return "";
        String clean = raw.trim().replaceAll("\\s+", " ");
        if (clean.isEmpty()) return "";
        String lower = clean.toLowerCase(Locale.ROOT);
        if (!KEEP_PLURAL_ITEMS.contains(lower))
        {
            if (lower.endsWith("ies") && lower.length() > 5)
            {
                clean = clean.substring(0, clean.length() - 3) + "y";
            }
            else if (lower.endsWith("s") && !lower.endsWith("ss") && !lower.endsWith("us") && lower.length() >= 4)
            {
                // Singularize common user plurals ("feathers" -> "Feather", "cowhides" -> "Cowhide", "lobsters" -> "Lobster")
                clean = clean.substring(0, clean.length() - 1);
            }
        }
        return sentenceCase(clean);
    }

    private static String normalizeTargetName(String raw)
    {
        if (raw == null) return "";
        String clean = raw.trim().replaceAll("\\s+", " ");
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.endsWith("ves") && lower.length() > 5)
        {
            // "cow calves" -> "Cow calf"
            clean = clean.substring(0, clean.length() - 3) + "f";
        }
        else if (lower.endsWith("s") && !lower.endsWith("ss") && lower.length() >= 4)
        {
            clean = clean.substring(0, clean.length() - 1);
        }
        return sentenceCase(clean);
    }

    private static boolean matchesAnyTarget(String stepTargetName, List<String> filters)
    {
        if (stepTargetName == null || stepTargetName.trim().isEmpty()) return false;
        String lowerStep = stepTargetName.trim().toLowerCase(Locale.ROOT);
        for (String f : filters)
        {
            if (f == null || f.trim().isEmpty()) continue;
            String lf = f.trim().toLowerCase(Locale.ROOT);
            if (lowerStep.contains(lf) || lf.contains(lowerStep))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean isGenericFiller(String item)
    {
        String l = item.toLowerCase(Locale.ROOT);
        return l.equals("it") || l.equals("them") || l.equals("everything") || l.equals("anything")
                || l.equals("drops") || l.equals("drop") || l.equals("items") || l.equals("item")
                || l.equals("loot") || l.equals("stuff") || l.equals("junk") || l.equals("only");
    }

    private static boolean containsWord(String text, String phrase)
    {
        Pattern p = Pattern.compile("(?<![a-z0-9])" + Pattern.quote(phrase) + "(?![a-z0-9])");
        return p.matcher(text).find();
    }

    private static boolean containsIgnoreCase(List<String> list, String value)
    {
        for (String s : list)
        {
            if (s != null && s.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    private static String sentenceCase(String raw)
    {
        if (raw == null || raw.trim().isEmpty()) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + (s.length() > 1 ? s.substring(1) : "");
    }
}
