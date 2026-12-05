package swap.lib;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import swap.model.Seller;

public class SellerQuoteListenerTest {

    /** The JSON of one entry of the native seller list (`SellerData`, camelCase). */
    private static final String QUOTED = "{\"multiaddr\":\"/dns4/maker.example/tcp/443/wss/p2p/12D3KooWEMq58eksT5eJPookK5SGVkXaMSYuNMHdorKRoWYLyui8\","
            + "\"status\":{\"offline\":false,\"price\":\"0.0081\",\"minQuantity\":\"0.001\",\"maxQuantity\":\"0.05\",\"refundPolicy\":\"100%\"}}";

    @Test
    public void eachQuotedSellerReachesTheConsumer() {
        List<Seller> got = new ArrayList<>();
        AppSwap.quoteListener(got::add).onSellerQuoted(QUOTED);
        assertEquals(1, got.size());
        assertEquals(0.0081, got.get(0).getPrice(), 1e-12);
        assertEquals(0.05, got.get(0).maxQuantity(), 1e-12);
    }

    @Test
    public void unreadableOrUnquotedEntriesAreSkippedWithoutThrowing() {
        List<Seller> got = new ArrayList<>();
        SellerQuoteListener listener = AppSwap.quoteListener(got::add);
        listener.onSellerQuoted("not json");
        listener.onSellerQuoted(QUOTED.replace("\"offline\":false", "\"offline\":true"));
        assertEquals(0, got.size());
    }

    @Test
    public void noConsumerMeansNoListener() {
        assertNull(AppSwap.quoteListener(null));
    }
}
