package swap.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LockApprovalTest {
    // The JSON the engine sends (src/lock_approval.rs, test the_offer_is_summarised_from_the_setup_amounts).
    private static final String OFFER = "{\"seller\":\"/onion3/abc:9939/p2p/12D3KooW\",\"btcLockSats\":100000,\"lockFeeSats\":250,"
            + "\"xmrPico\":250000000000,\"quotedPriceSats\":390000,\"offeredPriceSats\":400000,"
            + "\"refundIfCancelledSats\":97300,\"sellerDepositSats\":2000,\"timeoutSecs\":90}";

    @Test
    public void readsWhatTheEngineSends() {
        LockApproval offer = LockApproval.fromJson(OFFER);
        assertEquals(100_000, offer.btcLockSats);
        assertEquals(250_000_000_000L, offer.xmrPico);
        assertEquals(90, offer.timeoutSecs);
    }

    @Test
    public void wordsTheAmounts() {
        LockApproval offer = LockApproval.fromJson(OFFER);
        assertEquals("0.001 BTC + 0.0000025 network fee", offer.youLock());
        assertEquals("~0.25 XMR (before the sweep fee)", offer.youReceive());
        assertEquals("0.004 BTC per XMR (+2.56% since you started)", offer.price());
        assertEquals("If the swap fails, 0.000973 BTC (the seller keeps a 0.00002 BTC deposit) refunds after about 5 hours. Keep Outpost open until it finishes.", offer.note());
    }

    @Test
    public void saysWhenThePriceIsUnchangedOrBetter() {
        String same = OFFER.replace("\"offeredPriceSats\":400000", "\"offeredPriceSats\":390000");
        assertTrue(LockApproval.fromJson(same).price().endsWith("(unchanged since you started)"));
        String better = OFFER.replace("\"offeredPriceSats\":400000", "\"offeredPriceSats\":380000");
        assertTrue(LockApproval.fromJson(better).price().endsWith("(-2.56% since you started)"));
    }

    @Test
    public void aSellerWithoutADepositIsNotMentionedAsKeepingOne() {
        String noDeposit = OFFER.replace("\"sellerDepositSats\":2000", "\"sellerDepositSats\":0");
        assertEquals("If the swap fails, 0.000973 BTC refunds after about 5 hours. Keep Outpost open until it finishes.", LockApproval.fromJson(noDeposit).note());
    }

    @Test
    public void wholeAmountsKeepADecimal() {
        assertEquals("1.0 BTC", LockApproval.btc(100_000_000L));
        assertEquals("2.0 XMR", LockApproval.xmr(2_000_000_000_000L));
        assertEquals("Lock BTC (45 s)", LockApproval.acceptLabel(45));
    }

    /** 2026-11-30, mainnet swap 9eb1d760: 607 sats for the 123-vbyte lock. */
    @Test
    public void showsTheFeeRateWhenTheEngineSendsTheSize() {
        LockApproval offer = LockApproval.fromJson("{\"btcLockSats\":99393,\"lockFeeSats\":607,\"lockVsize\":123}");
        assertEquals("0.00099393 BTC + 0.00000607 network fee (4.9 sat/vB)", offer.youLock());
        assertEquals(" (2 sat/vB)", LockApproval.fromJson("{\"lockFeeSats\":246,\"lockVsize\":123}").feeRate());
        assertEquals("", LockApproval.fromJson("{\"lockFeeSats\":246}").feeRate());   // an engine without the size
    }
}
