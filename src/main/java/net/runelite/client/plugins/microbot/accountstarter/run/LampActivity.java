package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.Random;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

@Slf4j
public final class LampActivity implements Activity {
    private final int lampId;
    private final String lampName;
    private final Function<Map<Skill, Integer>, Optional<Skill>> pick;
    private boolean cleared;
    private static final int MAX_TRIES = 3;

    private final Choices choices;
    private final ApPace pace;
    private final Random random;
    private int tries;
    private int ticks;
    /** Set once this activity has clicked the skill itself: only then may an open confirmation be answered Yes. */
    private boolean selected;
    private static final int MAX_TICKS = 40;
    /** A confirmation is refused only when it names one of these but not ours. */
    private static final Skill[] LAMP_SKILLS = Skill.values();

    public LampActivity(Choices choices, int lampId, String lampName, Function<Map<Skill, Integer>, Optional<Skill>> pick,
                        ApPace pace, Random random) {
        this.lampId = lampId;
        this.lampName = lampName;
        this.pick = pick;
        this.choices = choices;
        this.pace = pace;
        this.random = random;
    }

    public int getLampId() {
        return lampId;
    }

    @Override
    public String describe() {
        return "Rubbing the " + lampName;
    }

    @Override
    public Outcome tick(AccountSnapshot s) {
        if (!cleared) {
            if (Rs2Bank.isOpen()) {
                Rs2Bank.closeBank();
                Global.sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
            }
            Dialogs.close();
            cleared = true;
        }
        if (Rs2Bank.isOpen()) {
            Rs2Bank.closeBank();
            Global.sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
            return Outcome.cont();
        }
        if (!Rs2Inventory.hasItem(lampId)) {
            return Outcome.done(lampName + " used");
        }
        Optional<Skill> skill = pick.apply(s.getLevels());
        if (!skill.isPresent() || choices.getProtectedSkills().contains(skill.get())) {
            return Outcome.unavailable("the " + lampName + " has no chosen skill to go to");
        }
        // paging and confirming take several ticks: only the rubs are limited, the ticks just bounded
        if (tries > MAX_TRIES || ++ticks > MAX_TICKS) {
            return Outcome.parked("could not use the " + lampName + "; last question: " + Rs2Dialogue.getQuestion());
        }
        String name = skill.get().getName();
        int carried = Rs2Inventory.count(lampId);
        // the skill can sit in the body text rather than the question, as the post-click check below assumes
        String open = preOpenAnswer(Rs2Dialogue.getQuestion() + " " + Rs2Dialogue.getDialogueText() + " " + boxText(), name, selected);
        boolean close = CLOSE.equals(open);
        if (open != null && confirmShown()) {
            // an open confirmation is only accepted when this activity picked the skill itself
            if (close) {
                Dialogs.close();
            } else {
                answer("Yes".equals(open));
            }
            selected = false;
            return Outcome.cont();
        }
        Global.sleep((int) pace.reactionMs(random));
        if (!xpWindowOpen() && !Rs2Dialogue.hasSelectAnOption()) {
            tries++;
            if (!Rs2Inventory.interact(lampId, "Rub")
                    || !Global.sleepUntil(() -> xpWindowOpen() || Rs2Dialogue.hasSelectAnOption(), 3000)) {
                log.info("Account Starter: lamp: no window after Rub");
                return Outcome.cont();
            }
            Global.sleep((int) pace.reactionMs(random));
        }
        if (xpWindowOpen()) {
            int component = component(skill.get());
            if (!Rs2Widget.clickWidget(name, Optional.of(InterfaceID.XPREWARD), 0, true)
                    && (component == -1 || !Rs2Widget.clickWidget(component))) {
                log.info("Account Starter: lamp: {} not found in the XP window", name);
                return Outcome.cont();
            }
            selected = true;
            Global.sleep((int) pace.reactionMs(random));
            if (!Rs2Widget.clickWidget("Confirm", Optional.of(InterfaceID.XPREWARD), 0, false)
                    && !Rs2Widget.clickWidget(InterfaceID.Xpreward.CONFIRM)) {
                log.info("Account Starter: lamp: no confirm button");
                return Outcome.cont();
            }
        } else if (Rs2Dialogue.hasDialogueOption(name + ".", true) || Rs2Dialogue.hasDialogueOption(name, true)) {
            // the quest lamp lists "Attack." with a full stop; five skills a page
            Rs2Dialogue.clickOption(Rs2Dialogue.hasDialogueOption(name + ".", true) ? name + "." : name, true);
            selected = true;
            if (!Global.sleepUntil(LampActivity::confirmShown, 3000)) {
                log.info("Account Starter: lamp: no Yes after {}; question: {}", name, Rs2Dialogue.getQuestion());
                return Outcome.cont();
            }
            Global.sleep((int) pace.reactionMs(random));
            String all = Rs2Dialogue.getQuestion() + " " + Rs2Dialogue.getDialogueText() + " " + boxText();
            log.info("Account Starter: lamp: confirming {}: {}", name, all);
            if (namesOtherSkill(all, name)) {
                log.info("Account Starter: lamp: the confirmation names another skill; answering No");
                answer(false);
                selected = false;
                return Outcome.cont();
            }
            answer(true);
        } else if (Rs2Dialogue.hasDialogueOption("More options...", true)) {
            List<String> page = optionTexts();
            Rs2Dialogue.clickOption("More options...", true);
            // the next page loads a moment later: a second tick must not click the stale one and skip a page
            Global.sleepUntil(() -> !Rs2Dialogue.isInDialogue() || !optionTexts().equals(page), 1800);
            return Outcome.cont();
        } else {
            log.info("Account Starter: lamp: options do not name {}: {}", name, Rs2Dialogue.getQuestion());
            // close it so the next tick rubs the lamp afresh; the tries and tick caps still bound this
            Dialogs.close();
            selected = false;
            return Outcome.cont();
        }
        int before = carried;
        if (Global.sleepUntil(() -> Rs2Inventory.count(lampId) < before, 3000)) {
            log.info("Account Starter: {} rubbed on {}", lampName, name);
            tries = 0;
            ticks = 0;
            selected = false;
        }
        return Outcome.cont();
    }

    /**
     * The quest lamp confirms in an item box (OBJECTBOX 193:0, "Proceed" / "Cancel", live 2026-12-08), not a dialogue
     * option list; other prompts use Yes / No options.
     */
    private static boolean boxConfirm() {
        return Rs2Widget.hasWidgetText("Proceed", InterfaceID.OBJECTBOX, 0, true);
    }

    private static String boxText() {
        Widget w = Rs2Widget.getWidget(InterfaceID.Objectbox.TEXT);
        return w == null || w.getText() == null ? "" : w.getText();
    }

    private static boolean confirmShown() {
        return boxConfirm() || Rs2Dialogue.hasDialogueOption("Yes", false);
    }

    /** Clicks the accept (Proceed / Yes) or decline (Cancel / No) answer of whichever confirmation is up. */
    private static void answer(boolean yes) {
        if (boxConfirm()) Rs2Widget.clickWidget(yes ? "Proceed" : "Cancel", Optional.of(InterfaceID.OBJECTBOX), 0, true);
        else Rs2Dialogue.clickOption(yes ? "Yes" : "No", false);
    }

    private static List<String> optionTexts() {
        return Rs2Dialogue.getDialogueOptions().stream().map(Widget::getText).collect(Collectors.toList());
    }

    private static boolean xpWindowOpen() {
        return Rs2Widget.isWidgetVisible(InterfaceID.Xpreward.UNIVERSE);
    }

    /**
     * "Yes" or "No" for an open "are you sure" question, or null when it is not one. The lamp prompt's exact wording
     * is not recorded, so "lamp" is not required; the caller only answers when that Yes/No option is on screen.
     */
    static String confirmationAnswer(String question, String skillName) {
        String q = question.toLowerCase(Locale.ROOT);
        if (!q.contains("are you sure")) {
            return null;
        }
        return namesOtherSkill(question, skillName) ? "No" : "Yes";
    }

    static final String CLOSE = "Close";

    /**
     * What to do with a confirmation that is already open before this tick clicked anything: nothing is ever clicked
     * unless this activity selected the skill itself ("Yes", or "No" when it names another skill); CLOSE otherwise;
     * null when it is not a confirmation.
     */
    static String preOpenAnswer(String text, String skillName, boolean selected) {
        String answer = confirmationAnswer(text, skillName);
        return answer == null ? null : selected ? answer : CLOSE;
    }

    /** True when the text names another lamp skill and not ours; a text naming no skill is not a reason to refuse. */
    static boolean namesOtherSkill(String text, String skillName) {
        String t = text.toLowerCase(Locale.ROOT);
        if (t.contains(skillName.toLowerCase(Locale.ROOT))) {
            return false;
        }
        for (Skill s : LAMP_SKILLS) {
            if (t.contains(s.getName().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    static int component(Skill s) {
        switch (s) {
            case FISHING: return InterfaceID.Xpreward.FISHING;
            case WOODCUTTING: return InterfaceID.Xpreward.WOODCUTTING;
            case ATTACK: return InterfaceID.Xpreward.ATTACK;
            case STRENGTH: return InterfaceID.Xpreward.STRENGTH;
            case DEFENCE: return InterfaceID.Xpreward.DEFENCE;
            case RANGED: return InterfaceID.Xpreward.RANGED;
            case MAGIC: return InterfaceID.Xpreward.MAGIC;
            case PRAYER: return InterfaceID.Xpreward.PRAYER;
            case HITPOINTS: return InterfaceID.Xpreward.HITPOINTS;
            case MINING: return InterfaceID.Xpreward.MINING;
            default: return -1;
        }
    }
}
