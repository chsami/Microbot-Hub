package net.runelite.client.plugins.microbot.droscriptmaker.io;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compact parsed representation of a single discrete event record from [Dro] Recorder.
 */
public class RecordedEvent
{
    public String type = "";
    public int tick = -1;
    public long sequence = -1;
    public long timestampMs = 0;
    public long sessionMs = 0;

    // menu_click fields
    public String option = "";
    public String target = "";
    public String cleanTarget = "";
    public String action = "";
    public int identifier = -1;
    public int param0 = -1;
    public int param1 = -1;
    public boolean itemOp = false;
    public int itemId = -1;
    public int itemOpIndex = -1;
    public boolean consumedAtCapture = false;

    // Resolved menu target fields
    public int targetWorldX = -1;
    public int targetWorldY = -1;
    public int targetWorldPlane = 0;
    public int resolvedId = -1;
    public String resolvedName = "";
    public String resolvedObjectName = "";
    public int resolvedNpcId = -1;
    public String resolvedNpcName = "";
    public int resolvedWidgetId = -1;
    public int resolvedWidgetIndex = -1;
    public int resolvedSlot = -1;

    // Player context at time of event
    public int playerWorldX = -1;
    public int playerWorldY = -1;
    public int playerWorldPlane = 0;
    public int playerAnimation = -1;

    // item_container_changed fields
    public String container = "";
    public Map<Integer, Integer> itemQuantities = new LinkedHashMap<>();
    public Map<Integer, String> itemNames = new LinkedHashMap<>();
    public int occupiedSlots = 0;

    // dialogue_changed fields
    public int dialogueGroupId = -1;
    public List<String> dialogueTexts = new ArrayList<>();
    public List<Integer> dialogueOptionIndices = new ArrayList<>();

    // prayer_state_changed fields
    public List<String> activatedPrayers = new ArrayList<>();
    public List<String> deactivatedPrayers = new ArrayList<>();

    // stat_changed fields
    public String skill = "";
    public int skillXp = 0;
    public int skillLevel = 0;

    // game_message fields
    public String message = "";

    // annotation fields
    public String annotationLabel = "";

    // animation_changed fields
    public boolean actorIsLocalPlayer = false;
    public int animationId = -1;

    // session_stop / recording_gap fields
    public long droppedLines = 0;
    public long essentialRecordsLost = 0;
    public boolean compressed = false;

    public int widgetGroupId()
    {
        int raw = resolvedWidgetId > 0 ? resolvedWidgetId : param1;
        return raw > 0 ? (raw >>> 16) : -1;
    }

    public int widgetChildId()
    {
        int raw = resolvedWidgetId > 0 ? resolvedWidgetId : param1;
        return raw > 0 ? (raw & 0xFFFF) : -1;
    }
}
