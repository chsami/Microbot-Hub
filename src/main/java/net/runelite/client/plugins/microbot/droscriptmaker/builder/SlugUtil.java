package net.runelite.client.plugins.microbot.droscriptmaker.builder;

import java.util.Locale;
import java.util.Set;

/**
 * Normalizes user-entered plugin names into valid Java package slugs, class prefixes, and JAR filenames.
 */
public final class SlugUtil
{
    private static final Set<String> JAVA_KEYWORDS = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
            "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
            "interface", "long", "native", "new", "package", "private", "protected", "public",
            "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null"
    );

    private SlugUtil()
    {
    }

    public static String toPackageSlug(String rawName)
    {
        String clean = rawName == null ? "" : rawName.replaceAll("<[^>]*>", "")
                .replaceAll("^\\[[^\\]]*]\\s*", "")
                .replaceAll("[^A-Za-z0-9]+", "")
                .toLowerCase(Locale.ROOT);
        if (clean.isEmpty())
        {
            clean = "recordedscript";
        }
        if (Character.isDigit(clean.charAt(0)))
        {
            clean = "s" + clean;
        }
        if (clean.length() > 32)
        {
            clean = clean.substring(0, 32);
        }
        if (JAVA_KEYWORDS.contains(clean))
        {
            clean = clean + "script";
        }
        return clean;
    }

    public static String toClassPrefix(String rawName)
    {
        String stripped = rawName == null ? "" : rawName.replaceAll("<[^>]*>", "")
                .replaceAll("^\\[[^\\]]*]\\s*", "");
        String[] tokens = stripped.split("[^A-Za-z0-9]+");
        StringBuilder sb = new StringBuilder();
        for (String tok : tokens)
        {
            if (tok.isEmpty())
            {
                continue;
            }
            sb.append(Character.toUpperCase(tok.charAt(0)));
            if (tok.length() > 1)
            {
                sb.append(tok.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        if (sb.length() == 0)
        {
            sb.append("RecordedScript");
        }
        if (Character.isDigit(sb.charAt(0)))
        {
            sb.insert(0, "Script");
        }
        String result = sb.toString();
        if (result.length() > 36)
        {
            result = result.substring(0, 36);
        }
        if (result.endsWith("Plugin"))
        {
            result = result.substring(0, result.length() - "Plugin".length());
            if (result.isEmpty())
            {
                result = "Recorded";
            }
        }
        return result;
    }

    public static String sanitizeVersion(String rawVersion)
    {
        String v = rawVersion == null ? "" : rawVersion.trim().replaceAll("[^0-9A-Za-z._-]", "");
        return v.isEmpty() ? "1.0.0" : v;
    }
}
