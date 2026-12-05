package swap.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SellerDisplayTest {
    private static final String ONION = "/onion3/dfjynnivvr475rfxwz2ljq7qhv3mkqjtz6ldkb5hnl2vhvhlstfqkfid:9939/p2p/12D3KooWQh1Fq9dJm2z8cE3uR";
    private static final String DNS = "/dns4/maker-a.btc-xmr.com/tcp/9939/p2p/12D3KooWAbCdEf";
    private static final String IP = "/ip4/203.0.113.7/tcp/9939/p2p/12D3KooWAbCdEf";

    @Test
    public void tellsHowASellerIsReached() {
        assertEquals(SellerDisplay.Kind.ONION, SellerDisplay.kind(ONION));
        assertEquals(SellerDisplay.Kind.DNS, SellerDisplay.kind(DNS));
        assertEquals(SellerDisplay.Kind.IP, SellerDisplay.kind(IP));
        assertEquals("onion", SellerDisplay.kind(ONION).tag);
        assertEquals("peer", SellerDisplay.kind("12D3KooW").tag);
    }

    @Test
    public void shortensTheName() {
        assertEquals("dfjynnivvr475rfxwz2ljq7qhv3mkqjtz6ldkb5hnl2vhvhlstfqkfid", SellerDisplay.shortName(ONION));
        assertEquals("maker-a.btc-xmr.com", SellerDisplay.shortName(DNS));
        assertEquals("203.0.113.7", SellerDisplay.shortName(IP));
    }

    @Test
    public void amountsFitTheColumnWithTheSameDecimals() {
        assertEquals("0.0005", SellerDisplay.amount(0.0005));
        assertEquals("0.0293", SellerDisplay.amount(0.02931384));
        assertEquals("0.0020", SellerDisplay.amount(0.002));
        assertEquals("0.1000", SellerDisplay.amount(0.1));
        assertEquals("1.6316", SellerDisplay.amount(1.63163206));
        assertEquals("11.0000", SellerDisplay.amount(11));
        assertEquals("<0.0001", SellerDisplay.amount(0.000021));
        assertEquals("<0.0001", SellerDisplay.amount(0.000001));
        assertEquals("0.0001", SellerDisplay.amount(0.0001));
        assertEquals("0.00776142", SellerDisplay.price(0.00776142));
        assertEquals("0.00800000", SellerDisplay.price(0.008));
    }

    @Test
    public void theHoverShowsTheExactAmount() {
        assertEquals("0.000021 BTC", SellerDisplay.exactAmount(0.000021));
        assertEquals("1.63163206 BTC", SellerDisplay.exactAmount(1.63163206));
        assertEquals("11 BTC", SellerDisplay.exactAmount(11));
        assertEquals("0.002 BTC", SellerDisplay.exactAmount(0.002));
    }

    @Test
    public void comparesWithTheMarket() {
        double percent = SellerDisplay.deltaPercent(0.0077, 0.007633);
        assertEquals("+0.9%", SellerDisplay.delta(percent));
        assertEquals("seller-delta-good", SellerDisplay.deltaStyleClass(percent));
        assertEquals("seller-delta-fair", SellerDisplay.deltaStyleClass(4.0));
        assertEquals("seller-delta-high", SellerDisplay.deltaStyleClass(5.1));
        assertEquals("-1.0%", SellerDisplay.delta(-1.0));
        assertTrue(Double.isNaN(SellerDisplay.deltaPercent(0.0077, 0)));
        assertEquals("-", SellerDisplay.delta(Double.NaN));
    }
}
