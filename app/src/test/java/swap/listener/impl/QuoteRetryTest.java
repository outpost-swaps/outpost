package swap.listener.impl;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class QuoteRetryTest {

    /** Every restart other than a failed quote waits exactly as before (60 s doubling to 10 minutes). */
    @Test
    public void restartsOtherThanAFailedQuoteKeepTheOldWaits() {
        for (int count = 1; count <= 10; count++) {
            long old = Math.min(60L * (1L << Math.min(count - 1, 4)), 600L);
            assertEquals("restart " + count, old, SwapListenerImpl.restartDelaySeconds(count, false));
        }
    }

    /** A failed quote, before any deposit, starts at 10 s and still backs off to 10 minutes. */
    @Test
    public void aFailedQuoteIsRetriedSoonerButStillBacksOff() {
        long[] expected = {10, 20, 40, 80, 160, 320, 600, 600, 600};
        for (int count = 1; count <= expected.length; count++) {
            assertEquals("restart " + count, expected[count - 1], SwapListenerImpl.restartDelaySeconds(count, true));
        }
    }

    @Test
    public void aQuoteThatGotNoAnswerSaysTheSellerCouldNotBeReached() {
        assertEquals("Couldn't reach the seller over Tor; trying again in 10s",
                SwapListenerImpl.quoteRetryDetail("Error getting quote from seller. Retrying...quote request failed: Timeout while waiting for a response", 10));
        assertEquals("Couldn't reach the seller over Tor; trying again in 20s",
                SwapListenerImpl.quoteRetryDetail("quote request failed: Failed to dial the requested peer", 20));
        assertEquals("Couldn't get a quote from the seller; trying again in 10s",
                SwapListenerImpl.quoteRetryDetail("Error getting quote from seller. Retrying...the seller sent a quote that cannot be read", 10));
    }

    private static final String ELECTRUM_DOWN = "Failed to fetch min relay fee from Electrum, and no mempool.space client available";
    private static final String SERVER = "tcp://kittycp2gatrqhlwpmbczk5rblw62enrpo2rzwtkfrrr27hq435d4vid.onion:50001";

    /** 2026-11-30: the Bitcoin server died mid-swap and the log blamed the seller. */
    @Test
    public void aDeadBitcoinServerIsNamedNotTheSeller() {
        assertEquals("Can't reach your Bitcoin server (kittycp2\u2026.onion). Trying again in 10s. If this repeats, choose"
                        + " another server in Settings \u2192 Electrum, or turn on Electrum Failover.",
                SwapListenerImpl.quoteRetryLogLine(ELECTRUM_DOWN, SERVER, 10));
        assertEquals("Can't reach your Bitcoin server; trying again in 10s", SwapListenerImpl.quoteRetryDetail(ELECTRUM_DOWN, 10));
        assertEquals("Can't reach your Bitcoin server. Trying again in 20s. If this repeats, choose another server in"
                + " Settings \u2192 Electrum, or turn on Electrum Failover.", SwapListenerImpl.quoteRetryLogLine(ELECTRUM_DOWN, null, 20));
    }

    @Test
    public void aSellerProblemStillSaysSeller() {
        assertEquals("Couldn't reach the seller over Tor (quote request failed: Timeout while waiting for a response)."
                        + " Trying again in 10s.",
                SwapListenerImpl.quoteRetryLogLine("quote request failed: Timeout while waiting for a response", SERVER, 10));
        assertEquals("Couldn't get a quote from the seller (the seller sent a quote that cannot be read). Trying again in 10s.",
                SwapListenerImpl.quoteRetryLogLine("the seller sent a quote that cannot be read", SERVER, 10));
    }

    @Test
    public void serverNamesAreShort() {
        assertEquals("kittycp2\u2026.onion", SwapListenerImpl.serverName(SERVER));
        assertEquals("bitcoin.mullvad.net", SwapListenerImpl.serverName("ssl://bitcoin.mullvad.net:5010"));
        assertEquals(null, SwapListenerImpl.serverName(""));
    }
}
