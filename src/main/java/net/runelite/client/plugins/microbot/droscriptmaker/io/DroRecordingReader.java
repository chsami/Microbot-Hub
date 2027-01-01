package net.runelite.client.plugins.microbot.droscriptmaker.io;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Memory-efficient streaming JSONL / JSONL.GZ reader for [Dro] Recorder outputs.
 */
public final class DroRecordingReader
{
    private static final Logger log = LoggerFactory.getLogger(DroRecordingReader.class);
    private static final Pattern COLOR_TAG_PATTERN = Pattern.compile("<[^>]*>|@[a-zA-Z0-9_]+@");
    private static final Pattern QUEST_HELPER_INDEX_PREFIX = Pattern.compile("^\\[\\d+\\]\\s*");

    private DroRecordingReader()
    {
    }

    public static String stripTags(String text)
    {
        if (text == null)
        {
            return "";
        }
        return COLOR_TAG_PATTERN.matcher(text).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    public static String stripOptionPrefix(String text)
    {
        String clean = stripTags(text);
        return QUEST_HELPER_INDEX_PREFIX.matcher(clean).replaceFirst("").trim();
    }

    /**
     * Reads a [Dro] Recorder directory (containing events.jsonl(.gz) and/or session.jsonl(.gz))
     * or a direct .jsonl / .jsonl.gz file.
     */
    public static ParsedRecording read(Path recordingPath) throws IOException
    {
        if (recordingPath == null || !Files.exists(recordingPath))
        {
            throw new IOException("Recording path does not exist: " + recordingPath);
        }

        Path eventsFile = null;
        Path sessionFile = null;
        String name;

        if (Files.isDirectory(recordingPath))
        {
            name = recordingPath.getFileName().toString();
            eventsFile = findFirstExisting(recordingPath, "events.jsonl.gz", "events.jsonl");
            sessionFile = findFirstExisting(recordingPath, "session.jsonl.gz", "session.jsonl");
        }
        else
        {
            name = recordingPath.getFileName().toString();
            String lower = name.toLowerCase();
            if (lower.startsWith("events."))
            {
                eventsFile = recordingPath;
                Path sibling = findFirstExisting(recordingPath.getParent(), "session.jsonl.gz", "session.jsonl");
                sessionFile = sibling;
            }
            else
            {
                sessionFile = recordingPath;
                Path sibling = findFirstExisting(recordingPath.getParent(), "events.jsonl.gz", "events.jsonl");
                eventsFile = sibling;
            }
        }

        if (eventsFile == null && sessionFile == null)
        {
            throw new IOException("No events.jsonl(.gz) or session.jsonl(.gz) found in " + recordingPath);
        }

        ParsedRecording parsed = new ParsedRecording();
        parsed.sourcePath = recordingPath;
        parsed.sessionName = name;
        parsed.compressed = (eventsFile != null && eventsFile.toString().endsWith(".gz"))
                || (sessionFile != null && sessionFile.toString().endsWith(".gz"));

        Map<String, Integer> firstSkillXp = new HashMap<>();
        Map<String, Integer> lastSkillXp = new HashMap<>();

        // Prefer streaming discrete events from events.jsonl(.gz) when present (much smaller),
        // then augment with lightweight tick state snapshots from session.jsonl(.gz).
        if (eventsFile != null)
        {
            streamFile(eventsFile, parsed, true, false, firstSkillXp, lastSkillXp);
        }
        if (sessionFile != null)
        {
            boolean readEventsFromSession = (eventsFile == null);
            streamFile(sessionFile, parsed, readEventsFromSession, true, firstSkillXp, lastSkillXp);
        }

        for (Map.Entry<String, Integer> entry : lastSkillXp.entrySet())
        {
            int start = firstSkillXp.getOrDefault(entry.getKey(), entry.getValue());
            int gained = entry.getValue() - start;
            if (gained > 0)
            {
                parsed.skillXpGain.put(entry.getKey(), gained);
            }
        }

        return parsed;
    }

    private static void streamFile(
            Path file,
            ParsedRecording parsed,
            boolean collectDiscreteEvents,
            boolean collectTickSnapshots,
            Map<String, Integer> firstSkillXp,
            Map<String, Integer> lastSkillXp) throws IOException
    {
        boolean gzip = file.getFileName().toString().toLowerCase().endsWith(".gz");
        try (InputStream raw = Files.newInputStream(file);
             InputStream decoded = gzip ? new GZIPInputStream(raw, 65536) : raw;
             BufferedReader reader = new BufferedReader(new InputStreamReader(decoded, StandardCharsets.UTF_8), 65536))
        {
            String line;
            while (true)
            {
                try
                {
                    line = reader.readLine();
                }
                catch (EOFException | ZipException truncated)
                {
                    parsed.truncatedStream = true;
                    log.debug("Recovered truncated gzip stream at end of {}: {}", file.getFileName(), truncated.getMessage());
                    break;
                }
                if (line == null)
                {
                    break;
                }
                if (line.isEmpty())
                {
                    continue;
                }

                // Fast pre-filter before full JSON parsing to skip heavy mouse/scene/npc noise lines.
                String fastType = extractFastType(line);
                if (fastType == null)
                {
                    continue;
                }
                if ("mouse_exited_canvas".equals(fastType))
                {
                    if (collectDiscreteEvents)
                    {
                        parsed.mouseExitCount++;
                    }
                    continue;
                }
                if ("mouse_moved".equals(fastType) || "mouse_dragged".equals(fastType)
                        || "mouse_pressed".equals(fastType) || "mouse_released".equals(fastType)
                        || "mouse_entered_canvas".equals(fastType)
                        || "scene_snapshot".equals(fastType) || "npc_context".equals(fastType)
                        || "object_spawned".equals(fastType) || "object_despawned".equals(fastType)
                        || "npc_spawned".equals(fastType) || "npc_despawned".equals(fastType)
                        || "projectile_moved".equals(fastType) || "graphics_object_created".equals(fastType)
                        || "network_ping".equals(fastType) || "focus_changed".equals(fastType))
                {
                    continue;
                }
                if ("tick".equals(fastType) && !collectTickSnapshots)
                {
                    continue;
                }
                if (!"tick".equals(fastType) && !collectDiscreteEvents)
                {
                    continue;
                }

                JsonObject obj;
                try
                {
                    JsonElement el = new JsonParser().parse(line);
                    if (!el.isJsonObject())
                    {
                        continue;
                    }
                    obj = el.getAsJsonObject();
                }
                catch (RuntimeException malformed)
                {
                    parsed.truncatedStream = true;
                    continue;
                }

                long sessionMs = getLong(obj, "sessionMs", 0);
                if (sessionMs > parsed.durationMs)
                {
                    parsed.durationMs = sessionMs;
                }

                if ("tick".equals(fastType))
                {
                    parseTick(obj, parsed, firstSkillXp, lastSkillXp);
                }
                else
                {
                    parseDiscreteEvent(fastType, obj, parsed, firstSkillXp, lastSkillXp);
                }
            }
        }
        catch (EOFException | ZipException truncatedAtOpen)
        {
            parsed.truncatedStream = true;
            log.debug("Truncated gzip recording {}: {}", file.getFileName(), truncatedAtOpen.getMessage());
        }
    }

    private static void parseTick(
            JsonObject obj,
            ParsedRecording parsed,
            Map<String, Integer> firstSkillXp,
            Map<String, Integer> lastSkillXp)
    {
        RecordedTickState state = new RecordedTickState();
        state.tick = getInt(obj, "tick", -1);
        state.sessionMs = getLong(obj, "sessionMs", 0);

        JsonObject player = getObj(obj, "player");
        if (player != null)
        {
            JsonObject world = getObj(player, "world");
            if (world != null)
            {
                state.worldX = getInt(world, "x", -1);
                state.worldY = getInt(world, "y", -1);
                state.worldPlane = getInt(world, "plane", 0);
            }
            state.animation = getInt(player, "animation", -1);
            state.hp = getInt(player, "hp", -1);
            state.hpBase = getInt(player, "hpBase", -1);
            state.prayer = getInt(player, "prayer", -1);
            state.prayerBase = getInt(player, "prayerBase", -1);
            state.runEnergyPct = getDouble(player, "runEnergyPct", -1);

            JsonObject interacting = getObj(player, "interacting");
            if (interacting != null && "npc".equals(getString(interacting, "actorType", "")))
            {
                state.interactingWithNpc = true;
                state.interactingNpcName = stripTags(getString(interacting, "name", ""));
            }
        }

        JsonObject scene = getObj(obj, "scene");
        if (scene != null && getBool(scene, "instance", false))
        {
            state.instance = true;
            parsed.instanceTickCount++;
        }

        JsonObject activity = getObj(obj, "activity");
        if (activity != null)
        {
            JsonObject bag = getObj(activity, "lootingBagBank");
            if (bag != null && getBool(bag, "bankOpen", false))
            {
                state.bankOpen = true;
            }
        }

        JsonArray inv = getArray(obj, "inventory");
        if (inv != null)
        {
            readItemArray(inv, state.inventoryById, state.itemNamesById, parsed.itemNameCatalog);
            state.occupiedInventorySlots = inv.size();
            if (parsed.ticks.isEmpty())
            {
                parsed.startingInventoryIds.addAll(state.inventoryById.keySet());
            }
        }

        JsonArray eq = getArray(obj, "equipment");
        if (eq != null)
        {
            readItemArray(eq, state.equipmentById, state.equipmentNamesById, parsed.itemNameCatalog);
            if (parsed.ticks.isEmpty())
            {
                parsed.startingEquipmentIds.addAll(state.equipmentById.keySet());
            }
        }

        if (parsed.ticks.size() % 10 == 0)
        {
            JsonObject cam = getObj(obj, "camera");
            if (cam != null)
            {
                int pitch = getInt(cam, "pitch", -1);
                int scale = getInt(cam, "scale", -1);
                if (pitch >= 0) parsed.cameraPitches.add(pitch);
                if (scale > 0) parsed.cameraScales.add(scale);
            }
        }

        JsonObject skills = getObj(obj, "skills");
        if (skills != null)
        {
            for (Map.Entry<String, JsonElement> entry : skills.entrySet())
            {
                if (entry.getValue().isJsonArray())
                {
                    JsonArray arr = entry.getValue().getAsJsonArray();
                    if (arr.size() >= 3)
                    {
                        int xp = arr.get(2).getAsInt();
                        firstSkillXp.putIfAbsent(entry.getKey(), xp);
                        lastSkillXp.put(entry.getKey(), xp);
                    }
                }
            }
        }

        if (state.tick >= 0)
        {
            parsed.ticks.put(state.tick, state);
        }
    }

    private static void parseDiscreteEvent(
            String type,
            JsonObject obj,
            ParsedRecording parsed,
            Map<String, Integer> firstSkillXp,
            Map<String, Integer> lastSkillXp)
    {
        RecordedEvent event = new RecordedEvent();
        event.type = type;
        event.tick = getInt(obj, "tick", -1);
        event.sequence = getLong(obj, "sequence", -1);
        event.timestampMs = getLong(obj, "timestampMs", 0);
        event.sessionMs = getLong(obj, "sessionMs", 0);

        JsonObject player = getObj(obj, "player");
        if (player != null)
        {
            JsonObject world = getObj(player, "world");
            if (world != null)
            {
                event.playerWorldX = getInt(world, "x", -1);
                event.playerWorldY = getInt(world, "y", -1);
                event.playerWorldPlane = getInt(world, "plane", 0);
            }
            event.playerAnimation = getInt(player, "animation", -1);
        }

        switch (type)
        {
            case "session_start":
                parsed.hasSessionStart = true;
                parsed.recorderVersion = getString(obj, "recorderVersion", "");
                event.compressed = getBool(obj, "compressed", parsed.compressed);
                break;

            case "session_stop":
                parsed.hasSessionStop = true;
                event.droppedLines = getLong(obj, "droppedLines", 0);
                event.essentialRecordsLost = getLong(obj, "essentialRecordsLost", 0);
                parsed.droppedLines = Math.max(parsed.droppedLines, event.droppedLines);
                parsed.essentialRecordsLost = Math.max(parsed.essentialRecordsLost, event.essentialRecordsLost);
                break;

            case "recording_gap":
                long lost = getLong(obj, "count", getLong(obj, "droppedSincePrevious", 0));
                event.droppedLines = lost;
                parsed.droppedLines = Math.max(parsed.droppedLines, lost);
                if (getBool(obj, "essential", false))
                {
                    parsed.essentialRecordsLost += Math.max(1, lost);
                }
                break;

            case "menu_click":
                parsed.menuClickCount++;
                event.option = stripTags(getString(obj, "option", ""));
                event.target = getString(obj, "target", "");
                event.cleanTarget = stripTags(event.target);
                event.action = getString(obj, "action", "");
                event.identifier = getInt(obj, "identifier", -1);
                event.param0 = getInt(obj, "param0", -1);
                event.param1 = getInt(obj, "param1", -1);
                event.itemOp = getBool(obj, "itemOp", false);
                event.itemId = getInt(obj, "itemId", -1);
                event.itemOpIndex = getInt(obj, "itemOpIndex", -1);
                event.consumedAtCapture = getBool(obj, "consumedAtCapture", false);

                JsonObject resolved = getObj(obj, "resolvedTarget");
                if (resolved != null)
                {
                    event.resolvedId = getInt(resolved, "id", -1);
                    event.resolvedName = stripTags(getString(resolved, "itemName", ""));
                    event.resolvedWidgetId = getInt(resolved, "widgetId", -1);
                    event.resolvedWidgetIndex = getInt(resolved, "widgetIndex", -1);
                    event.resolvedSlot = getInt(resolved, "slot", -1);
                    if (event.itemId <= 0)
                    {
                        event.itemId = getInt(resolved, "itemId", -1);
                    }
                    JsonObject rWorld = getObj(resolved, "world");
                    if (rWorld != null)
                    {
                        event.targetWorldX = getInt(rWorld, "x", -1);
                        event.targetWorldY = getInt(rWorld, "y", -1);
                        event.targetWorldPlane = getInt(rWorld, "plane", 0);
                    }
                    JsonObject npc = getObj(resolved, "npc");
                    if (npc != null)
                    {
                        event.resolvedNpcId = getInt(npc, "id", -1);
                        event.resolvedNpcName = stripTags(getString(npc, "name", ""));
                        JsonObject nWorld = getObj(npc, "world");
                        if (nWorld == null)
                        {
                            nWorld = getObj(npc, "templateWorld");
                        }
                        if (nWorld != null && event.targetWorldX < 0)
                        {
                            event.targetWorldX = getInt(nWorld, "x", -1);
                            event.targetWorldY = getInt(nWorld, "y", -1);
                            event.targetWorldPlane = getInt(nWorld, "plane", 0);
                        }
                    }
                    JsonArray objects = getArray(resolved, "objects");
                    if (objects != null && objects.size() > 0 && objects.get(0).isJsonObject())
                    {
                        JsonObject firstObj = objects.get(0).getAsJsonObject();
                        event.resolvedObjectName = stripTags(getString(firstObj, "name", ""));
                        if (event.resolvedId <= 0)
                        {
                            event.resolvedId = getInt(firstObj, "id", -1);
                        }
                    }
                }
                if (event.itemId > 0 && !event.cleanTarget.isEmpty())
                {
                    String catalogName = extractMenuClickItemName(event.action, event.cleanTarget);
                    if (!catalogName.isEmpty())
                    {
                        parsed.itemNameCatalog.putIfAbsent(event.itemId, catalogName);
                    }
                }
                if (event.resolvedId > 0 && !event.resolvedName.isEmpty())
                {
                    parsed.itemNameCatalog.putIfAbsent(event.resolvedId, event.resolvedName);
                }
                break;

            case "item_container_changed":
                parsed.inventoryEventCount++;
                event.container = getString(obj, "container", "");
                JsonArray items = getArray(obj, "items");
                if (items != null)
                {
                    readItemArray(items, event.itemQuantities, event.itemNames, parsed.itemNameCatalog);
                    event.occupiedSlots = items.size();
                }
                break;

            case "dialogue_changed":
                JsonArray widgets = getArray(obj, "widgets");
                if (widgets != null)
                {
                    for (JsonElement el : widgets)
                    {
                        if (el.isJsonObject())
                        {
                            JsonObject wo = el.getAsJsonObject();
                            int wid = getInt(wo, "id", -1);
                            if (wid > 0 && event.dialogueGroupId < 0)
                            {
                                event.dialogueGroupId = wid >>> 16;
                            }
                            int idx = getInt(wo, "index", -1);
                            String txt = stripOptionPrefix(getString(wo, "text", ""));
                            if (!txt.isEmpty())
                            {
                                event.dialogueTexts.add(txt);
                                event.dialogueOptionIndices.add(idx);
                            }
                        }
                    }
                }
                break;

            case "prayer_state_changed":
                parsed.prayerTransitionCount++;
                readStringArray(getArray(obj, "activated"), event.activatedPrayers);
                readStringArray(getArray(obj, "deactivated"), event.deactivatedPrayers);
                break;

            case "stat_changed":
                event.skill = getString(obj, "skill", "");
                event.skillXp = getInt(obj, "xp", 0);
                event.skillLevel = getInt(obj, "level", 0);
                if (!event.skill.isEmpty() && event.skillXp > 0)
                {
                    firstSkillXp.putIfAbsent(event.skill, event.skillXp);
                    lastSkillXp.put(event.skill, event.skillXp);
                }
                break;

            case "game_message":
                event.message = stripTags(getString(obj, "message", ""));
                String lowerMsg = event.message.toLowerCase(java.util.Locale.ROOT);
                if (lowerMsg.contains("started a new quest:"))
                {
                    int colon = event.message.indexOf(':');
                    if (colon >= 0 && colon + 1 < event.message.length())
                    {
                        parsed.detectedQuestName = event.message.substring(colon + 1).trim();
                    }
                }
                else if (lowerMsg.contains("congratulations! quest complete")
                        || lowerMsg.contains("you have completed"))
                {
                    parsed.sawQuestComplete = true;
                }
                break;

            case "annotation":
                event.annotationLabel = getString(obj, "label", "");
                if ("MISTAKE".equalsIgnoreCase(event.annotationLabel))
                {
                    parsed.mistakeTicks.add(event.tick);
                }
                else if ("SAFESPOT".equalsIgnoreCase(event.annotationLabel)
                        || "IMPORTANT".equalsIgnoreCase(event.annotationLabel))
                {
                    parsed.anchorAnnotations.add(event);
                }
                break;

            case "animation_changed":
                JsonObject actor = getObj(obj, "actor");
                event.actorIsLocalPlayer = actor != null && "local_player".equals(getString(actor, "actorType", ""));
                event.animationId = getInt(obj, "animation", -1);
                if (!event.actorIsLocalPlayer)
                {
                    return; // Skip noisy NPC animations for script loop building
                }
                break;

            default:
                return;
        }

        parsed.events.add(event);
    }

    private static String extractMenuClickItemName(String action, String cleanTarget)
    {
        int arrow = cleanTarget.indexOf("->");
        if (arrow >= 0)
        {
            // On WIDGET_TARGET_ON_WIDGET ("Knife -> Oak logs"), itemId is the clicked destination item (right side).
            if ("WIDGET_TARGET_ON_WIDGET".equals(action))
            {
                return cleanTarget.substring(arrow + 2).trim();
            }
            return "";
        }
        return cleanTarget.trim();
    }

    private static void readItemArray(
            JsonArray items,
            Map<Integer, Integer> quantities,
            Map<Integer, String> names,
            Map<Integer, String> globalCatalog)
    {
        for (JsonElement el : items)
        {
            if (!el.isJsonObject())
            {
                continue;
            }
            JsonObject item = el.getAsJsonObject();
            int id = getInt(item, "id", -1);
            int qty = getInt(item, "quantity", 0);
            String name = stripTags(getString(item, "name", ""));
            if (id > 0 && qty > 0)
            {
                quantities.merge(id, qty, Integer::sum);
                if (!name.isEmpty())
                {
                    names.put(id, name);
                    globalCatalog.put(id, name);
                }
            }
        }
    }

    private static void readStringArray(JsonArray array, java.util.List<String> out)
    {
        if (array == null)
        {
            return;
        }
        for (JsonElement el : array)
        {
            if (el.isJsonPrimitive())
            {
                out.add(el.getAsString());
            }
        }
    }

    private static String extractFastType(String line)
    {
        int idx = line.indexOf("\"type\"");
        if (idx < 0 || idx > 64)
        {
            return null;
        }
        int colon = line.indexOf(':', idx + 6);
        if (colon < 0)
        {
            return null;
        }
        int q1 = line.indexOf('"', colon + 1);
        if (q1 < 0)
        {
            return null;
        }
        int q2 = line.indexOf('"', q1 + 1);
        if (q2 <= q1)
        {
            return null;
        }
        return line.substring(q1 + 1, q2);
    }

    static Path findFirstExisting(Path dir, String... filenames)
    {
        if (dir == null || !Files.isDirectory(dir))
        {
            return null;
        }
        for (String filename : filenames)
        {
            Path candidate = dir.resolve(filename);
            if (Files.isRegularFile(candidate))
            {
                return candidate;
            }
        }
        return null;
    }

    private static JsonObject getObj(JsonObject parent, String key)
    {
        JsonElement el = parent.get(key);
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static JsonArray getArray(JsonObject parent, String key)
    {
        JsonElement el = parent.get(key);
        return el != null && el.isJsonArray() ? el.getAsJsonArray() : null;
    }

    private static String getString(JsonObject parent, String key, String fallback)
    {
        JsonElement el = parent.get(key);
        return el != null && el.isJsonPrimitive() ? el.getAsString() : fallback;
    }

    private static int getInt(JsonObject parent, String key, int fallback)
    {
        JsonElement el = parent.get(key);
        if (el != null && el.isJsonPrimitive())
        {
            try
            {
                return el.getAsInt();
            }
            catch (NumberFormatException ignored)
            {
                return fallback;
            }
        }
        return fallback;
    }

    private static long getLong(JsonObject parent, String key, long fallback)
    {
        JsonElement el = parent.get(key);
        if (el != null && el.isJsonPrimitive())
        {
            try
            {
                return el.getAsLong();
            }
            catch (NumberFormatException ignored)
            {
                return fallback;
            }
        }
        return fallback;
    }

    private static double getDouble(JsonObject parent, String key, double fallback)
    {
        JsonElement el = parent.get(key);
        if (el != null && el.isJsonPrimitive())
        {
            try
            {
                return el.getAsDouble();
            }
            catch (NumberFormatException ignored)
            {
                return fallback;
            }
        }
        return fallback;
    }

    private static boolean getBool(JsonObject parent, String key, boolean fallback)
    {
        JsonElement el = parent.get(key);
        return el != null && el.isJsonPrimitive() ? el.getAsBoolean() : fallback;
    }
}
