package swap.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BuyOutcomeTest {

    @Test
    public void onlyAFinishedSwapBoughtItsXmr() {
        assertTrue(BuyOutcome.bought("XMR_REDEEMED"));
        for (String status : new String[] {"REFUNDED", "PARTIALLY_REFUNDED", "REFUND_PENDING", "CANCELLED", "SAFELY_ABORTED",
                "PUNISHED", "BTC_REDEEMED", "XMR_LOCKED", "BTC_LOCKED", "ENC_SIG_SENT", null}) {
            assertFalse(status, BuyOutcome.bought(status));
        }
    }

    @Test
    public void everySwapThatBoughtNothingSaysWhy() {
        assertNull(BuyOutcome.note("XMR_REDEEMED"));
        assertTrue(BuyOutcome.note("REFUNDED").startsWith("Refunded: no XMR was bought"));
        assertTrue(BuyOutcome.note("CANCELLED").startsWith("Cancelled: no XMR was bought"));
        assertTrue(BuyOutcome.note("XMR_LOCKED").startsWith("Not finished yet"));
        assertEquals("Refunded: no XMR was bought. Your BTC came back, minus network fees.\nAgreed amounts, not a purchase. 99393 sats",
                BuyOutcome.hover("REFUNDED", "99393 sats"));
        assertEquals("99393 sats", BuyOutcome.hover("XMR_REDEEMED", "99393 sats"));
    }

    @Test
    public void totalsSayWhatWasLeftOut() {
        assertEquals("From 1 of 1 finished swap", BuyOutcome.totalsHover(1, 1, 0));
        assertEquals("From 1 of 1 finished swap\n1 swap not counted (refunded, cancelled or unfinished)", BuyOutcome.totalsHover(1, 1, 1));
        assertEquals("From 2 of 3 finished swaps\n2 swaps not counted (refunded, cancelled or unfinished)", BuyOutcome.totalsHover(2, 3, 2));
    }
}
