package swap.model;

/**
 * What a swap in Swap History actually bought. Only a finished swap (XMR_REDEEMED) bought XMR; the
 * amounts recorded for any other swap are what was agreed, so they are shown dimmed with a note and
 * left out of the totals.
 */
public final class BuyOutcome {

    private BuyOutcome() {
    }

    /** True when the swap finished and the XMR was bought: only these count in the totals. */
    public static boolean bought(String status) {
        return "XMR_REDEEMED".equals(status);
    }

    /** Why the row's amounts are not a purchase, for its hover; null when the swap bought its XMR. */
    public static String note(String status) {
        if (status == null) return null;
        return switch (status) {
            case "XMR_REDEEMED" -> null;
            case "REFUNDED" -> "Refunded: no XMR was bought. Your BTC came back, minus network fees.";
            case "PARTIALLY_REFUNDED" -> "Partially refunded: no XMR was bought. Part of your BTC came back; the swap's log has the details.";
            case "REFUND_PENDING" -> "Refund on its way: no XMR was bought. Your BTC is being returned, minus network fees.";
            case "CANCELLED" -> "Cancelled: no XMR was bought.";
            case "SAFELY_ABORTED" -> "Stopped before any BTC was sent: nothing was paid or bought.";
            case "PUNISHED" -> "Punished: the seller claimed the BTC after the refund window closed. The swap's log has the details.";
            case "BTC_REDEEMED" -> "The seller has claimed the BTC and your XMR is being claimed. Counted once it arrives.";
            default -> "Not finished yet. Counted once the XMR arrives.";
        };
    }

    /** The amount's hover: the note above the exact amount, or just the amount for a finished swap. */
    public static String hover(String status, String amount) {
        String note = note(status);
        if (note == null) return amount;
        String agreed = "Agreed amounts, not a purchase.";
        return amount == null ? note + "\n" + agreed : note + "\n" + agreed + " " + amount;
    }

    /** The totals' hover: how many swaps a figure comes from, and how many were left out. */
    public static String totalsHover(int from, int counted, int left) {
        String text = "From " + from + " of " + counted + (counted == 1 ? " finished swap" : " finished swaps");
        if (left == 0) return text;
        return text + "\n" + left + (left == 1 ? " swap" : " swaps") + " not counted (refunded, cancelled or unfinished)";
    }
}
