package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

/**
 * One structured log line per meaningful event: {@code [AS] event=name key=value ...}, mirrored into the JSONL
 * recording. Fields that could identify the account are dropped and every free-text value goes through {@link #redact},
 * the one redaction policy the JSONL recording uses too, so a log can be shared.
 */
@Slf4j
public final class Events {
    static final String PREFIX = "[AS] event=";
    private static final Set<String> IDENTIFYING = Set.of("account", "rsn", "email", "token", "password", "pin", "user", "username",
            "name", "player", "login", "hash");
    private static final int MAX_VALUE = 160;
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+");
    /** "key: value" or "key=value" in free text: the value goes, up to the next comma or semicolon. */
    private static final Pattern IDENTITY_VALUE = Pattern.compile(
            "(?i)\\b(" + String.join("|", IDENTIFYING) + ")\\s*[:=]\\s*[^,;]+");
    /** Game messages that open with another player's name. */
    private static final Pattern PLAYER_LINE = Pattern.compile(
            "^.+? (is attacking you|wishes to trade with you|wishes to duel with you)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL = Pattern.compile("\\s*\\(level-\\d+\\)\\s*$");
    /** Lower-case names of players seen this session: the local player, clicked, interacting or chatting players. */
    private static final Set<String> PLAYERS = ConcurrentHashMap.newKeySet();
    private static volatile Pattern playerNames;

    private Events() {
    }

    /** {@code kv} alternates key and value; a null value reads "-". */
    public static void emit(String event, Object... kv) {
        Map<String, String> fields = fields(kv);
        log.info("{}", line(event, fields));
        LiveRecorder.event(event, fields);
    }

    static Map<String, String> fields(Object... kv) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String k = String.valueOf(kv[i]);
            if (IDENTIFYING.contains(k.toLowerCase(Locale.ENGLISH))) continue;
            out.put(k, clean(kv[i + 1]));
        }
        return out;
    }

    static String line(String event, Map<String, String> fields) {
        StringBuilder b = new StringBuilder(PREFIX).append(event);
        fields.forEach((k, v) -> b.append(' ').append(k).append('=').append(quote(v)));
        return b.toString();
    }

    /** A player's name to strip from all later text; a "(level-N)" suffix is dropped. */
    public static void player(String name) {
        String n = playerName(name);
        if (n.isEmpty() || !PLAYERS.add(n.toLowerCase(Locale.ENGLISH))) return;
        playerNames = namePattern(PLAYERS);
    }

    static String playerName(String name) {
        return name == null ? "" : LEVEL.matcher(name.replace(' ', ' ')).replaceAll("").trim();
    }

    /** The shared policy for any free text written to a log or the recording. */
    public static String redact(String text) {
        return redact(text, playerNames);
    }

    static String redact(String text, Pattern names) {
        if (text == null) return null;
        String out = EMAIL.matcher(text.replace(' ', ' ')).replaceAll("<email>");
        out = PLAYER_LINE.matcher(out).replaceAll("<player> $1");
        out = IDENTITY_VALUE.matcher(out).replaceAll("$1=<redacted>");
        return names == null ? out : names.matcher(out).replaceAll("<player>");
    }

    static Pattern namePattern(Collection<String> names) {
        if (names.isEmpty()) return null;
        return Pattern.compile("(?<!\\w)(" + names.stream().map(Pattern::quote).collect(Collectors.joining("|")) + ")(?!\\w)",
                Pattern.CASE_INSENSITIVE);
    }

    private static String clean(Object v) {
        if (v == null) return "-";
        String s = redact(String.valueOf(v)).replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "-";
        return s.length() > MAX_VALUE ? s.substring(0, MAX_VALUE) + "..." : s;
    }

    private static String quote(String v) {
        return v.indexOf(' ') < 0 && v.indexOf('"') < 0 ? v : '"' + v.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
