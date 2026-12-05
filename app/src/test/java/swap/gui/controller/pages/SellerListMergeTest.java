package swap.gui.controller.pages;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;
import swap.model.Seller;

public class SellerListMergeTest {

    private static Seller seller(String address, double max) {
        return new Seller(address, 0.001, max, 0.0075, "100%");
    }

    private static Map<String, Seller> sellers(String... addresses) {
        Map<String, Seller> map = new LinkedHashMap<>();
        for (String address : addresses) {
            map.put(address, seller(address, 1.0));
        }
        return map;
    }

    @Test
    public void anEmptyTableJustTakesWhatWasFound() {
        Map<String, Seller> result = SellerListMerge.afterRefresh(sellers(), sellers("a", "b"), new HashMap<>());
        assertEquals(2, result.size());
    }

    @Test
    public void aSellerThatMissesOneRefreshStaysAndOneThatMissesThreeLeaves() {
        Map<String, Integer> misses = new HashMap<>();
        Map<String, Seller> table = sellers("a", "b", "c", "d");
        // "d" never answers while the other three do (a good refresh each time)
        for (int round = 1; round <= SellerListMerge.MAX_MISSES; round++) {
            table = SellerListMerge.afterRefresh(table, sellers("a", "b", "c"), misses);
            assertTrue("still listed after " + round + " miss(es)", table.containsKey("d"));
        }
        table = SellerListMerge.afterRefresh(table, sellers("a", "b", "c"), misses);
        assertFalse("gone after one miss too many", table.containsKey("d"));
        assertEquals(3, table.size());
    }

    @Test
    public void aPoorRefreshRemovesNobodyAndDoesNotCountAsAMiss() {
        Map<String, Integer> misses = new HashMap<>();
        Map<String, Seller> table = sellers("a", "b", "c", "d", "e", "f");
        // slow Tor: only one of six answered
        for (int round = 0; round < 5; round++) {
            table = SellerListMerge.afterRefresh(table, sellers("a"), misses);
        }
        assertEquals(6, table.size());
        assertTrue(misses.isEmpty());
    }

    @Test
    public void aSellerThatAnswersAgainStartsFromZeroMisses() {
        Map<String, Integer> misses = new HashMap<>();
        Map<String, Seller> table = sellers("a", "b", "c");
        table = SellerListMerge.afterRefresh(table, sellers("a", "b"), misses);      // "c" misses once
        assertEquals(Integer.valueOf(1), misses.get("c"));
        table = SellerListMerge.afterRefresh(table, sellers("a", "b", "c"), misses); // answers again
        assertFalse(misses.containsKey("c"));
        for (int i = 0; i < SellerListMerge.MAX_MISSES; i++) {
            table = SellerListMerge.afterRefresh(table, sellers("a", "b"), misses);
        }
        assertTrue("two fresh misses are still within the allowance", table.containsKey("c"));
    }

    @Test
    public void theFreshQuoteReplacesTheOldOne() {
        Map<String, Seller> previous = new LinkedHashMap<>();
        previous.put("a", seller("a", 1.0));
        Map<String, Seller> found = new LinkedHashMap<>();
        found.put("a", seller("a", 2.5));
        Map<String, Seller> result = SellerListMerge.afterRefresh(previous, found, new HashMap<>());
        assertEquals(2.5, result.get("a").maxQuantity(), 0.0);
    }

    @Test
    public void aSellerQuotedMidRefreshIsShownAtOnceAndNothingDisappears() {
        Map<String, Seller> onScreen = sellers("old1", "old2");
        Map<String, Seller> quoted = new LinkedHashMap<>();
        quoted.put("old1", seller("old1", 3.0));
        quoted.put("new", seller("new", 1.0));
        Map<String, Seller> shown = SellerListMerge.shown(null, onScreen, quoted);
        assertEquals(3, shown.size());
        assertTrue(shown.containsKey("old2"));
        assertEquals(3.0, shown.get("old1").maxQuantity(), 0.0);

        // Once the refresh has settled, late quotes join the settled list instead.
        Map<String, Seller> settled = sellers("old1");
        Map<String, Seller> late = sellers("late");
        Map<String, Seller> afterSettle = SellerListMerge.shown(settled, onScreen, late);
        assertEquals(2, afterSettle.size());
        assertFalse(afterSettle.containsKey("old2"));
    }

    @Test
    public void oneSellerWithTwoAddressesIsOneRow() {
        String peer = "12D3KooWEMq58eksT5eJPookK5SGVkXaMSYuNMHdorKRoWYLyui8";
        Seller tcp = seller("/ip4/168.119.180.1/tcp/9939/p2p/" + peer, 1.0);
        Seller ws = seller("/ip4/168.119.180.1/tcp/9940/ws/p2p/" + peer, 1.0);
        assertEquals(SellerListMerge.key(tcp), SellerListMerge.key(ws));
        Map<String, Seller> quoted = new LinkedHashMap<>();
        quoted.put(SellerListMerge.key(tcp), tcp);
        quoted.put(SellerListMerge.key(ws), ws);
        assertEquals(1, SellerListMerge.shown(null, new LinkedHashMap<>(), quoted).size());
        // No peer id: the address itself is the key.
        assertEquals("/ip4/1.2.3.4/tcp/1", SellerListMerge.key(seller("/ip4/1.2.3.4/tcp/1", 1.0)));
    }

    private static final String ONION = "/onion3/abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuv:9939/p2p/12D3KooWPeer";
    private static final String IP = "/ip4/203.0.113.7/tcp/9939/p2p/12D3KooWPeer";

    @Test
    public void anOnionAnsweringAfterTheIpTakesTheRowOnce() {
        Seller ip = seller(IP, 1.0);
        Seller onion = new Seller(ONION, 0.001, 2.0, 0.0076, "100%");
        Seller row = SellerListMerge.preferred(ip, onion);
        assertEquals(ONION, row.multiaddr());
        assertEquals(0.0076, row.price(), 0);
        // the IP answering again later keeps the onion name, with the IP's newer quote
        Seller again = SellerListMerge.preferred(row, new Seller(IP, 0.001, 3.0, 0.0077, "100%"));
        assertEquals(ONION, again.multiaddr());
        assertEquals(3.0, again.maxQuantity(), 0);
        assertEquals(0.0077, again.price(), 0);
    }

    @Test
    public void midRefreshAnIpAnswerDoesNotRenameAnOnionRow() {
        Map<String, Seller> onScreen = new LinkedHashMap<>();
        onScreen.put("peer", seller(ONION, 1.0));
        Map<String, Seller> quoted = new LinkedHashMap<>();
        quoted.put("peer", seller(IP, 2.0));
        Seller row = SellerListMerge.shown(null, onScreen, quoted).get("peer");
        assertEquals(ONION, row.multiaddr());
        assertEquals(2.0, row.maxQuantity(), 0);
    }
}
