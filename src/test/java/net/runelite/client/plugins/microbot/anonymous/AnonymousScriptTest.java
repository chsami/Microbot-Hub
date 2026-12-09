package net.runelite.client.plugins.microbot.anonymous;

import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnonymousScriptTest {

    private static final int SKILL_COUNT = InterfaceID.Stats.SAILING - InterfaceID.Stats.ATTACK + 1;

    private static Widget widget(int id) {
        Widget widget = mock(Widget.class);
        when(widget.getId()).thenReturn(id);
        return widget;
    }

    private static Widget skillsRoot(Widget[] skillWidgets) {
        Widget root = widget(InterfaceID.Stats.UNIVERSE);
        when(root.isHidden()).thenReturn(false);
        when(root.getStaticChildren()).thenReturn(skillWidgets);
        return root;
    }

    private static Widget[] skillWidgets(Widget totalLevel) {
        Widget[] widgets = new Widget[SKILL_COUNT + 2];
        for (int i = 0; i < SKILL_COUNT; i++) {
            Widget skill = widget(InterfaceID.Stats.ATTACK + i);
            when(skill.getStaticChildren()).thenReturn(new Widget[0]);
            when(skill.getDynamicChildren()).thenReturn(new Widget[0]);
            widgets[i] = skill;
        }
        widgets[SKILL_COUNT] = totalLevel;
        widgets[SKILL_COUNT + 1] = widget(InterfaceID.Stats.TOOLTIP);
        return widgets;
    }

    private static Widget[] levelComponents(int count) {
        Widget[] components = new Widget[count];
        for (int i = 0; i < count; i++) {
            components[i] = mock(Widget.class);
        }
        return components;
    }

    private static Widget totalLevel(Widget totalText) {
        Widget totalLevel = widget(InterfaceID.Stats.TOTAL);
        Widget[] children = new Widget[7];
        for (int i = 0; i < 6; i++) {
            children[i] = widget(InterfaceID.Stats.TOTAL_GRAPHIC0 + i);
        }
        children[6] = totalText;
        when(totalLevel.getStaticChildren()).thenReturn(children);
        return totalLevel;
    }

    @Test
    void skillsLayoutHasSailingBeforeTotal() {
        Widget[] widgets = skillWidgets(totalLevel(widget(InterfaceID.Stats.TOTAL_TEXT6)));

        assertEquals(24, SKILL_COUNT);
        assertEquals(InterfaceID.Stats.SAILING, widgets[23].getId());
        assertEquals(InterfaceID.Stats.TOTAL, widgets[24].getId());
    }

    @Test
    void skillsAnonymizerIgnoresEmptyTotalLevelChildren() {
        Widget totalLevel = widget(InterfaceID.Stats.TOTAL);
        when(totalLevel.getStaticChildren()).thenReturn(new Widget[0]);
        Widget root = skillsRoot(skillWidgets(totalLevel));

        assertDoesNotThrow(() -> new AnonymousScript.SkillsAnonymizer("99").anonymize(root));
    }

    @Test
    void skillsAnonymizerIgnoresMissingTotalLevelWidget() {
        Widget root = skillsRoot(skillWidgets(null));

        assertDoesNotThrow(() -> new AnonymousScript.SkillsAnonymizer("99").anonymize(root));
    }

    @Test
    void skillsAnonymizerSkipsSkillWithFourComponents() {
        Widget[] widgets = skillWidgets(null);
        Widget[] components = levelComponents(4);
        when(widgets[0].getDynamicChildren()).thenReturn(components);
        Widget root = skillsRoot(widgets);

        assertDoesNotThrow(() -> new AnonymousScript.SkillsAnonymizer("99").anonymize(root));
        verify(components[3], never()).setText(anyString());
    }

    @Test
    void skillsAnonymizerMasksSailingAndTotalLevel() {
        Widget totalText = widget(InterfaceID.Stats.TOTAL_TEXT6);
        Widget total = totalLevel(totalText);
        Widget[] widgets = skillWidgets(total);
        Widget[] attack = levelComponents(5);
        Widget[] sailing = levelComponents(5);
        when(widgets[0].getDynamicChildren()).thenReturn(attack);
        when(widgets[23].getDynamicChildren()).thenReturn(sailing);

        new AnonymousScript.SkillsAnonymizer("99").anonymize(skillsRoot(widgets));

        verify(attack[3]).setText("99");
        verify(attack[4]).setText("99");
        verify(sailing[3]).setText("99");
        verify(sailing[4]).setText("99");
        verify(totalText).setText("Total level:<br>2277");
        Widget[] totalChildren = total.getStaticChildren();
        for (int i = 0; i < 6; i++) {
            verify(totalChildren[i], never()).setText(anyString());
        }
    }

    @Test
    void skillsTooltipAnonymizerIgnoresShortChildren() {
        Widget tooltip = mock(Widget.class);
        when(tooltip.isHidden()).thenReturn(false);
        when(tooltip.getChildren()).thenReturn(new Widget[0]);

        assertDoesNotThrow(() -> new AnonymousScript.SkillsTooltipAnonymizer().anonymize(tooltip));
    }
}
