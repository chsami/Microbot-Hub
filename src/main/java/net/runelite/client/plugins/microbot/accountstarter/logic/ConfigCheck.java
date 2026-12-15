package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import lombok.Value;
import net.runelite.api.Skill;

/**
 * The start-time check of what the player set: errors stop the run before it does anything, notes only explain what the
 * settings will do. Pure: the script reads its config, calls {@link #check}, then logs and shows the result.
 */
public final class ConfigCheck {
    private ConfigCheck() {}

    @Value
    public static class Result {
        List<String> errors;
        List<String> notes;

        public boolean blocked() { return !errors.isEmpty(); }
    }

    public static Result check(Choices c, Preset preset, boolean questOnly, boolean doMudfoot, LampChoice lamp,
                               QuestLampChoice questLamp, boolean buyAtVarrockShops, int coinBudget) {
        List<String> errors = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        if (questOnly) {
            if (preset != Preset.EVERYTHING) notes.add("Quest only ignores Paths and skill settings");
            return new Result(errors, Collections.unmodifiableList(notes));
        }
        if (c.getChosen().isEmpty()) {
            errors.add("Choose skills: every skill is Off, nothing to do");
            return new Result(Collections.unmodifiableList(errors), notes);
        }
        if (doMudfoot) {
            String skip = Planner.questSkipReason(c);
            if (skip != null) notes.add(skip);
            if (protectedChoice(c, questLamp.skill())) {
                notes.add(lampNote("Quest lamps", questLamp.skill(), questLamp.resolve(c, Collections.emptyMap())));
            }
        }
        if (protectedChoice(c, lamp.skill())) {
            notes.add(lampNote("Lamp of the Gatherer", lamp.skill(), lamp.resolve(c, Collections.emptyMap())));
        }
        // no note for shops on with Spending limit 0: that is the default, and it buys nothing (README says so)
        return new Result(errors, Collections.unmodifiableList(notes));
    }

    private static boolean protectedChoice(Choices c, Skill skill) {
        return skill != null && c.getProtectedSkills().contains(skill);
    }

    private static String lampNote(String setting, Skill asked, Optional<Skill> instead) {
        return setting + ": " + asked.getName() + " is Off" + (instead.isPresent() ? ", so they go to " + instead.get().getName() : ", so they stay unused");
    }
}
