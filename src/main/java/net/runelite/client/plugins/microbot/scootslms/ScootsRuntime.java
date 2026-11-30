package net.runelite.client.plugins.microbot.scootslms;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Installs only the bundled controller sources; never imports developer runtime data. */
final class ScootsRuntime {
    private static final String RESOURCES = "/net/runelite/client/plugins/microbot/scootslms/controller/";

    static Path root() {
        String configured = System.getProperty("scoots.lms.project");
        return configured == null || configured.isBlank()
                ? Paths.get(System.getProperty("user.home"), ".microbot", "scoots-lms", ScootsLMSPlugin.version)
                : Paths.get(configured).toAbsolutePath().normalize();
    }

    static void prepare(Path root) throws Exception {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"))
            throw new IOException("Scoots LMS currently requires Windows and Python 3.10 or newer.");
        installController(root);
    }

    static void installController(Path root) throws Exception {
        Path controller = root.resolve("controller");
        Files.createDirectories(controller);
        try (InputStream manifest = ScootsRuntime.class.getResourceAsStream(RESOURCES + "manifest.txt")) {
            if (manifest == null) throw new IOException("Scoots LMS controller manifest is missing");
            for (String line : new String(manifest.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank()) continue;
                String[] fields = line.split(" ", -1);
                if (fields.length != 2 || !fields[0].matches("[a-z_]+\\.py") || !fields[1].matches("[a-f0-9]{64}"))
                    throw new IOException("Invalid bundled controller entry");
                try (InputStream input = ScootsRuntime.class.getResourceAsStream(RESOURCES + fields[0])) {
                    if (input == null) throw new IOException("Missing bundled controller source: " + fields[0]);
                    byte[] bytes = input.readAllBytes();
                    if (!sha256(bytes).equals(fields[1])) throw new IOException("Bundled controller checksum mismatch");
                    Path target = controller.resolve(fields[0]);
                    if (Files.isSymbolicLink(target)) throw new IOException("Controller source must not be a symbolic link");
                    if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), bytes)) continue;
                    Path temp = Files.createTempFile(controller, "controller-", ".tmp");
                    try {
                        Files.write(temp, bytes);
                        try { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                        catch (AtomicMoveNotSupportedException exception) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
                    } finally { Files.deleteIfExists(temp); }
                }
            }
        }
    }

    static String sha256(byte[] bytes) throws Exception {
        StringBuilder result = new StringBuilder();
        for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) result.append(String.format("%02x", value & 255));
        return result.toString();
    }

    static List<String> python(Path root) throws Exception {
        List<Path> candidates = new ArrayList<>();
        String override = System.getProperty("scoots.lms.python");
        if (override != null && !override.isBlank()) candidates.add(Paths.get(override));
        else {
            candidates.add(root.resolve(".venv/Scripts/python.exe"));
            String local = System.getenv("LOCALAPPDATA");
            if (local != null) {
                Path installs = Paths.get(local, "Programs", "Python");
                if (Files.isDirectory(installs)) try (var children = Files.list(installs)) {
                    children.sorted(Comparator.reverseOrder()).forEach(path -> candidates.add(path.resolve("python.exe")));
                }
            }
            String path = System.getenv("PATH");
            if (path != null) for (String folder : path.split(java.io.File.pathSeparator)) {
                if (folder.isBlank() || folder.toLowerCase(Locale.ROOT).contains("windowsapps")) continue;
                candidates.add(Paths.get(folder).resolve("python.exe"));
                candidates.add(Paths.get(folder).resolve("py.exe"));
            }
        }
        int probes = 0;
        for (Path candidate : new LinkedHashSet<>(candidates)) {
            if (!Files.isRegularFile(candidate) || ++probes > 4) continue;
            List<String> command = new ArrayList<>(); command.add(candidate.toAbsolutePath().toString());
            if (candidate.getFileName().toString().equalsIgnoreCase("py.exe")) command.add("-3");
            List<String> probe = new ArrayList<>(command);
            probe.addAll(List.of("-I", "-c", "import sys;raise SystemExit(0 if sys.version_info >= (3,10) else 1)"));
            try {
                Process process = new ProcessBuilder(probe).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                if (!process.waitFor(3, TimeUnit.SECONDS)) { process.destroyForcibly(); continue; }
                if (process.exitValue() == 0) return command;
            } catch (IOException exception) { /* Try the next existing interpreter. */ }
        }
        throw new IOException("Scoots LMS needs Python 3.10+. Install Python from python.org, then restart Microbot. "
                + "Optional JVM override: -Dscoots.lms.python=C:/path/to/python.exe");
    }
}
