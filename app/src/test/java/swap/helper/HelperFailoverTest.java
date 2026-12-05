package swap.helper;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * The failover rule. Most important (owner, 2026-11-30): a server the user set up as their own NEVER fails over
 * to a public one, whatever the switch says.
 */
public class HelperFailoverTest {
    private static final String PUBLIC = "tcp://kittycp2gatrqhlwpmbczk5rblw62enrpo2rzwtkfrrr27hq435d4vid.onion:50001";
    private static final String PUBLIC_2 = "ssl://bitcoin.mullvad.net:5010";
    private static final List<String> PUBLIC_LIST = List.of(PUBLIC, PUBLIC_2);
    private static final String ADDED = "tcp://myelectrumxyz.onion:50001";

    // ---- the user's own server: never, in every combination ----

    @Test
    public void anOwnServerNeverFailsOverWhateverTheSwitchSays() {
        for (String own : List.of(ADDED, PUBLIC)) {          // even a public URL, once marked as own
            for (String setting : new String[] {null, "", "true", "false"}) {
                assertFalse(own + " / " + setting, HelperFailover.inEffect(setting, true, own, null, PUBLIC_LIST));
            }
        }
    }

    @Test
    public void aServerInTheOwnListNeverFailsOverEvenWithoutTheFlag() {
        String ownList = "[\"" + ADDED + "\"]";
        for (String setting : new String[] {null, "true", "false"}) {
            assertFalse(HelperFailover.inEffect(setting, false, ADDED, ownList, PUBLIC_LIST));
        }
    }

    @Test
    public void aServerOnThisComputerOrTheHomeNetworkNeverFailsOver() {
        for (String local : List.of("tcp://127.0.0.1:50001", "tcp://localhost:50001", "tcp://192.168.1.20:50001",
                "tcp://10.0.0.5:50001", "tcp://umbrel.local:50001", "http://127.0.0.1:18081",
                "http://192.168.1.30:18089")) {
            for (String setting : new String[] {null, "true"}) {
                assertFalse(local + " / " + setting, HelperFailover.inEffect(setting, false, local, null, PUBLIC_LIST));
            }
        }
    }

    @Test
    public void aServerTheUserAddedStaysPinnedUntilTheyTurnFailoverOn() {
        // Added before the own setting existed, or the box was not ticked: it may be theirs.
        assertFalse(HelperFailover.inEffect(null, false, ADDED, null, PUBLIC_LIST));
        assertFalse(HelperFailover.inEffect("", false, ADDED, "[]", PUBLIC_LIST));
        assertTrue(HelperFailover.inEffect("true", false, ADDED, null, PUBLIC_LIST));   // their explicit choice
    }

    // ---- public servers ----

    @Test
    public void aPublicServerFailsOverByDefault() {
        // 2026-11-30: this server died mid-swap with the switch never set, and the swap had nowhere to go.
        assertTrue(HelperFailover.inEffect(null, false, PUBLIC, null, PUBLIC_LIST));
        assertTrue(HelperFailover.inEffect("", false, PUBLIC_2, "[]", PUBLIC_LIST));
    }

    @Test
    public void aSwitchTheUserTurnedOffStaysOff() {
        assertFalse(HelperFailover.inEffect("false", false, PUBLIC, null, PUBLIC_LIST));
        assertFalse(HelperFailover.inEffect(" false ", false, PUBLIC, null, PUBLIC_LIST));
    }

    @Test
    public void noServerOrNoListMeansNoFailover() {
        assertFalse(HelperFailover.inEffect(null, false, null, null, PUBLIC_LIST));
        assertFalse(HelperFailover.inEffect(null, false, "", null, PUBLIC_LIST));
        assertFalse(HelperFailover.inEffect(null, false, PUBLIC, null, null));
    }
}
