package swap.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.LocalTime;
import org.junit.Before;

import org.junit.Test;

public class HelperSavedServerCheckTest {
    @Test
    public void aServerThatPassedGivesNoWarning() {
        assertNull(HelperSavedServerCheck.warning("Electrum server", "tcp://a.onion:50001", true, null));
    }

    @Test
    public void aFailedServerIsNamedWithTheReasonAndSettings() {
        assertEquals("Your saved Electrum server tcp://a.onion:50001 did not answer two checks 30 s apart (timed out). It is checked again every 10 minutes; if it keeps failing, choose another in Settings.",
                HelperSavedServerCheck.warning("Electrum server", "tcp://a.onion:50001", false, "timed out"));
    }

    @Test
    public void aMissingReasonStillReads() {
        assertEquals("Your saved Monero node http://n.onion:18089 did not answer two checks 30 s apart (no answer). It is checked again every 10 minutes; if it keeps failing, choose another in Settings.",
                HelperSavedServerCheck.warning("Monero node", "http://n.onion:18089", false, " "));
    }

    private static final String SERVER = "tcp://kittycp2gatrqhlwpmbczk5rblw62enrpo2rzwtkfrrr27hq435d4vid.onion:50001";

    @Before
    public void forget() {
        HelperSavedServerCheck.reset();
    }

    /** 2026-11-30: fine at 17:15, dead at 17:46. Only the changes are said; repeats stay quiet. */
    @Test
    public void onlyAChangeIsLogged() {
        assertNull(HelperSavedServerCheck.record("Electrum server", SERVER, true, null, LocalTime.of(17, 15)));
        assertEquals("Your saved Electrum server " + SERVER + " stopped answering (no answer, checked twice at 17:46). It is checked again every 10 minutes; if it keeps failing, choose another in Settings.",
                HelperSavedServerCheck.record("Electrum server", SERVER, false, null, LocalTime.of(17, 46)));
        assertNull(HelperSavedServerCheck.record("Electrum server", SERVER, false, null, LocalTime.of(17, 56)));
        assertEquals("Your saved Electrum server " + SERVER + " is answering again.",
                HelperSavedServerCheck.record("Electrum server", SERVER, true, null, LocalTime.of(18, 6)));
        assertNull(HelperSavedServerCheck.record("Electrum server", SERVER, true, null, LocalTime.of(18, 16)));
    }

    @Test
    public void aServerDownAtTheFirstCheckGetsTheStartupWarning() {
        assertEquals("Your saved Monero node http://n.onion:18089 did not answer two checks 30 s apart (502 Proxy Error). It is checked again every 10 minutes; if it keeps failing, choose another in Settings.",
                HelperSavedServerCheck.record("Monero node", "http://n.onion:18089", false, "502 Proxy Error", LocalTime.of(17, 16)));
    }

    @Test
    public void aSwapStartWarnsOnlyWhenItCannotRouteAround() {
        HelperSavedServerCheck.record("Electrum server", SERVER, false, null, LocalTime.of(17, 46));
        assertEquals("Your Bitcoin server " + SERVER + " did not answer the last check (17:46, no answer), and the swap has"
                        + " no other to use. If the swap does not get going, choose another in Settings \u2192 Electrum.",
                HelperSavedServerCheck.startWarning("Bitcoin server", SERVER, false, "Electrum"));
        assertNull("failover routes around it", HelperSavedServerCheck.startWarning("Bitcoin server", SERVER, true, "Electrum"));
        assertNull("another server was never found down", HelperSavedServerCheck.startWarning("Bitcoin server", "tcp://b.onion:50001", false, "Electrum"));
        HelperSavedServerCheck.record("Electrum server", SERVER, true, null, LocalTime.of(17, 56));
        assertNull("answering again", HelperSavedServerCheck.startWarning("Bitcoin server", SERVER, false, "Electrum"));
    }

    /** 2026-12-01: a public node answered "502 Proxy Error" once at startup and fine right after. */
    @Test
    public void oneFailedAnswerIsAskedAgainBeforeItIsReported() {
        java.util.Iterator<Boolean> answers = java.util.List.of(false, true).iterator();
        int[] asked = {0};
        Boolean result = HelperSavedServerCheck.confirmFailure(() -> { asked[0]++; return answers.next(); }, ok -> ok, 0);
        assertEquals(Boolean.TRUE, result);
        assertEquals(2, asked[0]);
        asked[0] = 0;
        assertEquals(Boolean.TRUE, HelperSavedServerCheck.confirmFailure(() -> { asked[0]++; return true; }, ok -> ok, 0));
        assertEquals("a passing answer is not asked again", 1, asked[0]);
    }

    /** 2026-12-01: down at startup, passed the Settings test 8 minutes later; a swap must not warn about it. */
    @Test
    public void aPassedSettingsTestClearsTheDownState() {
        HelperSavedServerCheck.record("Monero node", "http://n.onion:18089", false, "502 Proxy Error", LocalTime.of(19, 46));
        HelperSavedServerCheck.testPassed("http://n.onion:18089");
        assertNull(HelperSavedServerCheck.startWarning("Monero node", "http://n.onion:18089", false, "Monero"));
        assertNull("the next good check is not news", HelperSavedServerCheck.record("Monero node", "http://n.onion:18089", true, null, LocalTime.of(19, 56)));
    }
}
