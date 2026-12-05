package swap.model;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The XMR spot price at the moment each seller's quote arrived, so the Sellers table's "Spot" column compares a
 * quote with the market it was made against. Compared with the live spot instead, a quote from before a market
 * move drifted: the list does not refresh while a swap runs, and 80 minutes later a seller asking 2% over the
 * market showed "+0.7%" (2026-11-28).
 */
public final class SpotAtQuote {
    private record Entry(double price, double spot) {}

    private final ConcurrentHashMap<String, Entry> bySeller = new ConcurrentHashMap<>();

    /** Records {@code spot} for this seller's quote; an unknown spot (0 or less) is not recorded. */
    public void quoted(String sellerKey, double price, double spot) {
        if (sellerKey == null || !(spot > 0)) return;
        bySeller.put(sellerKey, new Entry(price, spot));
    }

    /**
     * The spot to compare this seller's price with: the one recorded with this very quote, or {@code liveSpot}
     * when there is none (no spot was known when it arrived, or the price is not the one recorded).
     */
    public double spotFor(String sellerKey, double price, double liveSpot) {
        Entry entry = sellerKey == null ? null : bySeller.get(sellerKey);
        return entry != null && entry.price() == price ? entry.spot() : liveSpot;
    }
}
