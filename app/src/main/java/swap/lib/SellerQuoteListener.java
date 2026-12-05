package swap.lib;

/**
 * Called by the native seller scan with each seller the moment its quote arrives (one entry of the
 * final list, as JSON), on the thread that asked for the list. The final list still carries every
 * seller; this only lets the table show them sooner.
 */
@FunctionalInterface
public interface SellerQuoteListener {
    void onSellerQuoted(String sellerJson);
}
