package swap.gui.controller.pages;

import org.junit.Test;

import static org.junit.Assert.*;

/** Settings' Test connection buttons go back to "Test connection" a minute after a result. */
public class TestResultClearTest {

    @Test
    public void theTimerClearsItsOwnResult() {
        Object run = new Object();
        assertTrue(SettingsController.resultStillShown(run, run, false));
    }

    @Test
    public void aLaterTestIsLeftAlone() {
        assertFalse("a newer test's result must not be cleared by an older timer",
                SettingsController.resultStillShown(new Object(), new Object(), false));
    }

    @Test
    public void aRunningTestIsLeftAlone() {
        Object run = new Object();
        assertFalse("never clear while the button shows a running test",
                SettingsController.resultStillShown(run, run, true));
        assertFalse(SettingsController.resultStillShown(null, null, false));
    }

    @Test
    public void theResultStaysUpForAMinute() {
        assertEquals(60.0, SettingsController.TEST_RESULT_SHOWN.toSeconds(), 0.0);
    }
}
