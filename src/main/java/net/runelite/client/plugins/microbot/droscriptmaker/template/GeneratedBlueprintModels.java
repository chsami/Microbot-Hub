package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-contained Gson blueprint model bundled inside every generated plugin JAR.
 * Supports full condition-driven State Machines (v3) as well as legacy 3-lane blueprints.
 */
public final class GeneratedBlueprintModels
{
    private GeneratedBlueprintModels()
    {
    }

    public static final class Blueprint
    {
        public int blueprintVersion = 3;
        public String pluginName = "Recorded Script";
        public String pluginPrefix = "[Dro] ";
        public String author = "droplugins";
        public String version = "1.0.0";
        public String description = "";
        public List<String> tags = new ArrayList<>();
        public List<String> trackedSkills = new ArrayList<>();
        public String sourceRecordingName = "";
        public int detectedLoopCount = 1;
        public String detectedBankLocation = "NEAREST";
        public String matchedInventorySetup = "";

        public Rhythm rhythm = new Rhythm();
        public StateMachine stateMachine = new StateMachine();
        public List<Step> onStartSteps = new ArrayList<>();
        public List<Step> steps = new ArrayList<>();
        public List<Step> whenFullSteps = new ArrayList<>();

        public String displayTitle()
        {
            String name = pluginName == null ? "Recorded Script" : pluginName.trim();
            return name.isEmpty() ? "Recorded Script" : name;
        }
    }

    public static final class StateMachine
    {
        public boolean enabled = true;
        public String archetype = "SEQUENTIAL_ROUTE";

        public int workAnchorX = -1;
        public int workAnchorY = -1;
        public int workAnchorPlane = 0;
        public int workRadius = 15;

        public int bankAnchorX = -1;
        public int bankAnchorY = -1;
        public int bankAnchorPlane = 0;

        public boolean hasBanking = false;
        public boolean hasLooting = false;
        public boolean stopOnCompletion = false;
        public boolean stopWhenInventoryFull = false;
        public int lootRadius = 12;

        public List<String> requiredInputItems = new ArrayList<>();
        public List<String> keepToolItems = new ArrayList<>();
        public List<String> bankWithdrawnItems = new ArrayList<>();
        public List<String> gatheredItemNames = new ArrayList<>();
        public List<String> dropItemNames = new ArrayList<>();
        public List<String> excludeLootItemNames = new ArrayList<>();

        public int strippedReactiveEatClicks = 0;
        public int strippedReactivePotionClicks = 0;

        public List<Step> travelToWorkSteps = new ArrayList<>();
        public List<Step> returnToBankSteps = new ArrayList<>();
        public List<Step> bankSteps = new ArrayList<>();

        public boolean hasWorkAnchor()
        {
            return workAnchorX > 0 && workAnchorY > 0;
        }

        public boolean hasBankAnchor()
        {
            return bankAnchorX > 0 && bankAnchorY > 0;
        }
    }

    public static final class Rhythm
    {
        public int meanReactionMs = 420;
        public int stdReactionMs = 155;
        public int meanBankDelayMs = 340;
        public double offscreenParkChance = 0.55;
        public int preferredCameraPitch = 280;
        public int preferredCameraScale = 520;
        public String primarySkill = "";
        public int tileJitterRadius = 2;
        public boolean randomizeDropOrder = true;
        public boolean coordinateBreakHandler = true;
    }

    public static final class Step
    {
        public String id = "";
        public boolean enabled = true;
        public String type = "WAIT";
        public String label = "";
        public String sourceTag = "RECORDED";

        public int targetId = -1;
        public String targetName = "";
        public String action = "";

        public int secondaryItemId = -1;
        public String secondaryItemName = "";
        public List<String> keepItemNames = new ArrayList<>();

        public String inventorySetupName = "";
        public boolean reloadInventorySetupAtBank = false;
        public String bankLocationName = "NEAREST";
        public String presetLocationName = "";
        public String withdrawRecipe = "";
        public String lootItemNames = "";
        public int minLootGeValue = 2000;
        public boolean buryLootedBones = false;
        public String potionType = "ANTIFIRE";
        public String teleportTarget = "";
        public String teleportAction = "";
        public int maxPlayersNearby = 3;
        public boolean powerDrop = false;

        public int quantity = 1;
        public boolean toggleOn = true;

        public int worldX = -1;
        public int worldY = -1;
        public int worldPlane = 0;
        public int searchRadius = 15;
        public int walkTolerance = 2;

        public int widgetGroup = -1;
        public int widgetChild = -1;
        public int widgetIndex = -1;
        public String dialogueText = "";
        public boolean drainsDialogue = false;
        public List<String> dialogueOptions = new ArrayList<>();
        public String spellName = "";
        public String prayerName = "";

        public String waitCondition = "NONE";
        public String conditionItemName = "";
        public int conditionItemId = -1;
        public int repeatCount = 1;
        public String expectedGainedItem = "";
        public String expectedEquippedItem = "";
        public int expectedPostX = -1;
        public int expectedPostY = -1;
        public int expectedPostPlane = -1;
        public int timeoutMs = 12000;
        public int delayAfterMs = 450;

        public boolean hasWorldAnchor()
        {
            return worldX > 0 && worldY > 0;
        }

        public String displayLabel()
        {
            if (label != null && !label.trim().isEmpty())
            {
                return label.trim();
            }
            return type == null ? "Step" : type;
        }
    }
}
