package swap.model;

/**
 * One swap in History. {@code seller} is the seller's address, or "" when it is not recorded (and on the
 * ASB side); {@code sats} and {@code xmrPico} are the swap's amounts, 0 when not recorded.
 */
public record SwapData(String swapId, String status, String date, String seller, long sats, long xmrPico) {

    public SwapData(String swapId, String status, String date) {
        this(swapId, status, date, "", 0, 0);
    }

    public SwapData(String swapId, String status, String date, String seller) {
        this(swapId, status, date, seller, 0, 0);
    }

    /** The first 8 characters of the swap id, as History shows it; the full id is in the hover and Copy. */
    public String shortSwapId() {
        return swapId == null ? "" : swapId.length() > 8 ? swapId.substring(0, 8) : swapId;
    }

    public String getStatus() {
        return status;
    }

    public enum Status {
        STARTED,
        SETUP_COMPLETE,
        BTC_LOCKED,
        XMR_LOCK_PROOF_RECEIVED,
        XMR_LOCKED,
        ENC_SIG_SENT,
        BTC_REDEEMED,
        CANCEL_TIMELOCK_EXPIRED,
        CANCELLED,
        REFUND_PENDING,
        REFUNDED,
        PARTIALLY_REFUNDED,
        PUNISHED,
        SAFELY_ABORTED,
        XMR_REDEEMED,
        INVALID_STATE
    }
}