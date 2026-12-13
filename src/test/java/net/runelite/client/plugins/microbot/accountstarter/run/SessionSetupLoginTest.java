package net.runelite.client.plugins.microbot.accountstarter.run;

import net.runelite.client.plugins.microbot.util.security.LoginManager;
import org.junit.jupiter.api.Test;

import static net.runelite.client.plugins.microbot.accountstarter.run.SessionSetup.Login.LOGIN;
import static net.runelite.client.plugins.microbot.accountstarter.run.SessionSetup.Login.NO_PROFILE;
import static net.runelite.client.plugins.microbot.accountstarter.run.SessionSetup.Login.WAIT;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SessionSetupLoginTest {
    @Test
    void logsInOnlyWhenNothingElseWill() {
        assertEquals(LOGIN, SessionSetup.login(true, false, false, false, false, true, true));
        assertEquals(WAIT, SessionSetup.login(false, false, false, false, false, true, true), "not at the login screen");
        assertEquals(WAIT, SessionSetup.login(true, true, false, false, false, true, true), "a break handler logs back in");
        assertEquals(WAIT, SessionSetup.login(true, false, true, false, false, true, true), "Auto Login logs back in");
        assertEquals(WAIT, SessionSetup.login(true, false, false, true, false, true, true), "a login is under way");
        assertEquals(WAIT, SessionSetup.login(true, false, false, false, true, true, true), "the player has the mouse");
        assertEquals(WAIT, SessionSetup.login(true, false, false, false, false, true, false), "not due yet");
    }

    @Test
    void noProfileStopsInsteadOfTryingThirtyTimes() {
        assertEquals(NO_PROFILE, SessionSetup.login(true, false, false, false, false, false, true));
    }

    @Test
    void aLatchStopsAndAWaitIsNotATry() {
        assertEquals(SessionSetup.AfterLogin.TRY, SessionSetup.afterLogin(true, null), "a sent login is a try");
        assertEquals(SessionSetup.AfterLogin.TRY, SessionSetup.afterLogin(false, null), "a failure without a reason still counts");
        assertEquals(SessionSetup.AfterLogin.STOP, SessionSetup.afterLogin(false, LoginManager.Refusal.LATCHED));
        assertEquals(SessionSetup.AfterLogin.TRY, SessionSetup.afterLogin(false, LoginManager.Refusal.NOT_SUBMITTED));
        for (LoginManager.Refusal wait : new LoginManager.Refusal[]{LoginManager.Refusal.BUSY, LoginManager.Refusal.INPUT_HELD,
                LoginManager.Refusal.THROTTLED, LoginManager.Refusal.LOCKED_OUT, LoginManager.Refusal.PROFILE_CHANGED}) {
            assertEquals(SessionSetup.AfterLogin.NOT_A_TRY, SessionSetup.afterLogin(false, wait), wait.name());
        }
    }
}
