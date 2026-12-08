package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;

/**
 * One structured log line per meaningful event: {@code [AS] event=name key=value ...}, mirrored into the JSONL
 * recording. Fields that could identify the account are dropped and email-shaped text is masked, so a log can be shared.
 */
@Slf4j
public final class Events {
    static final String PREFIX = "[AS] event=";
    private static final Set<String> IDENTIFYING = Set.of("account", "rsn", "email", "token", "password", "pin", "user", "username",
            "name", "player", "login", "hash");
    private static final int MAX_VALUE = 160;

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

    private static String clean(Object v) {
        if (v == null) return "-";
        String s = String.valueOf(v).replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.-]+", "<email>").replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "-";
        return s.length() > MAX_VALUE ? s.substring(0, MAX_VALUE) + "..." : s;
    }

    private static String quote(String v) {
        return v.indexOf(' ') < 0 && v.indexOf('"') < 0 ? v : '"' + v.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
