package swap.gui.controller.pages;

import java.util.LinkedHashMap;
import java.util.Map;
import swap.model.Seller;

/**
 * What the Sellers table shows after a refresh. A refresh only finds the sellers that answered in time, and
 * over a slow Tor that can be half of them, so replacing the list with it made the list (and the "Max" total
 * under it) shrink and then recover. A seller that does not answer stays for a few refreshes, and a refresh
 * that found less than half of what was known is treated as a poor one and removes nobody.
 */
final class SellerListMerge {
    /** A seller may miss this many refreshes in a row before it leaves the list. */
    static final int MAX_MISSES = 2;

    private SellerListMerge() {}

    /**
     * One row per seller: its peer id, or the whole address when it has none. Keyed by address, a seller that
     * advertises two addresses (say two ports on one IP) was listed twice, once per address that answered.
     */
    static String key(Seller seller) {
        String peerId = swap.model.SellerRecord.peerId(seller.multiaddr());
        return peerId.isEmpty() ? seller.multiaddr() : peerId;
    }

    /**
     * The line under the sellers table while a refresh runs. It counts sellers, not servers: most sellers now
     * arrive in the first seconds, but a server only finishes after its slowest seller times out (60-80 s), so
     * "Checked 3/7" said nothing about the list the user was looking at.
     */
    /** The line under the sellers table once a refresh has finished: the count stays visible. */
    static String foundText(int sellersShown) {
        return sellersShown == 0 ? "No sellers found" : sellersShown + (sellersShown == 1 ? " seller" : " sellers");
    }

    static String searchingText(int sellersShown) {
        return sellersShown == 0 ? "Looking for sellers…" : sellersShown + (sellersShown == 1 ? " seller" : " sellers") + " · still checking…";
    }


    /**
     * What the table shows while answers are still coming in: the list the refresh settled on (or, before that,
     * what was on screen when it started) plus every seller quoted so far, fresh quotes winning. Nothing
     * disappears mid-refresh.
     */
    static Map<String, Seller> shown(Map<String, Seller> settled, Map<String, Seller> onScreenAtStart, Map<String, Seller> quotedSoFar) {
        Map<String, Seller> result = new LinkedHashMap<>(settled != null ? settled : onScreenAtStart);
        // Mid-refresh the row keeps its better address: an IP answering before the onion must not rename it.
        quotedSoFar.forEach((key, fresh) -> result.merge(key, fresh, SellerListMerge::preferred));
        return result;
    }

    /**
     * One seller answering at two addresses (an onion and an IP, say) is one row. The row takes the newest quote
     * at the better address: onion (stays inside Tor), then a host name, then an IP; on a tie, the one already
     * shown. Before, the last answer renamed the row, so names flipped while the list loaded (2026-11-30).
     */
    static Seller preferred(Seller kept, Seller fresh) {
        String address = rank(fresh.multiaddr()) < rank(kept.multiaddr()) ? fresh.multiaddr() : kept.multiaddr();
        return address.equals(fresh.multiaddr()) ? fresh
                : new Seller(address, fresh.minQuantity(), fresh.maxQuantity(), fresh.price(), fresh.refundPolicy());
    }

    private static int rank(String multiaddr) {
        return switch (swap.model.SellerDisplay.kind(multiaddr)) {
            case ONION -> 0;
            case DNS -> 1;
            case IP -> 2;
            default -> 3;
        };
    }

    /**
     * @param previous what the table showed when the refresh started
     * @param found    the sellers that answered this time (their quotes win over the old ones)
     * @param misses   refreshes in a row each unanswered seller has missed; updated here
     */
    static Map<String, Seller> afterRefresh(Map<String, Seller> previous, Map<String, Seller> found, Map<String, Integer> misses) {
        Map<String, Seller> result = new LinkedHashMap<>(found);
        boolean poorRefresh = found.size() * 2 < previous.size();
        for (Map.Entry<String, Seller> known : previous.entrySet()) {
            String key = known.getKey();
            if (found.containsKey(key)) {
                continue;
            }
            if (poorRefresh) {
                result.putIfAbsent(key, known.getValue());
                continue;
            }
            int missed = misses.merge(key, 1, Integer::sum);
            if (missed <= MAX_MISSES) {
                result.putIfAbsent(key, known.getValue());
            } else {
                misses.remove(key);
            }
        }
        found.keySet().forEach(misses::remove);
        return result;
    }
}
