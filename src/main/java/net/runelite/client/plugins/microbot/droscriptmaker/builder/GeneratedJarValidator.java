package net.runelite.client.plugins.microbot.droscriptmaker.builder;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.util.CheckClassAdapter;

/**
 * Self-validator mirroring Microbot's LivePluginArtifact rules so every emitted JAR
 * is verified structurally before being handed to the user or sideloaded.
 */
public final class GeneratedJarValidator
{
    private GeneratedJarValidator()
    {
    }

    public static void validate(Path jarPath, String expectedPluginClass, ScriptBlueprint expectedBlueprint) throws IOException
    {
        Set<String> classes = new LinkedHashSet<>();
        List<String> descriptors = new ArrayList<>();
        boolean foundBlueprintJson = false;
        String pluginSuperClass = null;

        try (JarFile jar = new JarFile(jarPath.toFile()))
        {
            Manifest manifest = jar.getManifest();
            if (manifest == null)
            {
                throw new IOException("Generated JAR is missing META-INF/MANIFEST.MF.");
            }
            Attributes attrs = manifest.getMainAttributes();
            String declaredClass = attrs.getValue("Microbot-Plugin-Class");
            String declaredId = attrs.getValue("Microbot-Plugin-Id");
            if (!expectedPluginClass.equals(declaredClass))
            {
                throw new IOException("Manifest Microbot-Plugin-Class mismatch: " + declaredClass);
            }
            if (declaredId == null || !declaredId.matches("[A-Za-z0-9_.-]+"))
            {
                throw new IOException("Invalid Microbot-Plugin-Id in manifest: " + declaredId);
            }
            if (attrs.getValue(Attributes.Name.CLASS_PATH) != null)
            {
                throw new IOException("Manifest must not define Class-Path.");
            }

            for (JarEntry entry : Collections.list(jar.entries()))
            {
                String name = entry.getName();
                if (name.startsWith("META-INF/versions/"))
                {
                    throw new IOException("Multi-release entry forbidden by Microbot: " + name);
                }
                if (name.endsWith("/script-blueprint.json"))
                {
                    try (InputStream in = jar.getInputStream(entry);
                         InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
                    {
                        ScriptBlueprint parsed = new Gson().fromJson(reader, ScriptBlueprint.class);
                        if (parsed == null || parsed.enabledStepCount() == 0)
                        {
                            throw new IOException("Embedded script-blueprint.json has no enabled steps.");
                        }
                        foundBlueprintJson = true;
                    }
                    continue;
                }
                if (!name.endsWith(".class") || name.equals("module-info.class"))
                {
                    continue;
                }

                byte[] bytes;
                try (InputStream in = jar.getInputStream(entry))
                {
                    bytes = in.readAllBytes();
                }
                if (bytes.length < 8)
                {
                    throw new IOException("Malformed class file: " + name);
                }
                int major = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
                if (major > 55)
                {
                    throw new IOException("Class bytecode version " + major + " exceeds Java 11 (55): " + name);
                }

                ClassReader reader = new ClassReader(bytes);
                String className = reader.getClassName().replace('/', '.');
                if (!name.equals(reader.getClassName() + ".class") || !classes.add(className))
                {
                    throw new IOException("Duplicate or mismatched class entry: " + name);
                }
                if (isForbiddenSharedClass(className))
                {
                    throw new IOException("JAR bundles forbidden shared class: " + className);
                }
                if (className.equals(expectedPluginClass))
                {
                    pluginSuperClass = reader.getSuperName();
                }

                // Structural ASM verification + @PluginDescriptor discovery
                ClassVisitor verifier = new CheckClassAdapter(new ClassVisitor(Opcodes.ASM9)
                {
                    @Override
                    public AnnotationVisitor visitAnnotation(String descriptor, boolean visible)
                    {
                        if ("Lnet/runelite/client/plugins/PluginDescriptor;".equals(descriptor))
                        {
                            descriptors.add(className);
                        }
                        return null;
                    }
                }, false);
                reader.accept(verifier, 0);
            }
        }

        if (descriptors.size() != 1 || !expectedPluginClass.equals(descriptors.get(0)))
        {
            throw new IOException("Expected exactly 1 @PluginDescriptor (" + expectedPluginClass + "), found: " + descriptors);
        }
        if (!"net/runelite/client/plugins/Plugin".equals(pluginSuperClass))
        {
            throw new IOException("Plugin must directly extend net.runelite.client.plugins.Plugin, found: " + pluginSuperClass);
        }
        if (!foundBlueprintJson)
        {
            throw new IOException("Generated JAR is missing script-blueprint.json.");
        }
    }

    private static boolean isForbiddenSharedClass(String name)
    {
        return name.startsWith("java.")
                || name.startsWith("javax.")
                || name.startsWith("jdk.")
                || name.startsWith("sun.")
                || name.startsWith("net.runelite.api.")
                || name.startsWith("com.google.inject.")
                || name.startsWith("com.google.common.")
                || name.startsWith("org.slf4j.")
                || name.startsWith("okhttp3.");
    }
}
