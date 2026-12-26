package net.runelite.client.plugins.microbot.droscriptmaker.builder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.runelite.client.plugins.microbot.droscriptmaker.model.HumanizationLevel;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptConfigDefaults;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedPluginTemplate;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedWalkerCoordinator;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

/**
 * Pure-ASM9 Java 11 sideloadable Microbot plugin JAR builder (works on any JRE or JDK).
 * Relocates the full 3-phase runtime (EfficientWalker bridge, Humanizer, InventorySetup support,
 * DRO HUD overlay) into a unique package and synthesizes @PluginDescriptor + @ConfigGroup + defaults.
 */
public final class AsmPluginJarBuilder
{
    private static final String TEMPLATE_PKG_INTERNAL =
            "net/runelite/client/plugins/microbot/droscriptmaker/template/";
    private static final String TARGET_ROOT_INTERNAL =
            "net/runelite/client/plugins/microbot/generated/";

    public static final class BuildOutput
    {
        public final Path jarPath;
        public final String pluginId;
        public final String pluginClassName;
        public final String configGroup;
        public final int classCount;

        public BuildOutput(Path jarPath, String pluginId, String pluginClassName, String configGroup, int classCount)
        {
            this.jarPath = jarPath;
            this.pluginId = pluginId;
            this.pluginClassName = pluginClassName;
            this.configGroup = configGroup;
            this.classCount = classCount;
        }
    }

    private AsmPluginJarBuilder()
    {
    }

    public static Path resolveNonOverwritingJarPath(Path outputDir, ScriptBlueprint bp, boolean allowOverwrite)
    {
        String prefix = SlugUtil.toClassPrefix(bp.pluginName);
        String ver = SlugUtil.sanitizeVersion(bp.version);
        Path base = outputDir.resolve(prefix + "Plugin-" + ver + ".jar");
        if (allowOverwrite || !Files.exists(base))
        {
            return base;
        }
        for (int n = 2; n <= 999; n++)
        {
            Path candidate = outputDir.resolve(prefix + "Plugin-" + ver + "-" + n + ".jar");
            if (!Files.exists(candidate))
            {
                return candidate;
            }
        }
        return outputDir.resolve(prefix + "Plugin-" + ver + "-" + System.currentTimeMillis() + ".jar");
    }

    public static BuildOutput buildJar(ScriptBlueprint bp, Path outputJar, boolean includeReferenceSources) throws IOException
    {
        if (bp == null)
        {
            throw new IOException("Blueprint is null.");
        }
        if (bp.enabledStepCount() == 0)
        {
            throw new IOException("Cannot build a plugin JAR with zero enabled steps.");
        }

        String slug = SlugUtil.toPackageSlug(bp.pluginName);
        String prefix = SlugUtil.toClassPrefix(bp.pluginName);
        String version = SlugUtil.sanitizeVersion(bp.version);
        String targetPkgInternal = TARGET_ROOT_INTERNAL + slug + "/";
        String targetPluginInternal = targetPkgInternal + prefix + "Plugin";
        String targetConfigInternal = targetPkgInternal + prefix + "Config";
        String targetOverlayStyleInternal = targetPkgInternal + "GeneratedOverlayStyle";
        String targetHumanizationInternal = targetPkgInternal + "GeneratedHumanizationLevel";
        String pluginClassName = targetPluginInternal.replace('/', '.');
        String configGroup = "sm_" + slug;

        Map<String, byte[]> templateClasses = discoverTemplateClassBytes();
        if (templateClasses.isEmpty())
        {
            throw new IOException("No template runtime classes found for JAR generation.");
        }

        Map<String, String> remap = new LinkedHashMap<>();
        for (String oldInternal : templateClasses.keySet())
        {
            String simple = oldInternal.substring(TEMPLATE_PKG_INTERNAL.length());
            remap.put(oldInternal, targetPkgInternal + remapSimpleName(simple, prefix));
        }

        SimpleRemapper remapper = new SimpleRemapper(remap);

        Manifest manifest = new Manifest();
        Attributes main = manifest.getMainAttributes();
        main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        main.putValue("Microbot-Plugin-Id", pluginClassName);
        main.putValue("Microbot-Plugin-Class", pluginClassName);
        main.putValue("Implementation-Title", prefix + "Plugin");
        main.putValue("Implementation-Version", version);
        main.putValue("Built-By", "Dro-Script-Maker");

        Files.createDirectories(outputJar.toAbsolutePath().getParent());
        Path tempJar = Files.createTempFile(outputJar.toAbsolutePath().getParent(), ".sm-build-", ".jar.tmp");

        int writtenClasses = 0;
        try
        {
            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(tempJar), manifest))
            {
                for (Map.Entry<String, byte[]> entry : templateClasses.entrySet())
                {
                    String oldInternal = entry.getKey();
                    String newInternal = remap.get(oldInternal);
                    byte[] transformed = transformClass(
                            entry.getValue(),
                            remapper,
                            newInternal,
                            targetPluginInternal,
                            targetConfigInternal,
                            targetOverlayStyleInternal,
                            targetHumanizationInternal,
                            configGroup,
                            bp,
                            version);

                    JarEntry je = new JarEntry(newInternal + ".class");
                    je.setTime(0L);
                    jos.putNextEntry(je);
                    jos.write(transformed);
                    jos.closeEntry();
                    writtenClasses++;
                }

                Gson gson = new GsonBuilder().setPrettyPrinting().create();
                byte[] blueprintBytes = gson.toJson(bp).getBytes(StandardCharsets.UTF_8);
                JarEntry bpEntry = new JarEntry(targetPkgInternal + "script-blueprint.json");
                bpEntry.setTime(0L);
                jos.putNextEntry(bpEntry);
                jos.write(blueprintBytes);
                jos.closeEntry();

                if (includeReferenceSources)
                {
                    Map<String, String> sources = JavaSourceGenerator.generateAll(bp);
                    for (Map.Entry<String, String> src : sources.entrySet())
                    {
                        JarEntry srcEntry = new JarEntry("sources/" + src.getKey());
                        srcEntry.setTime(0L);
                        jos.putNextEntry(srcEntry);
                        jos.write(src.getValue().getBytes(StandardCharsets.UTF_8));
                        jos.closeEntry();
                    }
                }
            }

            GeneratedJarValidator.validate(tempJar, pluginClassName, bp);
            Files.move(tempJar, outputJar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        finally
        {
            Files.deleteIfExists(tempJar);
        }

        return new BuildOutput(outputJar, pluginClassName, pluginClassName, configGroup, writtenClasses);
    }

    public static Path exportJavaSources(ScriptBlueprint bp, Path rootDir) throws IOException
    {
        String slug = SlugUtil.toPackageSlug(bp.pluginName);
        Path dir = rootDir.resolve(slug);
        Files.createDirectories(dir);
        Map<String, String> sources = JavaSourceGenerator.generateAll(bp);
        for (Map.Entry<String, String> entry : sources.entrySet())
        {
            Files.writeString(dir.resolve(entry.getKey()), entry.getValue(), StandardCharsets.UTF_8);
        }
        return dir;
    }

    private static String remapSimpleName(String simple, String prefix)
    {
        if (simple.equals("GeneratedPluginTemplate") || simple.startsWith("GeneratedPluginTemplate$"))
        {
            return prefix + "Plugin" + simple.substring("GeneratedPluginTemplate".length());
        }
        if (simple.equals("GeneratedConfigTemplate") || simple.startsWith("GeneratedConfigTemplate$"))
        {
            return prefix + "Config" + simple.substring("GeneratedConfigTemplate".length());
        }
        if (simple.equals("GeneratedScriptTemplate") || simple.startsWith("GeneratedScriptTemplate$"))
        {
            return prefix + "Script" + simple.substring("GeneratedScriptTemplate".length());
        }
        if (simple.equals("GeneratedOverlayTemplate") || simple.startsWith("GeneratedOverlayTemplate$"))
        {
            return prefix + "Overlay" + simple.substring("GeneratedOverlayTemplate".length());
        }
        if (simple.equals("GeneratedTileOverlayTemplate") || simple.startsWith("GeneratedTileOverlayTemplate$"))
        {
            return prefix + "TileOverlay" + simple.substring("GeneratedTileOverlayTemplate".length());
        }
        return simple;
    }

    private static byte[] transformClass(
            byte[] originalBytes,
            SimpleRemapper remapper,
            String newInternalName,
            String targetPluginInternal,
            String targetConfigInternal,
            String targetOverlayStyleInternal,
            String targetHumanizationInternal,
            String configGroup,
            ScriptBlueprint bp,
            String version)
    {
        ClassReader reader = new ClassReader(originalBytes);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        ClassVisitor targetVisitor = writer;

        if (newInternalName.equals(targetPluginInternal))
        {
            targetVisitor = new PluginDescriptorInjector(targetVisitor, bp, version);
        }
        else if (newInternalName.equals(targetConfigInternal))
        {
            targetVisitor = new ConfigSynthesizer(
                    targetVisitor,
                    configGroup,
                    bp,
                    targetOverlayStyleInternal,
                    targetHumanizationInternal);
        }

        ClassRemapper classRemapper = new ClassRemapper(targetVisitor, remapper);
        reader.accept(classRemapper, ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static final class PluginDescriptorInjector extends ClassVisitor
    {
        private final ScriptBlueprint bp;
        private final String version;

        PluginDescriptorInjector(ClassVisitor cv, ScriptBlueprint bp, String version)
        {
            super(Opcodes.ASM9, cv);
            this.bp = bp;
            this.version = version;
        }

        @Override
        public void visit(int versionCode, int access, String name, String signature, String superName, String[] interfaces)
        {
            super.visit(Opcodes.V11, access, name, signature, superName, interfaces);
            AnnotationVisitor av = super.visitAnnotation("Lnet/runelite/client/plugins/PluginDescriptor;", true);
            av.visit("name", bp.fullDisplayName());
            av.visit("description", bp.description == null ? "" : bp.description);
            av.visit("version", version);
            av.visit("minClientVersion", bp.minClientVersion == null || bp.minClientVersion.isEmpty() ? "2.6.80" : bp.minClientVersion);
            av.visit("enabledByDefault", Boolean.FALSE);
            av.visit("isExternal", Boolean.TRUE);

            AnnotationVisitor authorsAv = av.visitArray("authors");
            authorsAv.visit(null, bp.author == null || bp.author.trim().isEmpty() ? "droplugins" : bp.author.trim());
            authorsAv.visitEnd();

            AnnotationVisitor tagsAv = av.visitArray("tags");
            List<String> tags = bp.tags == null || bp.tags.isEmpty() ? List.of("dro", "scriptmaker") : bp.tags;
            for (String tag : tags)
            {
                if (tag != null && !tag.trim().isEmpty())
                {
                    tagsAv.visit(null, tag.trim());
                }
            }
            tagsAv.visitEnd();
            av.visitEnd();
        }
    }

    private static final class ConfigSynthesizer extends ClassVisitor
    {
        private final String configGroup;
        private final ScriptBlueprint bp;
        private final String overlayStyleInternal;
        private final String humanizationInternal;

        ConfigSynthesizer(
                ClassVisitor cv,
                String configGroup,
                ScriptBlueprint bp,
                String overlayStyleInternal,
                String humanizationInternal)
        {
            super(Opcodes.ASM9, cv);
            this.configGroup = configGroup;
            this.bp = bp;
            this.overlayStyleInternal = overlayStyleInternal;
            this.humanizationInternal = humanizationInternal;
        }

        @Override
        public void visit(int versionCode, int access, String name, String signature, String superName, String[] interfaces)
        {
            super.visit(Opcodes.V11, access, name, signature, superName, interfaces);

            AnnotationVisitor groupAv = super.visitAnnotation("Lnet/runelite/client/config/ConfigGroup;", true);
            groupAv.visit("value", configGroup);
            groupAv.visitEnd();

            String skillsNote = (bp.trackedSkills == null || bp.trackedSkills.isEmpty())
                    ? ""
                    : "<br>Tracked skills: " + String.join(", ", bp.trackedSkills);
            String infoHtml = "<b>" + escapeHtml(bp.fullDisplayName()) + "</b><br>"
                    + escapeHtml(bp.description)
                    + "<br><br>Steps: " + bp.enabledStepCount()
                    + skillsNote
                    + "<br>Uses [Dro] Efficient Walker &amp; NaturalMouse automatically."
                    + "<br>Generated by [Dro] Script Maker.";

            AnnotationVisitor infoAv = super.visitAnnotation("Lnet/runelite/client/config/ConfigInformation;", true);
            infoAv.visit("value", infoHtml);
            infoAv.visitEnd();
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions)
        {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            ScriptConfigDefaults d = bp.defaults == null ? new ScriptConfigDefaults() : bp.defaults;

            if ("useInventorySetup".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.useInventorySetup ? 1 : 0);
            }
            if ("inventorySetupFallback".equals(name) && "()Ljava/lang/String;".equals(descriptor))
            {
                return new ReturnStringRewriter(mv, d.inventorySetupName == null ? "" : d.inventorySetupName);
            }
            if ("useNearestBank".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.useNearestBank ? 1 : 0);
            }
            if ("bankLocation".equals(name) && "()Lnet/runelite/client/plugins/microbot/util/bank/enums/BankLocation;".equals(descriptor))
            {
                BankLocation parsed = GeneratedWalkerCoordinator.parseBankLocation(d.bankLocationName);
                BankLocation resolved = parsed == null ? BankLocation.GRAND_EXCHANGE : parsed;
                return new ReturnEnumRewriter(mv,
                        "net/runelite/client/plugins/microbot/util/bank/enums/BankLocation",
                        resolved.name());
            }
            if ("useEfficientWalker".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.useEfficientWalker ? 1 : 0);
            }
            if ("loopLimit".equals(name) && "()I".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, Math.max(0, d.loopLimit));
            }
            if ("stopOnMissingSupplies".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.stopOnMissingSupplies ? 1 : 0);
            }
            if ("enableAutoEat".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.enableAutoEat ? 1 : 0);
            }
            if ("foodName".equals(name) && "()Ljava/lang/String;".equals(descriptor))
            {
                return new ReturnStringRewriter(mv, d.foodName == null ? "" : d.foodName);
            }
            if ("eatAtHpPercent".equals(name) && "()I".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, Math.max(10, Math.min(95, d.eatAtHpPercent)));
            }
            if ("enableAutoPotions".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.enableAutoPotions ? 1 : 0);
            }
            if ("enableAutoPrayer".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.enableAutoPrayer ? 1 : 0);
            }
            if ("prayerPotionName".equals(name) && "()Ljava/lang/String;".equals(descriptor))
            {
                return new ReturnStringRewriter(mv, d.prayerPotionName == null ? "" : d.prayerPotionName);
            }
            if ("drinkPrayerAtPercent".equals(name) && "()I".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, Math.max(5, Math.min(90, d.drinkPrayerAtPercent)));
            }
            if ("lootItemNames".equals(name) && "()Ljava/lang/String;".equals(descriptor))
            {
                return new ReturnStringRewriter(mv, d.lootItemNames == null ? "" : d.lootItemNames);
            }
            if ("minLootGeValue".equals(name) && "()I".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, Math.max(0, d.minLootGeValue));
            }
            if ("humanLikeBehavior".equals(name) && "()Z".equals(descriptor))
            {
                boolean enabled = d.humanizationLevel != HumanizationLevel.OFF;
                return new ReturnIntRewriter(mv, enabled ? 1 : 0);
            }
            if ("showOverlay".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.showOverlay ? 1 : 0);
            }
            if ("overlayStyle".equals(name))
            {
                OverlayStyle style = d.overlayStyle == null ? OverlayStyle.DRO_BRASS : d.overlayStyle;
                return new ReturnEnumRewriter(mv, overlayStyleInternal, style.name());
            }
            if ("showTargetTileOverlay".equals(name) && "()Z".equals(descriptor))
            {
                return new ReturnIntRewriter(mv, d.showTargetTileOverlay ? 1 : 0);
            }
            return mv;
        }
    }

    private abstract static class ReplaceBodyMethodVisitor extends MethodVisitor
    {
        protected final MethodVisitor target;

        ReplaceBodyMethodVisitor(MethodVisitor target)
        {
            super(Opcodes.ASM9, null);
            this.target = target;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible)
        {
            return target.visitAnnotation(descriptor, visible);
        }

        @Override
        public void visitEnd()
        {
            target.visitCode();
            emitBody(target);
            target.visitMaxs(1, 1);
            target.visitEnd();
        }

        protected abstract void emitBody(MethodVisitor mv);
    }

    private static final class ReturnIntRewriter extends ReplaceBodyMethodVisitor
    {
        private final int value;

        ReturnIntRewriter(MethodVisitor target, int value)
        {
            super(target);
            this.value = value;
        }

        @Override
        protected void emitBody(MethodVisitor mv)
        {
            if (value >= -1 && value <= 5) mv.visitInsn(Opcodes.ICONST_0 + value);
            else if (value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) mv.visitIntInsn(Opcodes.BIPUSH, value);
            else if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) mv.visitIntInsn(Opcodes.SIPUSH, value);
            else mv.visitLdcInsn(value);
            mv.visitInsn(Opcodes.IRETURN);
        }
    }

    private static final class ReturnStringRewriter extends ReplaceBodyMethodVisitor
    {
        private final String value;

        ReturnStringRewriter(MethodVisitor target, String value)
        {
            super(target);
            this.value = value;
        }

        @Override
        protected void emitBody(MethodVisitor mv)
        {
            mv.visitLdcInsn(value);
            mv.visitInsn(Opcodes.ARETURN);
        }
    }

    private static final class ReturnEnumRewriter extends ReplaceBodyMethodVisitor
    {
        private final String enumOwnerInternal;
        private final String enumConstant;

        ReturnEnumRewriter(MethodVisitor target, String enumOwnerInternal, String enumConstant)
        {
            super(target);
            this.enumOwnerInternal = enumOwnerInternal;
            this.enumConstant = enumConstant;
        }

        @Override
        protected void emitBody(MethodVisitor mv)
        {
            mv.visitFieldInsn(Opcodes.GETSTATIC, enumOwnerInternal, enumConstant, "L" + enumOwnerInternal + ";");
            mv.visitInsn(Opcodes.ARETURN);
        }
    }

    static Map<String, byte[]> discoverTemplateClassBytes() throws IOException
    {
        Map<String, byte[]> result = new LinkedHashMap<>();
        URL anchor = GeneratedPluginTemplate.class.getResource("GeneratedPluginTemplate.class");
        if (anchor == null)
        {
            throw new IOException("Cannot locate template runtime bytecode resource.");
        }

        if ("jar".equalsIgnoreCase(anchor.getProtocol()))
        {
            JarURLConnection conn = (JarURLConnection) anchor.openConnection();
            JarFile jarFile = conn.getJarFile();
            Enumeration<JarEntry> entries = jarFile.entries();
            List<JarEntry> sorted = Collections.list(entries);
            sorted.sort((a, b) -> a.getName().compareTo(b.getName()));
            for (JarEntry entry : sorted)
            {
                String name = entry.getName();
                if (name.startsWith(TEMPLATE_PKG_INTERNAL) && name.endsWith(".class") && !entry.isDirectory())
                {
                    String internal = name.substring(0, name.length() - ".class".length());
                    try (InputStream in = jarFile.getInputStream(entry))
                    {
                        result.put(internal, in.readAllBytes());
                    }
                }
            }
        }
        else if ("file".equalsIgnoreCase(anchor.getProtocol()))
        {
            try
            {
                Path templateDir = Path.of(anchor.toURI()).getParent();
                try (Stream<Path> walk = Files.list(templateDir))
                {
                    List<Path> classFiles = walk
                            .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".class"))
                            .sorted()
                            .collect(Collectors.toList());
                    for (Path file : classFiles)
                    {
                        String fname = file.getFileName().toString();
                        String internal = TEMPLATE_PKG_INTERNAL + fname.substring(0, fname.length() - ".class".length());
                        result.put(internal, Files.readAllBytes(file));
                    }
                }
            }
            catch (URISyntaxException e)
            {
                throw new IOException("Invalid file URI for template classes", e);
            }
        }
        else
        {
            throw new IOException("Unsupported class resource protocol: " + anchor.getProtocol());
        }
        return result;
    }

    private static String escapeHtml(String text)
    {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
