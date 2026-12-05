package swap.model;

import org.junit.Test;

import static org.junit.Assert.*;

public class SpotAtQuoteTest {

    @Test
    public void aQuoteIsComparedWithTheSpotItWasMadeAgainst() {
        // 2026-11-28: the ASB asked 2% over a market of 0.0070710; 80 minutes later the live spot was 0.0071623.
        SpotAtQuote spots = new SpotAtQuote();
        spots.quoted("peer", 0.00721242, 0.0070710);
        double spot = spots.spotFor("peer", 0.00721242, 0.0071623);
        assertEquals(0.0070710, spot, 0);
        assertEquals("+2.0%", SellerDisplay.delta(SellerDisplay.deltaPercent(0.00721242, spot)));
    }

    @Test
    public void aNewQuoteReplacesTheOldSpot() {
        SpotAtQuote spots = new SpotAtQuote();
        spots.quoted("peer", 0.0072, 0.0070);
        spots.quoted("peer", 0.0073, 0.0071);
        assertEquals(0.0071, spots.spotFor("peer", 0.0073, 0.0080), 0);
    }

    @Test
    public void withoutARecordedSpotTheLiveOneIsUsed() {
        SpotAtQuote spots = new SpotAtQuote();
        spots.quoted("peer", 0.0072, 0);                                   // spot not known yet at the quote
        assertEquals(0.0071, spots.spotFor("peer", 0.0072, 0.0071), 0);
        assertEquals(0.0071, spots.spotFor("other", 0.0072, 0.0071), 0);   // never quoted
        spots.quoted("peer", 0.0072, 0.0070);
        assertEquals(0.0071, spots.spotFor("peer", 0.0075, 0.0071), 0);   // a different price than recorded
    }
}
