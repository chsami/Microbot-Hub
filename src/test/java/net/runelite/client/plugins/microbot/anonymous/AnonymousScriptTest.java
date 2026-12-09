package net.runelite.client.plugins.microbot.anonymous;

import net.runelite.api.widgets.Widget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnonymousScriptTest {

    private static Widget skillsRoot(Widget[] skillWidgets) {
        Widget root = mock(Widget.class);
        when(root.isHidden()).thenReturn(false);
        when(root.getStaticChildren()).thenReturn(skillWidgets);
        return root;
    }

    private static Widget[] skillWidgets(Widget totalLevel) {
        Widget[] widgets = new Widget[25];
        for (int i = 0; i < 23; i++) {
            Widget skill = mock(Widget.class);
            when(skill.getDynamicChildren()).thenReturn(new Widget[0]);
            widgets[i] = skill;
        }
        widgets[23] = totalLevel;
        widgets[24] = mock(Widget.class);
        return widgets;
    }

    @Test
    void skillsAnonymizerIgnoresEmptyTotalLevelChildren() {
        Widget totalLevel = mock(Widget.class);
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
        Widget[] components = new Widget[4];
        for (int i = 0; i < components.length; i++) {
            components[i] = mock(Widget.class);
        }
        when(widgets[0].getDynamicChildren()).thenReturn(components);
        Widget root = skillsRoot(widgets);

        assertDoesNotThrow(() -> new AnonymousScript.SkillsAnonymizer("99").anonymize(root));
        verify(components[3], never()).setText(anyString());
    }

    @Test
    void skillsAnonymizerMasksLevelsAndTotal() {
        Widget totalText = mock(Widget.class);
        Widget totalLevel = mock(Widget.class);
        when(totalLevel.getStaticChildren()).thenReturn(new Widget[]{mock(Widget.class), mock(Widget.class), totalText});
        Widget[] widgets = skillWidgets(totalLevel);
        Widget[] components = new Widget[5];
        for (int i = 0; i < components.length; i++) {
            components[i] = mock(Widget.class);
        }
        when(widgets[0].getDynamicChildren()).thenReturn(components);

        new AnonymousScript.SkillsAnonymizer("99").anonymize(skillsRoot(widgets));

        verify(components[3]).setText("99");
        verify(components[4]).setText("99");
        verify(totalText).setText("Total level:<br>2277");
    }

    @Test
    void skillsTooltipAnonymizerIgnoresShortChildren() {
        Widget tooltip = mock(Widget.class);
        when(tooltip.isHidden()).thenReturn(false);
        when(tooltip.getChildren()).thenReturn(new Widget[0]);

        assertDoesNotThrow(() -> new AnonymousScript.SkillsTooltipAnonymizer().anonymize(tooltip));
    }
}
