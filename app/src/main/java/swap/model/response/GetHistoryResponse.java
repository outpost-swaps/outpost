package swap.model.response;

import org.json.JSONArray;
import org.json.JSONObject;
import swap.model.SwapData;

import java.util.ArrayList;
import java.util.List;

public class GetHistoryResponse {
    private final List<SwapData> swaps;

    public GetHistoryResponse(List<SwapData> sellers) {
        this.swaps = sellers;
    }

    public static GetHistoryResponse empty() {
        return new GetHistoryResponse(new ArrayList<>());
    }

    public static GetHistoryResponse fromJson(String json) {
        ArrayList<SwapData> swaps = new ArrayList<>();
        JSONObject responseJson = new JSONObject(json);
        JSONArray swapsArray = responseJson.getJSONArray("swaps");
        // Swap id -> seller address; missing for the ASB history and for swaps without a seller record.
        JSONObject sellers = responseJson.optJSONObject("sellers");
        // Swap id -> {btcSats, xmrPico}; missing for swaps whose amounts were not recorded.
        JSONObject amounts = responseJson.optJSONObject("amounts");
        for (int i = 0; i < swapsArray.length(); i++) {
            JSONObject swapJson = swapsArray.getJSONObject(i);
            String swapId = swapJson.getString("swapId");
            String status = swapJson.getString("status");
            String date = swapJson.optString("date", "");
            String seller = sellers == null ? "" : sellers.optString(swapId, "");
            JSONObject amount = amounts == null ? null : amounts.optJSONObject(swapId);
            long sats = amount == null ? 0 : amount.optLong("btcSats", 0);
            long xmrPico = amount == null ? 0 : amount.optLong("xmrPico", 0);
            swaps.add(new SwapData(swapId, status, date, seller, sats, xmrPico));
        }
        return new GetHistoryResponse(swaps);
    }

    public List<SwapData> getSwaps() {
        return swaps;
    }
}
