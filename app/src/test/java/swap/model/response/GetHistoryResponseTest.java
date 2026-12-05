package swap.model.response;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import swap.model.SwapData;

public class GetHistoryResponseTest {
    @Test
    public void eachSwapGetsItsSeller() {
        String json = "{\"swaps\":[{\"swapId\":\"262bbc1b-1da4-4771-b164-8e7795eef57b\",\"status\":\"XMR_REDEEMED\",\"date\":\"2026-11-15 03:13\"},"
                + "{\"swapId\":\"f4f60ea0-ba13-48b7-b44b-e489d5036899\",\"status\":\"REFUNDED\",\"date\":\"2026-11-14 04:10\"}],"
                + "\"sellers\":{\"262bbc1b-1da4-4771-b164-8e7795eef57b\":\"/dns4/maker-a.example/tcp/9939/p2p/12D3KooW\"},"
                + "\"amounts\":{\"262bbc1b-1da4-4771-b164-8e7795eef57b\":{\"btcSats\":99757,\"xmrPico\":121582521621}}}";
        GetHistoryResponse response = GetHistoryResponse.fromJson(json);
        SwapData known = response.getSwaps().get(0);
        assertEquals("/dns4/maker-a.example/tcp/9939/p2p/12D3KooW", known.seller());
        assertEquals("262bbc1b", known.shortSwapId());
        assertEquals("", response.getSwaps().get(1).seller());
        assertEquals(99757, known.sats());
        assertEquals(121582521621L, known.xmrPico());
        assertEquals(0, response.getSwaps().get(1).sats());
    }

    @Test
    public void historyWithoutSellersStillReads() {
        GetHistoryResponse response = GetHistoryResponse.fromJson("{\"swaps\":[{\"swapId\":\"abc\",\"status\":\"BTC_LOCKED\"}]}");
        assertEquals("", response.getSwaps().get(0).seller());
        assertEquals("abc", response.getSwaps().get(0).shortSwapId());
        assertEquals("", new SwapData("x", "BTC_LOCKED", "").seller());
    }
}
