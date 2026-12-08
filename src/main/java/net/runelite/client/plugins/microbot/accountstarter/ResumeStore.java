package net.runelite.client.plugins.microbot.accountstarter;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;

@Slf4j
public final class ResumeStore {
    private static final Gson GSON = new Gson();

    private final Path dir;
    private boolean warned;

    public ResumeStore(Path dir) {
        this.dir = dir;
    }

    public ResumeState load(String accountKey) {
        Path file = file(accountKey);
        if (!Files.exists(file)) {
            return new ResumeState();
        }
        String text;
        try {
            text = Files.readString(file);
        } catch (IOException e) {
            // unreadable is not corrupt (a lock, a permission): leave the file for the next start
            warnOnce("Account Starter: resume file unreadable ({}), starting fresh", e.getClass().getSimpleName());
            return new ResumeState();
        }
        try {
            JsonObject json = GSON.fromJson(text, JsonObject.class);
            ResumeState s = json == null ? null : GSON.fromJson(json, ResumeState.class);
            if (s != null) {
                // a new state starts at VERSION; a file from before versioning has no field and is version 0
                if (!json.has("version")) s.setVersion(0);
                return validated(s);
            }
        } catch (RuntimeException corrupt) {
        }
        setAside(file);
        return new ResumeState();
    }

    /** Values a hand edit or an older build could leave out of range read as their defaults. */
    static ResumeState validated(ResumeState s) {
        if (s.getCoinsSpent() < 0) s.setCoinsSpent(0);
        if (s.getMudfootStep() < 0) s.setMudfootStep(0);
        if (s.getHarlanClaimMs() < 0) s.setHarlanClaimMs(0);
        if (s.getCurrentTask() != null && !isEnumName(ApTask.class, s.getCurrentTask())
                && !isEnumName(Decision.Kind.class, s.getCurrentTask())) {
            s.setCurrentTask(null);
        }
        return s;
    }

    private static <E extends Enum<E>> boolean isEnumName(Class<E> type, String name) {
        return Arrays.stream(type.getEnumConstants()).anyMatch(e -> e.name().equals(name));
    }

    /** Kept beside the new one, like AccountPersonality does, so a bad file is never lost silently. */
    private void setAside(Path file) {
        Path aside = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
        try {
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            warnOnce("Account Starter: resume file was corrupt; kept it as {} and started fresh", aside.getFileName());
        } catch (IOException e) {
            warnOnce("Account Starter: resume file was corrupt and could not be set aside ({}); starting fresh",
                    e.getClass().getSimpleName());
        }
    }

    private void warnOnce(String format, Object arg) {
        if (warned) return;
        warned = true;
        log.warn(format, arg);
    }

    /** All saves share one temp file, and an interrupt would close it mid-write. */
    public synchronized void save(String accountKey, ResumeState state) {
        boolean interrupted = Thread.interrupted();
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("resume-" + accountKey + ".json.tmp");
            JsonObject json = GSON.toJsonTree(state).getAsJsonObject();
            // a state loaded from an older file is written back in this build's format
            json.addProperty("version", ResumeState.VERSION);
            Files.writeString(tmp, GSON.toJson(json));
            try {
                Files.move(tmp, file(accountKey), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file(accountKey), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Account Starter: could not save resume file: {}", e.getClass().getSimpleName());
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private Path file(String accountKey) {
        return dir.resolve("resume-" + accountKey + ".json");
    }
}
