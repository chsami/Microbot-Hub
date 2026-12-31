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
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedDropSafety;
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
        public Integer drinkPrayerAtPercent;
        public Boolean enableAutoPotions;
        public Boolean enableLooting;
        public final List<String> lootItems = new ArrayList<>();
        public final List<String> excludeLootItems = new ArrayList<>();
        public Integer minLootGeValue;
        public Boolean buryBones;
        public final List<String> dropItems = new ArrayList<>();
        public final List<String> excludeDropItems = new ArrayList<>();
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
                    && prayerPotionName == null
                    && drinkPrayerAtPercent == null
                    && enableAutoPotions == null
                    && enableLooting == null
                    && lootItems.isEmpty()
                    && excludeLootItems.isEmpty()
                    && minLootGeValue == null
                    && buryBones == null
                    && dropItems.isEmpty()
                    && excludeDropItems.isEmpty()
                    && onlyKillTargets.isEmpty()
                    && skipTargets.isEmpty()
                    && skipCooking == null
                    && loopLimit == null
                    && runOnce == null
                    && useInventorySetup == null
                    && inventorySetupName == null
                    && hopIfCrowded == null
                    && hopPlayersThreshold == null
                    && useEfficientWalker == null
                    && humanLikeBehavior == null;
        }
    }

    private static final Pattern BANK_AT_PATTERN = Pattern.compile(
            "\\b(?:bank(?:ing)?\\s+(?:at|in|near)?|use\\s+(?:the\\s+)?)\\s*([a-zA-Z][a-zA-Z ]{1,30}?)(?:\\s+bank)?(?=$|[,.;\\n]|\\s+(?:when|if|and|then|to|for|after|every)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BANK_KEYWORD_PATTERN = Pattern.compile(
            "\\b(?:bank(?:ing)?|deposit(?:ing)?|restock(?:ing)?|resupply(?:ing)?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern POWER_DROP_PATTERN = Pattern.compile(
            "\\bpower[\\s-]*drop(?:ping)?\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DROP_EVERYTHING_PATTERN = Pattern.compile(
            "\\bdrop(?:ping)?\\s+everything\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DROP_ALL_PATTERN = Pattern.compile(
            "\\bdrop(?:ping)?\\s+all\\b([^,.;\\n]*)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_BANK_PATTERN = Pattern.compile(
            "\\b(?:"
                    + "no\\s+bank(?:ing)?(?:\\s+at\\s+all)?"
                    + "|(?:don't|dont|do\\s+not|never|skip|disable|without|avoid)\\s+"
                    + "(?:(?:use|using|go(?:ing)?\\s+to|walk(?:ing)?\\s+to|run(?:ning)?\\s+to|head(?:ing)?\\s+to|return(?:ing)?\\s+to|visit(?:ing)?)\\s+(?:the\\s+|a\\s+|any\\s+)?bank"
                    + "|(?:auto[\\s-]*)?bank(?:ing)?(?:\\s+(?:when\\s+full|at\\s+all))?)"
                    + ")(?=$|[,.;\\n]|\\s+(?:at\\s+all\\b|ever\\b|and|but|then|when|if|or|just|only|eat(?:ing)?|drink(?:ing)?|drop(?:ping)?|loot(?:ing)?|kill(?:ing)?|attack(?:ing)?|bury(?:ing)?|hop(?:ping)?|stop(?:ping)?|use|run|for|power)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_BANK_VERB_PATTERN = Pattern.compile(
            "\\bbank(?:ing)?\\b(?=$|[,.;\\n]|\\s+(?:at\\s+all\\b|when\\s+full\\b|and|but|then|or|when|if)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEAREST_BANK_PATTERN = Pattern.compile(
            "\\b(?:nearest|closest)\\s+bank\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern AUTO_BANK_PATTERN = Pattern.compile(
            "\\b(?:bank\\s+when\\s+full|auto[\\s-]*bank(?:ing)?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME_PATTERN = Pattern.compile(
            "(?:call\\s+it|name\\s+it|named|script\\s+name\\s*[:=]?|title\\s*[:=])\\s+[\"']?([a-zA-Z0-9][a-zA-Z0-9 _'-]{1,40})[\"']?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EAT_CLAUSE_PATTERN = Pattern.compile(
            "\\b(?:auto[\\s-]*)?eat(?:ing)?\\b([^,.;\\n]*)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_FOOD_PATTERN = Pattern.compile(
            "\\b(?:no\\s+food|without\\s+food|no\\s+eating|disable\\s+(?:auto[\\s-]*)?eat(?:ing)?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FOOD_COLON_PATTERN = Pattern.compile(
            "\\bfood\\s*[:=]\\s*([^,.;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FOOD_FOR_PATTERN = Pattern.compile(
            "\\b([a-zA-Z][a-zA-Z '\\-]{1,28})\\s+(?:for|as)\\s+food\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PERCENT_THRESHOLD_PATTERN = Pattern.compile(
            "(?:below|under|at|<=?|<|less\\s+than)\\s*(\\d{1,3})\\s*(?:%|percent\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STANDALONE_HP_PERCENT_PATTERN = Pattern.compile(
            "(?:\\b(?:hp|health|hitpoints)\\s+(?:is\\s+|drops?\\s+)?(?:below|under|at|<=?|<|less\\s+than)\\s*(\\d{1,3})\\s*(?:%|percent\\b)"
                    + "|(?:below|under|at|<=?|<|less\\s+than)\\s*(\\d{1,3})\\s*(?:%|percent)\\s+(?:hp|health|hitpoints)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRAYER_CLAUSE_PATTERN = Pattern.compile(
            "\\b(super\\s+restores?|moonlight\\s+moths?|sanfew(?:\\s+serums?)?|prayer\\s+pot(?:ion)?s?|drink(?:ing)?\\s+prayer(?:\\s+pot(?:ion)?s?)?|restore\\s+prayer|auto[\\s-]*prayer)([^,.;\\n]*)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_PRAYER_PATTERN = Pattern.compile(
            "\\b(?:no\\s+prayer(?:\\s+pot(?:ion)?s?)?|(?:don't|dont|do\\s+not|never|disable|skip|without)\\s+(?:drink(?:ing)?\\s+|use\\s+)?(?:auto[\\s-]*)?prayer(?:\\s+pot(?:ion)?s?)?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BOOST_POTION_PATTERN = Pattern.compile(
            "\\b(?:antifires?|super\\s+combat(?:\\s+pot(?:ion)?s?)?|combat\\s+pot(?:ion)?s?|ranging\\s+pot(?:ion)?s?|bastion(?:\\s+pot(?:ion)?s?)?|stamina(?:\\s+pot(?:ion)?s?)?|anti-?venoms?|antipoisons?|boost\\s+pot(?:ion)?s?|(?:drink(?:ing)?|use|using)\\s+pot(?:ion)?s?|pot(?:ion)?s?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOT_CLAUSE_PATTERN = Pattern.compile(
            "\\b(?:loot(?:ing)?|pick(?:ing)?\\s*up|pickup|collect(?:ing)?|grab(?:bing)?)\\s+(?!nothing\\b|none\\b)([^.;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DROP_CLAUSE_PATTERN = Pattern.compile(
            "\\bdrop(?:ping)?\\s+(?!everything\\b)([^.;\\n]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BURY_BONES_PATTERN = Pattern.compile(
            "\\bbury(?:ing)?(?:\\s+(?:all|any|the|looted|big|dragon|wyvern|babydragon|superior\\s+dragon))?\\s+bones?\\b|\\bbury(?:ing)?\\b(?=\\s*(?:$|[,.;\\n]))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GP_WITH_UNIT_PATTERN = Pattern.compile(
            "(?:(?:over|above|worth(?:\\s+at\\s+least)?|>=?|>|at\\s+least|loot(?:\\s+(?:items?|drops?|anything))?\\s*(?:over|above|worth|>=?|>)?|(?:items?|drops?)\\s+(?:over|above|worth(?:\\s+at\\s+least)?|>=?|>))\\s*(\\d+(?:\\.\\d+)?)\\s*(?:([km])(?:\\s*gp|\\+)?|gp\\b)|\\b(\\d+(?:\\.\\d+)?)\\s*(?:([km])\\s*(?:\\+|gp\\b)|gp\\b))(?!\\s*(?:players?|people|others?|loops?|runs?|trips?|times?|laps?|hp|%|percent)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GP_IN_LOOT_CLAUSE_PATTERN = Pattern.compile(
            "\\b(?:(?:loot|pick\\s*up|pickup|collect|grab)(?:\\s+(?:any\\s+)?(?:items?|drops?|anything))?\\s+(?:over|above|worth(?:\\s+at\\s+least)?|>=?|>|at\\s+least)|(?:items?|drops?)\\s+(?:over|above|worth(?:\\s+at\\s+least)?|>=?|>)|worth(?:\\s+at\\s+least)?)\\s*(\\d+(?:\\.\\d+)?)\\b(?!\\s*(?:[km]\\b|gp\\b|%|percent\\b|hp\\b|players?|people|others?|loops?|runs?|trips?|times?|laps?|tiles?|seconds?|mins?|minutes?))",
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
    private static final Pattern NO_SETUP_PATTERN = Pattern.compile(
            "\\b(?:worn\\s+gear|current\\s+gear|(?:no|don't|dont|do\\s+not|never|without|skip|disable)\\s+(?:use\\s+|using\\s+)?(?:my\\s+|the\\s+|an?\\s+)?(?:[a-zA-Z0-9 _'-]{0,24}\\s+)?(?:inventory\\s+)?setup)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SETUP_NAME_PATTERN = Pattern.compile(
            "\\buse\\s+(?:my\\s+)?(?:inventory\\s+setup\\s+[\"']?([a-zA-Z0-9 _'-]{1,36})[\"']?|[\"']?([a-zA-Z0-9 _'-]{1,36})[\"']?\\s+(?:inventory\\s+)?setup)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GENERIC_USE_SETUP_PATTERN = Pattern.compile(
            "\\buse\\s+(?:my\\s+)?(?:inventory\\s+)?setup\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EFFICIENT_WALKER_PATTERN = Pattern.compile(
            "\\befficient\\s+walker\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HUMANIZATION_PATTERN = Pattern.compile(
            "\\b(?:humanization|human[\\s-]*like(?:\\s+behavior)?|humanize)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HOP_PLAYERS_PATTERN = Pattern.compile(
            "\\b(?:world\\s+hop(?:ping)?|hop(?:ping)?(?:\\s+worlds?)?)"
                    + "\\s+(?:if|when)\\s+(?:(?:there(?:'s|\\s+are|\\s+is)\\s+)?(?:(?:over|above|more\\s+than|at\\s+least|>=?|>)\\s*)?(\\d{1,2})\\s*(?:\\+\\s*|or\\s+more\\s+)?(?:other\\s+)?(?:players?|people|others?)\\b|crowded\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HOP_WORLD_PATTERN = Pattern.compile(
            "\\b(?:hop(?:ping)?\\s+worlds?|world\\s+hop(?:ping)?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_HOP_BARE_PATTERN = Pattern.compile(
            "\\b(?:don't|dont|do\\s+not|never|no|disable|skip)\\s+(?:world\\s+)?hop(?:ping)?\\b(?=$|[,.;\\n]|\\s+(?:and|but|then|when|if)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RUN_ONCE_PATTERN = Pattern.compile(
            "\\b(?:run\\s+once|one\\s+time|stop\\s+when\\s+done|single\\s+run)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern NO_LOOT_ALL_PATTERN = Pattern.compile(
            "\\b(?:(?:no|never|don't|dont|do\\s+not|without|skip|disable|stop)\\s+(?:loot(?:ing)?|pick(?:ing)?\\s*up|pickup|collect(?:ing)?|grab(?:bing)?)(?:\\s+(?:anything|nothing|any\\s+(?:items?|drops?)|items?|drops?|all|everything))?(?=$|[,.;\\n]|\\s+(?:and|but|then|just|only|bank(?:ing)?|eat(?:ing)?|drink(?:ing)?|drop(?:ping)?|kill(?:ing)?|attack(?:ing)?|bury(?:ing)?|hop(?:ping)?|stop(?:ping)?|use|run|for|power)\\b)|(?:loot|pick\\s*up|pickup)\\s+(?:nothing|none)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLAUSE_NEGATION_PATTERN = Pattern.compile(
            "(?:^|[\\s(\"'/])(?:don't|dont|do\\s+not|doesn't|doesnt|does\\s+not|never|no|not|without|skip|avoid|disable|stop|turn\\s+off)"
                    + "(?:\\s+(?:ever|auto|automatically|always|really|my|the|a|an|any|all|power|world|use|using|go|going|walk|walking|to|drink|drinking|eat|eating|take|taking|bring|bringing|do|doing)){0,5}"
                    + "\\s+$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLAUSE_NEGATION_START_PATTERN = Pattern.compile(
            "^\\s*(?:(?:please|just|also)\\s+)*(?:don't|dont|do\\s+not|doesn't|doesnt|does\\s+not|never|no|not|without|skip|avoid|disable|stop|turn\\s+off)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OR_CARRY_SUFFIX_PATTERN = Pattern.compile(
            "\\b(?:or|nor)(?:\\s+(?:ever|auto|automatically|always|really|my|the|a|an|any|all|power|world|use|using|go|going|walk|walking|to|drink|drinking|eat|eating|take|taking|bring|bringing|do|doing)){0,5}\\s+$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBCLAUSE_RESET_PATTERN = Pattern.compile(
            "\\b(?:and|but|then)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARED_OR_LOOT_VERB_PREFIX_PATTERN = Pattern.compile(
            "^or\\s+(?:drop(?:ping)?|bury(?:ing)?)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARED_OR_DROP_VERB_PREFIX_PATTERN = Pattern.compile(
            "^or\\s+(?:loot(?:ing)?|pick(?:ing)?\\s*up|pickup|bury(?:ing)?)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CLAUSE_STOP_WORDS = Pattern.compile(
            "\\b(?:and\\s+(?:bank|eat|drink|drop|bury|loot|pick\\s*up|pickup|collect|grab|kill|attack|cook|stop|use|walk|hop|skip|only|just|no|don't|dont|do\\s+not|never|power[\\s-]*drop)|"
                    + "bank(?:ing)?|eat(?:ing)?|drink(?:ing)?|drop(?:ping)?|bury(?:ing)?|loot(?:ing)?|pick(?:ing)?\\s*up|pickup|collect(?:ing)?|grab(?:bing)?|kill(?:ing)?|attack(?:ing)?|cook(?:ing)?|"
                    + "stop(?:ping)?|use|walk(?:ing)?|hop(?:ping)?|when\\s+full|if\\s+full|below|under|over|above|worth|at\\s+\\d|for\\s+\\d|"
                    + "no\\s+bank|don't|dont|do\\s+not|never|power[\\s-]*drop|call\\s+it|name\\s+it|named)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern EAT_OR_PRAYER_CLAUSE_STOP = Pattern.compile(
            "\\b(?:and\\s+(?:bank|eat|drink|drop|bury|loot|pick\\s*up|pickup|kill|attack|cook|stop|use|walk|hop|skip|only|just|no|don't|dont|do\\s+not|never|power[\\s-]*drop)|"
                    + "bank(?:ing)?|eat(?:ing)?|drink(?:ing)?|drop(?:ping)?|bury(?:ing)?|loot(?:ing)?|pick(?:ing)?\\s*up|pickup|kill(?:ing)?|attack(?:ing)?|cook(?:ing)?|"
                    + "stop(?:ping)?|walk(?:ing)?|hop(?:ping)?|when\\s+full|if\\s+full|no\\s+bank|don't|dont|do\\s+not|never|power[\\s-]*drop|call\\s+it|name\\s+it|named)\\b",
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
        parseBankingAndDropMode(text, lower, intent);
        parseFood(text, lower, intent);
        parsePotionsAndPrayer(text, lower, intent);
        parseLooting(text, lower, intent);
        parseDrops(text, intent);
        parseTargetFilters(text, lower, intent);
        parseLoopAndCompletion(text, lower, intent);
        parseSetupWalkerAndHumanization(text, lower, intent);
        parseHopping(text, lower, intent);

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
        else if (Boolean.FALSE.equals(intent.useNearestBank))
        {
            opt.useNearestBank = false;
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
                List<String> positive = new ArrayList<>();
                for (String item : intent.lootItems)
                {
                    if (!GeneratedDropSafety.matchesAnyItemName(item, intent.excludeLootItems))
                    {
                        positive.add(item);
                    }
                }
                opt.lootItemNames = String.join(", ", positive);
            }
            else if (!intent.excludeLootItems.isEmpty() && opt.lootItemNames != null && !opt.lootItemNames.trim().isEmpty())
            {
                opt.lootItemNames = removeCsvItems(opt.lootItemNames, intent.excludeLootItems);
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
        if (intent.inventorySetupName != null && !intent.inventorySetupName.isEmpty()
                && !Boolean.FALSE.equals(intent.useInventorySetup))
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
     * Adjusts blueprint state BEFORE SettingsBlueprintAssembler.apply() so turning off power-drop
     * on a recorded GATHER_DROP script clears recorded drops and switches out of GATHER_DROP
     * before SettingsBlueprintAssembler decides whether to add a bank trip.
     */
    public static void prepareBlueprintBeforeAssembly(ParsedIntent intent, ScriptBlueprint bp)
    {
        if (intent == null || bp == null || bp.stateMachine == null || intent.isEmpty())
        {
            return;
        }
        if (Boolean.FALSE.equals(intent.powerDrop)
                && bp.stateMachine.archetype == ScriptArchetype.GATHER_DROP)
        {
            bp.stateMachine.dropItemNames.clear();
            bp.stateMachine.archetype = ScriptArchetype.SEQUENTIAL_ROUTE;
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
        if (intent.drinkPrayerAtPercent != null)
        {
            bp.defaults.drinkPrayerAtPercent = Math.max(5, Math.min(90, intent.drinkPrayerAtPercent));
        }
        if (Boolean.FALSE.equals(intent.enableLooting))
        {
            bp.stateMachine.hasLooting = false;
            bp.defaults.lootItemNames = "";
            bp.defaults.minLootGeValue = 0;
        }
        else if (!intent.excludeLootItems.isEmpty())
        {
            bp.defaults.lootItemNames = removeCsvItems(bp.defaults.lootItemNames, intent.excludeLootItems);
            for (String ex : intent.excludeLootItems)
            {
                if (!GeneratedDropSafety.matchesAnyItemName(ex, bp.stateMachine.excludeLootItemNames))
                {
                    bp.stateMachine.excludeLootItemNames.add(ex);
                }
            }
            if ((bp.defaults.lootItemNames == null || bp.defaults.lootItemNames.trim().isEmpty())
                    && bp.defaults.minLootGeValue <= 0
                    && !Boolean.TRUE.equals(intent.enableLooting))
            {
                bp.stateMachine.hasLooting = false;
            }
        }

        if (Boolean.FALSE.equals(intent.buryBones))
        {
            for (ScriptStep s : bp.steps)
            {
                if (s != null && s.type == StepActionType.LOOT_AREA)
                {
                    s.buryLootedBones = false;
                }
            }
            bp.steps.removeIf(s -> s != null
                    && s.type == StepActionType.INVENTORY_INTERACT
                    && s.action != null && "Bury".equalsIgnoreCase(s.action.trim())
                    && GeneratedDropSafety.isBoneItem(s.targetName));
        }
        else if (Boolean.TRUE.equals(intent.buryBones))
        {
            if (bp.defaults.lootItemNames == null || !bp.defaults.lootItemNames.toLowerCase(Locale.ROOT).contains("bone"))
            {
                bp.defaults.lootItemNames = (bp.defaults.lootItemNames == null || bp.defaults.lootItemNames.trim().isEmpty())
                        ? "Bones"
                        : bp.defaults.lootItemNames + ", Bones";
            }
            bp.stateMachine.hasLooting = true;
            // Keep bones when burying: never drop or exclude bones
            bp.stateMachine.dropItemNames.removeIf(GeneratedDropSafety::isBoneItem);
            bp.stateMachine.excludeLootItemNames.removeIf(GeneratedDropSafety::isBoneItem);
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

        if (Boolean.FALSE.equals(intent.powerDrop)
                && bp.stateMachine.archetype == ScriptArchetype.GATHER_DROP)
        {
            bp.stateMachine.dropItemNames.clear();
            bp.stateMachine.archetype = bp.stateMachine.hasBanking
                    ? ScriptArchetype.GATHER_BANK
                    : ScriptArchetype.SEQUENTIAL_ROUTE;
        }

        if (!intent.excludeDropItems.isEmpty())
        {
            bp.stateMachine.dropItemNames.removeIf(
                    d -> GeneratedDropSafety.matchesAnyItemName(d, intent.excludeDropItems));
            bp.stateMachine.gatheredItemNames.removeIf(
                    g -> GeneratedDropSafety.matchesAnyItemName(g, intent.excludeDropItems));
        }
        if (!intent.dropItems.isEmpty())
        {
            for (String drop : intent.dropItems)
            {
                if (GeneratedDropSafety.matchesAnyItemName(drop, intent.excludeDropItems))
                {
                    continue;
                }
                if (Boolean.TRUE.equals(intent.buryBones) && GeneratedDropSafety.isBoneItem(drop))
                {
                    continue;
                }
                if (!containsIgnoreCase(bp.stateMachine.dropItemNames, drop))
                {
                    bp.stateMachine.dropItemNames.add(drop);
                }
            }
            // Prevent loot->drop loops at compile time too (except bones when burying)
            List<String> nonBuriedDrops = new ArrayList<>();
            for (String d : intent.dropItems)
            {
                if (!(Boolean.TRUE.equals(intent.buryBones) && GeneratedDropSafety.isBoneItem(d)))
                {
                    nonBuriedDrops.add(d);
                }
            }
            if (!nonBuriedDrops.isEmpty() && bp.defaults.lootItemNames != null && !bp.defaults.lootItemNames.trim().isEmpty())
            {
                bp.defaults.lootItemNames = removeCsvItems(bp.defaults.lootItemNames, nonBuriedDrops);
            }
        }

        if (Boolean.TRUE.equals(intent.powerDrop))
        {
            preserveBankWithdrawnItems(bp);
            populateGatheredItemsFromSteps(bp);
            bp.stateMachine.archetype = ScriptArchetype.GATHER_DROP;
            bp.stateMachine.hasBanking = false;
            bp.stateMachine.stopWhenInventoryFull = false;
            bp.stateMachine.bankSteps.clear();
            bp.stateMachine.returnToBankSteps.clear();
            bp.whenFullSteps.clear();
        }
        else if (Boolean.FALSE.equals(intent.enableBanking))
        {
            preserveBankWithdrawnItems(bp);
            bp.stateMachine.hasBanking = false;
            bp.stateMachine.bankSteps.clear();
            bp.stateMachine.returnToBankSteps.clear();
            bp.whenFullSteps.clear();
            if (SettingsBlueprintAssembler.shouldStopWhenFullWithoutBank(bp))
            {
                bp.stateMachine.stopWhenInventoryFull = true;
            }
        }

        // In GATHER_DROP, keep items the user explicitly asked not to drop ("power drop, don't drop coal")
        // by removing them from gatheredItemNames and adding them to keepToolItems (protected at runtime).
        if (!intent.excludeDropItems.isEmpty() && bp.stateMachine.archetype == ScriptArchetype.GATHER_DROP)
        {
            bp.stateMachine.gatheredItemNames.removeIf(
                    g -> GeneratedDropSafety.matchesAnyItemName(g, intent.excludeDropItems));
            for (String keep : intent.excludeDropItems)
            {
                if (!GeneratedDropSafety.matchesAnyItemName(keep, bp.stateMachine.keepToolItems))
                {
                    bp.stateMachine.keepToolItems.add(keep);
                }
            }
        }

        if (Boolean.TRUE.equals(intent.runOnce))
        {
            bp.stateMachine.stopOnCompletion = true;
            if (bp.defaults.loopLimit <= 0)
            {
                bp.defaults.loopLimit = 1;
            }
        }

        if (Boolean.FALSE.equals(intent.hopIfCrowded))
        {
            bp.steps.removeIf(s -> s != null && s.type == StepActionType.HOP_WORLD_IF_CROWDED);
        }
        else if (Boolean.TRUE.equals(intent.hopIfCrowded))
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

        // Always scrub food, potions, tools, required inputs, bank withdrawals, and buried bones from drops
        SettingsBlueprintAssembler.scrubProtectedDrops(bp);
    }

    private static void preserveBankWithdrawnItems(ScriptBlueprint bp)
    {
        if (bp == null || bp.stateMachine == null) return;
        collectWithdrawalsFromSteps(bp.stateMachine.bankSteps, bp.stateMachine.bankWithdrawnItems);
        collectWithdrawalsFromSteps(bp.whenFullSteps, bp.stateMachine.bankWithdrawnItems);
    }

    private static void collectWithdrawalsFromSteps(List<ScriptStep> steps, List<String> dest)
    {
        if (steps == null) return;
        for (ScriptStep s : steps)
        {
            if (s == null || !s.enabled) continue;
            if (s.type == StepActionType.BANK_WITHDRAW && s.targetName != null && !s.targetName.trim().isEmpty())
            {
                if (!GeneratedDropSafety.matchesAnyItemName(s.targetName, dest)) dest.add(s.targetName.trim());
            }
            else if (s.type == StepActionType.BANK_WITHDRAW_LIST)
            {
                for (String n : GeneratedDropSafety.extractWithdrawRecipeItemNames(s.withdrawRecipe))
                {
                    if (!GeneratedDropSafety.matchesAnyItemName(n, dest)) dest.add(n);
                }
            }
        }
    }

    private static void populateGatheredItemsFromSteps(ScriptBlueprint bp)
    {
        if (bp == null || bp.steps == null || bp.stateMachine == null) return;
        for (ScriptStep s : bp.steps)
        {
            if (s == null || !s.enabled || s.type == null) continue;
            for (String g : GeneratedDropSafety.inferGatheredItemsForStep(
                    s.type.name(), s.action, s.targetName, s.expectedGainedItem))
            {
                if (!GeneratedDropSafety.matchesAnyItemName(g, bp.stateMachine.gatheredItemNames))
                {
                    bp.stateMachine.gatheredItemNames.add(g);
                }
            }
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

        List<ScriptStep> afterCooking = new ArrayList<>();
        for (ScriptStep s : bp.steps)
        {
            if (skipCook && isCookingStep(s))
            {
                continue;
            }
            afterCooking.add(s);
        }

        int attackBefore = countAttackSteps(afterCooking);
        List<ScriptStep> kept = new ArrayList<>();
        for (ScriptStep s : afterCooking)
        {
            boolean isAttack = isAttackStep(s);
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

        // Safety: never remove every Attack step when Attack steps existed before target filtering
        if (attackBefore > 0 && countAttackSteps(kept) == 0)
        {
            kept = afterCooking;
        }

        // Safety: never wipe out every single step if user mistyped a target name
        if (!kept.isEmpty() && kept.size() != bp.steps.size())
        {
            bp.steps = kept;
            return true;
        }
        return false;
    }

    private static boolean isAttackStep(ScriptStep s)
    {
        return s != null && s.type == StepActionType.INTERACT_NPC
                && s.action != null && "Attack".equalsIgnoreCase(s.action.trim());
    }

    private static int countAttackSteps(List<ScriptStep> steps)
    {
        int count = 0;
        for (ScriptStep s : steps)
        {
            if (isAttackStep(s)) count++;
        }
        return count;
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

    private static void parseBankingAndDropMode(String text, String lower, ParsedIntent intent)
    {
        Matcher pdm = POWER_DROP_PATTERN.matcher(text);
        while (pdm.find())
        {
            if (isNegatedBefore(text, pdm.start()))
            {
                intent.powerDrop = false;
            }
            else
            {
                intent.powerDrop = true;
                intent.enableBanking = false;
            }
        }

        Matcher dem = DROP_EVERYTHING_PATTERN.matcher(text);
        while (dem.find())
        {
            if (isNegatedBefore(text, dem.start()))
            {
                intent.powerDrop = false;
            }
            else
            {
                intent.powerDrop = true;
                intent.enableBanking = false;
            }
        }

        Matcher dam = DROP_ALL_PATTERN.matcher(text);
        while (dam.find())
        {
            String afterAll = dam.group(1) == null ? "" : dam.group(1);
            int stopIdx = clauseStopIndex(afterAll);
            String trimmedAfter = afterAll.substring(0, stopIdx).replaceAll("[,.;:!]+$", "").trim();
            List<String> namedItems = extractConcreteItems(trimmedAfter);
            if (!namedItems.isEmpty())
            {
                // "drop all bones" / "drop all burnt chicken" -> named drop, NOT power-drop!
                continue;
            }
            if (isNegatedBefore(text, dam.start()))
            {
                intent.powerDrop = false;
            }
            else
            {
                intent.powerDrop = true;
                intent.enableBanking = false;
            }
        }

        if (NO_BANK_PATTERN.matcher(lower).find())
        {
            intent.enableBanking = false;
        }
        else
        {
            Matcher bvm = BARE_BANK_VERB_PATTERN.matcher(text);
            while (bvm.find())
            {
                if (isNegatedBefore(text, bvm.start()))
                {
                    intent.enableBanking = false;
                    break;
                }
            }
        }

        Matcher nbm = NEAREST_BANK_PATTERN.matcher(text);
        while (nbm.find())
        {
            if (isNegatedBefore(text, nbm.start()))
            {
                intent.useNearestBank = false;
            }
            else
            {
                intent.useNearestBank = true;
                if (intent.enableBanking == null) intent.enableBanking = true;
            }
        }

        Matcher abm = AUTO_BANK_PATTERN.matcher(text);
        while (abm.find())
        {
            if (isNegatedBefore(text, abm.start()))
            {
                intent.enableBanking = false;
            }
            else if (intent.enableBanking == null)
            {
                intent.enableBanking = true;
            }
        }

        // Only match a specific bank if banking wasn't explicitly disabled and a non-negated bank keyword exists
        if (!Boolean.FALSE.equals(intent.enableBanking))
        {
            BankLocation matchedBank = null;
            Matcher bm = BANK_AT_PATTERN.matcher(text);
            while (bm.find())
            {
                if (isNegatedBefore(text, bm.start()))
                {
                    continue;
                }
                matchedBank = matchBankInText(bm.group(1).trim().toLowerCase(Locale.ROOT));
                if (matchedBank != null) break;
            }
            if (matchedBank == null && hasPositiveMatch(text, BANK_KEYWORD_PATTERN))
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
        boolean sawNegatedEat = NO_FOOD_PATTERN.matcher(lower).find();

        // 1. Parse explicit "eat ..." clauses (searching ONLY inside each positive eat clause!)
        Matcher em = EAT_CLAUSE_PATTERN.matcher(text);
        while (em.find())
        {
            if (isNegatedBefore(text, em.start()))
            {
                sawNegatedEat = true;
                continue;
            }
            String rawClause = em.group(1) == null ? "" : em.group(1);
            int stopIdx = eatOrPrayerClauseStopIndex(rawClause);
            String eatClause = rawClause.substring(0, stopIdx).replaceAll("[,.;:!]+$", "").trim();

            intent.enableAutoEat = true;

            // Read HP % threshold ONLY from this eat clause (requiring % or percent; plain "25 hp" is rejected)
            Integer pct = parsePercentThreshold(eatClause);
            if (pct != null)
            {
                intent.eatAtHpPercent = Math.max(10, Math.min(95, pct));
            }

            // Extract food name strictly from this eat clause (never scanning loot/other clauses)
            String foodPart = stripEatThresholdTail(eatClause);
            if (intent.foodName == null && !foodPart.isEmpty())
            {
                String known = matchKnownFoodInClause(foodPart);
                if (known != null)
                {
                    intent.foodName = known;
                }
                else
                {
                    String norm = normalizeItemName(foodPart);
                    if (!norm.isEmpty() && !isGenericFoodFiller(norm))
                    {
                        intent.foodName = norm;
                    }
                }
            }
        }

        // 2. Fallback: "food: <item>" or "<item> for food" clauses
        if (intent.foodName == null)
        {
            Matcher fm = FOOD_COLON_PATTERN.matcher(text);
            while (fm.find())
            {
                if (isNegatedBefore(text, fm.start())) continue;
                String raw = fm.group(1);
                String clause = raw.substring(0, eatOrPrayerClauseStopIndex(raw)).replaceAll("[,.;:!]+$", "").trim();
                Integer pct = parsePercentThreshold(clause);
                if (pct != null && intent.eatAtHpPercent == null)
                {
                    intent.eatAtHpPercent = Math.max(10, Math.min(95, pct));
                }
                String foodPart = stripEatThresholdTail(clause);
                String known = matchKnownFoodInClause(foodPart);
                if (known != null)
                {
                    intent.foodName = known;
                    intent.enableAutoEat = true;
                    break;
                }
                String norm = normalizeItemName(foodPart);
                if (!norm.isEmpty() && !isGenericFoodFiller(norm))
                {
                    intent.foodName = norm;
                    intent.enableAutoEat = true;
                    break;
                }
            }
        }
        if (intent.foodName == null)
        {
            Matcher ffm = FOOD_FOR_PATTERN.matcher(text);
            while (ffm.find())
            {
                if (isNegatedBefore(text, ffm.start())) continue;
                String candidate = ffm.group(1).trim();
                String known = matchKnownFoodInClause(candidate);
                if (known != null)
                {
                    intent.foodName = known;
                    intent.enableAutoEat = true;
                    break;
                }
            }
        }

        // 3. Standalone HP/health % clause (e.g. "below 50% hp" or "hp under 60%"), never plain "25 hp"
        if (intent.eatAtHpPercent == null && !sawNegatedEat)
        {
            Matcher hm = STANDALONE_HP_PERCENT_PATTERN.matcher(text);
            while (hm.find())
            {
                if (isNegatedBefore(text, hm.start())) continue;
                String num = hm.group(1) != null ? hm.group(1) : hm.group(2);
                Integer pct = parseValidPercent(num);
                if (pct != null)
                {
                    intent.eatAtHpPercent = Math.max(10, Math.min(95, pct));
                    intent.enableAutoEat = true;
                    break;
                }
            }
        }

        if (sawNegatedEat && intent.enableAutoEat == null)
        {
            intent.enableAutoEat = false;
        }
    }

    private static void parsePotionsAndPrayer(String text, String lower, ParsedIntent intent)
    {
        boolean sawNegatedPrayer = NO_PRAYER_PATTERN.matcher(lower).find();

        Matcher pm = PRAYER_CLAUSE_PATTERN.matcher(text);
        while (pm.find())
        {
            if (isNegatedBefore(text, pm.start()))
            {
                sawNegatedPrayer = true;
                continue;
            }
            String matched = pm.group(1).toLowerCase(Locale.ROOT);
            intent.enableAutoPrayer = true;
            if (matched.contains("super restore"))
            {
                intent.prayerPotionName = "Super restore";
            }
            else if (matched.contains("moonlight moth"))
            {
                intent.prayerPotionName = "Moonlight moth";
            }
            else if (matched.contains("sanfew"))
            {
                intent.prayerPotionName = "Sanfew serum";
            }
            else if (intent.prayerPotionName == null)
            {
                intent.prayerPotionName = "Prayer potion";
            }

            String rawTail = pm.group(2) == null ? "" : pm.group(2);
            String prayerClause = rawTail.substring(0, eatOrPrayerClauseStopIndex(rawTail)).trim();
            Integer pct = parsePercentThreshold(prayerClause);
            if (pct != null)
            {
                intent.drinkPrayerAtPercent = Math.max(5, Math.min(90, pct));
            }
        }
        if (intent.enableAutoPrayer == null && sawNegatedPrayer)
        {
            intent.enableAutoPrayer = false;
        }

        boolean sawNegatedPotion = false;
        Matcher bm = BOOST_POTION_PATTERN.matcher(text);
        while (bm.find())
        {
            // Skip "potion(s)" when it is part of "prayer potion(s)"
            int prefixStart = Math.max(0, bm.start() - 8);
            String before = text.substring(prefixStart, bm.start()).toLowerCase(Locale.ROOT);
            if (before.endsWith("prayer "))
            {
                continue;
            }
            if (isNegatedBefore(text, bm.start()))
            {
                sawNegatedPotion = true;
                continue;
            }
            String token = bm.group(0).toLowerCase(Locale.ROOT);
            if (token.equals("pot") || token.equals("pots") || token.equals("potion") || token.equals("potions"))
            {
                // Ignore bare "pot" (e.g. "Cooking pot", "Lobster pot") unless explicitly "drink/use/boost potion"
                continue;
            }
            intent.enableAutoPotions = true;
        }
        if (intent.enableAutoPotions == null && sawNegatedPotion)
        {
            intent.enableAutoPotions = false;
        }
    }

    private static void parseLooting(String text, String lower, ParsedIntent intent)
    {
        // 1. Bone burying (respects negation: "don't bury bones" -> buryBones = false)
        Matcher bbm = BURY_BONES_PATTERN.matcher(text);
        while (bbm.find())
        {
            if (isNegatedBefore(text, bbm.start()))
            {
                intent.buryBones = false;
            }
            else
            {
                intent.buryBones = true;
                intent.enableLooting = true;
            }
        }

        // 2. Disable-all-looting only when NOT followed by a specific item (so "never loot bones" excludes only bones!)
        if (NO_LOOT_ALL_PATTERN.matcher(lower).find())
        {
            intent.enableLooting = false;
            return;
        }

        // 3. Loot clauses (both positive "loot cowhides" and item-specific negated "never loot bones")
        Matcher lm = LOOT_CLAUSE_PATTERN.matcher(text);
        int searchFrom = 0;
        while (searchFrom < text.length() && lm.find(searchFrom))
        {
            boolean negated = isNegatedBefore(text, lm.start());
            String rawClause = lm.group(1);
            boolean sharedOrVerb = false;
            if (negated)
            {
                Matcher shared = SHARED_OR_LOOT_VERB_PREFIX_PATTERN.matcher(rawClause.trim());
                if (shared.matches())
                {
                    rawClause = shared.group(1);
                    sharedOrVerb = true;
                }
            }
            int stopIdx = clauseStopIndex(rawClause);
            String clause = rawClause.substring(0, stopIdx).replaceAll("[,.;:!]+$", "").trim();
            // Strip trailing GP phrases like "and drops over 5k" or "items worth 10k"
            clause = clause.replaceAll("(?i)(?:and\\s+)?(?:any\\s+)?(?:items?|drops?|anything)\\s+(?:over|above|worth|>=?|>).*$", "").trim();
            for (String item : splitItemList(clause))
            {
                String norm = normalizeItemName(item);
                if (!norm.isEmpty() && !isGenericFiller(norm))
                {
                    if (negated)
                    {
                        if (!containsIgnoreCase(intent.excludeLootItems, norm))
                        {
                            intent.excludeLootItems.add(norm);
                        }
                    }
                    else if (!containsIgnoreCase(intent.lootItems, norm))
                    {
                        intent.lootItems.add(norm);
                        intent.enableLooting = true;
                    }
                }
            }
            searchFrom = sharedOrVerb ? (lm.start() + 4) : Math.max(lm.start() + 4, lm.start(1) + stopIdx);
        }

        // 4. GP value threshold: require an explicit gp/k/m unit OR an explicit loot/drop/worth clause
        Integer parsedGp = parseLootGpValue(text);
        if (parsedGp != null && parsedGp > 0)
        {
            intent.minLootGeValue = Math.min(10_000_000, parsedGp);
            intent.enableLooting = true;
        }
    }

    private static Integer parseLootGpValue(String text)
    {
        Matcher gm = GP_WITH_UNIT_PATTERN.matcher(text);
        while (gm.find())
        {
            if (isNegatedBefore(text, gm.start())) continue;
            String numStr = gm.group(1) != null ? gm.group(1) : gm.group(3);
            String unit = gm.group(2) != null ? gm.group(2) : gm.group(4);
            Integer gp = convertGpNumber(numStr, unit);
            if (gp != null && gp > 0) return gp;
        }
        Matcher lm = GP_IN_LOOT_CLAUSE_PATTERN.matcher(text);
        while (lm.find())
        {
            if (isNegatedBefore(text, lm.start())) continue;
            Integer gp = convertGpNumber(lm.group(1), null);
            if (gp != null && gp > 0) return gp;
        }
        return null;
    }

    private static Integer convertGpNumber(String numStr, String unit)
    {
        if (numStr == null) return null;
        try
        {
            double val = Double.parseDouble(numStr);
            if ("m".equalsIgnoreCase(unit)) val *= 1_000_000.0;
            else if ("k".equalsIgnoreCase(unit)) val *= 1_000.0;
            int gp = (int) Math.round(val);
            return gp > 0 ? gp : null;
        }
        catch (NumberFormatException ignored)
        {
            return null;
        }
    }

    private static void parseDrops(String text, ParsedIntent intent)
    {
        Matcher dm = DROP_CLAUSE_PATTERN.matcher(text);
        int searchFrom = 0;
        while (searchFrom < text.length() && dm.find(searchFrom))
        {
            boolean negated = isNegatedBefore(text, dm.start());
            String rawClause = dm.group(1);
            boolean sharedOrVerb = false;
            if (negated)
            {
                Matcher shared = SHARED_OR_DROP_VERB_PREFIX_PATTERN.matcher(rawClause.trim());
                if (shared.matches())
                {
                    rawClause = shared.group(1);
                    sharedOrVerb = true;
                }
            }
            int stopIdx = clauseStopIndex(rawClause);
            String clause = rawClause.substring(0, stopIdx).replaceAll("[,.;:!]+$", "").trim();
            for (String item : splitItemList(clause))
            {
                String norm = normalizeItemName(item);
                if (!norm.isEmpty() && !isGenericFiller(norm))
                {
                    if (negated)
                    {
                        if (!containsIgnoreCase(intent.excludeDropItems, norm))
                        {
                            intent.excludeDropItems.add(norm);
                        }
                    }
                    else if (!containsIgnoreCase(intent.dropItems, norm))
                    {
                        intent.dropItems.add(norm);
                    }
                }
            }
            searchFrom = sharedOrVerb ? (dm.start() + 4) : Math.max(dm.start() + 4, dm.start(1) + stopIdx);
        }
    }

    private static boolean isNegatedBefore(String text, int startIdx)
    {
        if (text == null || startIdx <= 0)
        {
            return false;
        }
        int clauseStart = 0;
        for (int i = startIdx - 1; i >= 0; i--)
        {
            char c = text.charAt(i);
            if (c == ',' || c == '.' || c == ';' || c == '\n')
            {
                clauseStart = i + 1;
                break;
            }
        }
        String prefix = text.substring(clauseStart, startIdx).replace('-', ' ');
        if (CLAUSE_NEGATION_PATTERN.matcher(prefix).find())
        {
            return true;
        }
        // Carry negation across "or" / "nor" within the same subclause (e.g. "don't loot or drop bones")
        String subclause = prefix;
        Matcher reset = SUBCLAUSE_RESET_PATTERN.matcher(prefix);
        while (reset.find())
        {
            subclause = prefix.substring(reset.end());
        }
        return OR_CARRY_SUFFIX_PATTERN.matcher(subclause).find()
                && CLAUSE_NEGATION_START_PATTERN.matcher(subclause).find();
    }

    private static void parseTargetFilters(String text, String lower, ParsedIntent intent)
    {
        if (lower.contains("don't cook") || lower.contains("dont cook") || lower.contains("do not cook")
                || lower.contains("no cooking") || lower.contains("skip cooking") || lower.contains("never cook"))
        {
            intent.skipCooking = true;
        }

        Matcher okM = ONLY_KILL_PATTERN.matcher(text);
        while (okM.find())
        {
            if (isNegatedBefore(text, okM.start())) continue;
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
                if (lowerT.startsWith("cook") || lowerT.startsWith("bank") || lowerT.startsWith("loot")
                        || lowerT.startsWith("bury") || lowerT.startsWith("hop") || lowerT.startsWith("eat")
                        || lowerT.startsWith("drop") || lowerT.startsWith("drink") || lowerT.contains("setup"))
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

    private static void parseLoopAndCompletion(String text, String lower, ParsedIntent intent)
    {
        Matcher rom = RUN_ONCE_PATTERN.matcher(text);
        while (rom.find())
        {
            if (!isNegatedBefore(text, rom.start()))
            {
                intent.runOnce = true;
                intent.loopLimit = 1;
                return;
            }
        }
        if (lower.contains("run forever") || lower.contains("infinite") || lower.contains("until stopped"))
        {
            intent.loopLimit = 0;
            return;
        }
        Matcher lm = LOOP_LIMIT_PATTERN.matcher(lower);
        if (lm.find() && !isNegatedBefore(text, lm.start()))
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
        if (NO_SETUP_PATTERN.matcher(text).find())
        {
            intent.useInventorySetup = false;
        }
        else
        {
            Matcher sm = SETUP_NAME_PATTERN.matcher(text);
            while (sm.find())
            {
                if (isNegatedBefore(text, sm.start()))
                {
                    intent.useInventorySetup = false;
                    continue;
                }
                String raw = sm.group(1) != null ? sm.group(1) : sm.group(2);
                String clean = trimAtClauseBoundary(raw);
                if (!clean.isEmpty() && !isGenericSetupWord(clean))
                {
                    intent.useInventorySetup = true;
                    intent.inventorySetupName = clean;
                    break;
                }
            }
            if (intent.useInventorySetup == null)
            {
                Matcher gm = GENERIC_USE_SETUP_PATTERN.matcher(text);
                while (gm.find())
                {
                    if (isNegatedBefore(text, gm.start()))
                    {
                        intent.useInventorySetup = false;
                    }
                    else
                    {
                        intent.useInventorySetup = true;
                    }
                }
            }
        }

        if (lower.contains("use rs2walker"))
        {
            intent.useEfficientWalker = false;
        }
        Matcher ewm = EFFICIENT_WALKER_PATTERN.matcher(text);
        while (ewm.find())
        {
            intent.useEfficientWalker = !isNegatedBefore(text, ewm.start());
        }

        if (lower.contains("fast mode") || lower.contains("disable human"))
        {
            intent.humanLikeBehavior = false;
        }
        Matcher hm = HUMANIZATION_PATTERN.matcher(text);
        while (hm.find())
        {
            intent.humanLikeBehavior = !isNegatedBefore(text, hm.start());
        }
    }

    private static void parseHopping(String text, String lower, ParsedIntent intent)
    {
        Matcher hm = HOP_PLAYERS_PATTERN.matcher(text);
        while (hm.find())
        {
            if (isNegatedBefore(text, hm.start()))
            {
                intent.hopIfCrowded = false;
                intent.hopPlayersThreshold = null;
                continue;
            }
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

        Matcher wm = HOP_WORLD_PATTERN.matcher(text);
        while (wm.find())
        {
            if (isNegatedBefore(text, wm.start()))
            {
                intent.hopIfCrowded = false;
                intent.hopPlayersThreshold = null;
            }
            else if (intent.hopIfCrowded == null)
            {
                intent.hopIfCrowded = true;
            }
        }

        if (intent.hopIfCrowded == null && NO_HOP_BARE_PATTERN.matcher(lower).find())
        {
            intent.hopIfCrowded = false;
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
            if (!intent.excludeLootItems.isEmpty()) intent.summaryNotes.add("Skip loot: " + String.join(", ", intent.excludeLootItems));
            if (intent.minLootGeValue != null) intent.summaryNotes.add("Loot >= " + intent.minLootGeValue + " gp");
            if (Boolean.TRUE.equals(intent.buryBones)) intent.summaryNotes.add("Bury bones");
            else if (Boolean.FALSE.equals(intent.buryBones)) intent.summaryNotes.add("Don't bury bones");
        }
        if (!intent.dropItems.isEmpty()) intent.summaryNotes.add("Drop: " + String.join(", ", intent.dropItems));
        if (!intent.excludeDropItems.isEmpty()) intent.summaryNotes.add("Keep: " + String.join(", ", intent.excludeDropItems));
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
        if (Boolean.TRUE.equals(intent.enableAutoPrayer))
        {
            String pct = intent.drinkPrayerAtPercent != null ? (" <" + intent.drinkPrayerAtPercent + "%") : "";
            intent.summaryNotes.add("Drink prayer pots" + pct);
        }
        else if (Boolean.FALSE.equals(intent.enableAutoPrayer)) intent.summaryNotes.add("No prayer pots");
        if (Boolean.TRUE.equals(intent.enableAutoPotions)) intent.summaryNotes.add("Drink potions");
        else if (Boolean.FALSE.equals(intent.enableAutoPotions)) intent.summaryNotes.add("No potions");
        if (intent.inventorySetupName != null && !Boolean.FALSE.equals(intent.useInventorySetup))
        {
            intent.summaryNotes.add("Setup: " + intent.inventorySetupName);
        }
        else if (Boolean.FALSE.equals(intent.useInventorySetup)) intent.summaryNotes.add("Worn gear");
        if (Boolean.TRUE.equals(intent.hopIfCrowded))
        {
            String lim = intent.hopPlayersThreshold != null ? (" (" + intent.hopPlayersThreshold + "+ players)") : "";
            intent.summaryNotes.add("Hop if crowded" + lim);
        }
        else if (Boolean.FALSE.equals(intent.hopIfCrowded)) intent.summaryNotes.add("No world hopping");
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

    private static boolean hasPositiveMatch(String text, Pattern pattern)
    {
        Matcher m = pattern.matcher(text);
        while (m.find())
        {
            if (!isNegatedBefore(text, m.start())) return true;
        }
        return false;
    }

    private static int clauseStopIndex(String raw)
    {
        if (raw == null || raw.isEmpty()) return 0;
        Matcher m = CLAUSE_STOP_WORDS.matcher(raw);
        return m.find() ? m.start() : raw.length();
    }

    private static int eatOrPrayerClauseStopIndex(String raw)
    {
        if (raw == null || raw.isEmpty()) return 0;
        Matcher m = EAT_OR_PRAYER_CLAUSE_STOP.matcher(raw);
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

    private static Integer parsePercentThreshold(String clause)
    {
        if (clause == null || clause.isEmpty()) return null;
        Matcher m = PERCENT_THRESHOLD_PATTERN.matcher(clause);
        if (m.find())
        {
            return parseValidPercent(m.group(1));
        }
        return null;
    }

    private static Integer parseValidPercent(String digits)
    {
        if (digits == null || digits.isEmpty()) return null;
        try
        {
            int v = Integer.parseInt(digits);
            if (v >= 1 && v <= 100) return v;
        }
        catch (NumberFormatException ignored)
        {
        }
        return null;
    }

    private static String stripEatThresholdTail(String eatClause)
    {
        if (eatClause == null || eatClause.isEmpty()) return "";
        String s = eatClause.replaceAll(
                "(?i)(?:\\b(?:when|if|below|under|less\\s+than|at\\s+\\d|at\\s+<=?|hp|health|hitpoints)\\b|<=?|<|\\d+\\s*(?:%|percent|hp)).*$",
                "").trim();
        s = s.replaceAll("(?i)^(?:my|some|the|any|of)\\s+", "").trim();
        return s.replaceAll("[,.;:!]+$", "").trim();
    }

    private static String matchKnownFoodInClause(String clause)
    {
        if (clause == null || clause.trim().isEmpty()) return null;
        String lowerClause = clause.toLowerCase(Locale.ROOT);
        for (String known : KNOWN_FOODS)
        {
            if (containsWord(lowerClause, known) || containsWord(lowerClause, known + "s"))
            {
                return sentenceCase(known);
            }
        }
        return null;
    }

    private static boolean isGenericFoodFiller(String item)
    {
        String l = item.toLowerCase(Locale.ROOT);
        return l.equals("food") || l.equals("any") || l.equals("any food") || l.equals("my food")
                || l.equals("some food") || l.equals("when") || l.equals("if") || isGenericFiller(item);
    }

    private static boolean isGenericSetupWord(String word)
    {
        String l = word.trim().toLowerCase(Locale.ROOT);
        return l.equals("my") || l.equals("the") || l.equals("a") || l.equals("an")
                || l.equals("inventory") || l.equals("setup") || l.equals("saved")
                || l.equals("this") || l.equals("that");
    }

    private static List<String> extractConcreteItems(String clause)
    {
        List<String> out = new ArrayList<>();
        for (String raw : splitItemList(clause))
        {
            String norm = normalizeItemName(raw);
            if (!norm.isEmpty() && !isGenericFiller(norm))
            {
                out.add(norm);
            }
        }
        return out;
    }

    private static List<String> splitItemList(String clause)
    {
        List<String> out = new ArrayList<>();
        if (clause == null || clause.trim().isEmpty()) return out;
        String trimmedClause = clause.trim()
                .replaceAll("(?i)^(?:and|or|nor|but|then)\\s+", "")
                .replaceAll("(?i)\\s+(?:and|or|nor|but|then)$", "")
                .trim();
        String[] parts = trimmedClause.split("\\s*(?:,|\\band\\b|\\bor\\b|\\bnor\\b|&|\\+)\\s*");
        for (String p : parts)
        {
            String clean = p.replaceAll("(?i)^(?:(?:of|the|any|all|some|my)\\s+)+", "").trim();
            clean = clean.replaceAll("[,.;:!]+$", "").trim();
            if (!clean.isEmpty())
            {
                out.add(clean);
            }
        }
        return out;
    }

    private static String removeCsvItems(String csv, List<String> toRemove)
    {
        if (csv == null || csv.trim().isEmpty() || toRemove == null || toRemove.isEmpty())
        {
            return csv == null ? "" : csv;
        }
        List<String> kept = new ArrayList<>();
        for (String raw : csv.split(","))
        {
            String clean = raw.trim();
            if (clean.isEmpty()) continue;
            if (!GeneratedDropSafety.matchesAnyItemName(clean, toRemove))
            {
                kept.add(clean);
            }
        }
        return String.join(", ", kept);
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
        else if (lower.endsWith("s") && !lower.endsWith("ss") && !lower.endsWith("us") && lower.length() >= 4)
        {
            clean = clean.substring(0, clean.length() - 1);
        }
        return sentenceCase(clean);
    }

    /**
     * One-way target match: returns true only when the step's NPC/object target contains the
     * user's filter phrase as a whole word/phrase (never the reverse, so "skip cow calves"
     * never removes "Cow").
     */
    private static boolean matchesAnyTarget(String stepTargetName, List<String> filters)
    {
        if (stepTargetName == null || stepTargetName.trim().isEmpty()) return false;
        String lowerStep = stepTargetName.trim().toLowerCase(Locale.ROOT);
        for (String f : filters)
        {
            if (f == null || f.trim().isEmpty()) continue;
            String lf = f.trim().toLowerCase(Locale.ROOT);
            if (containsWord(lowerStep, lf))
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
                || l.equals("loot") || l.equals("stuff") || l.equals("junk") || l.equals("only")
                || l.equals("all") || l.equals("inventory") || l.equals("gathered");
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
