package swap.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.json.JSONObject;

/**
 * The seller's final offer, shown for confirmation before the swap commits to locking Bitcoin
 * (0.1.1 #3). Sent by the engine (`src/lock_approval.rs`, {@code LockDetails}) as JSON; this
 * class only reads it and words it, so the texts can be tested without a window.
 */
public final class LockApproval {
    private static final BigDecimal SATS = BigDecimal.valueOf(100_000_000L);
    private static final BigDecimal PICO = BigDecimal.valueOf(1_000_000_000_000L);

    public final String seller;
    public final long btcLockSats;
    public final long lockFeeSats;
    public final long lockVsize;
    public final long xmrPico;
    public final long quotedPriceSats;
    public final long offeredPriceSats;
    public final long refundIfCancelledSats;
    public final long sellerDepositSats;
    public final int timeoutSecs;

    private LockApproval(JSONObject json) {
        seller = json.optString("seller", "");
        btcLockSats = json.optLong("btcLockSats");
        lockFeeSats = json.optLong("lockFeeSats");
        lockVsize = json.optLong("lockVsize");
        xmrPico = json.optLong("xmrPico");
        quotedPriceSats = json.optLong("quotedPriceSats");
        offeredPriceSats = json.optLong("offeredPriceSats");
        refundIfCancelledSats = json.optLong("refundIfCancelledSats");
        sellerDepositSats = json.optLong("sellerDepositSats");
        timeoutSecs = json.optInt("timeoutSecs", 120);
    }

    public static LockApproval fromJson(String json) {
        return new LockApproval(new JSONObject(json));
    }

    /** "0.001 BTC": up to 8 decimals, no trailing zeros. */
    public static String btc(long sats) {
        String text = new BigDecimal(sats).divide(SATS, 8, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
        return (text.contains(".") ? text : text + ".0") + " BTC";
    }

    /** "0.25 XMR": up to 6 decimals, no trailing zeros. */
    public static String xmr(long pico) {
        String text = new BigDecimal(pico).divide(PICO, 6, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
        return (text.contains(".") ? text : text + ".0") + " XMR";
    }

    public String youLock() {
        return btc(btcLockSats) + " + " + btc(lockFeeSats).replace(" BTC", "") + " network fee" + feeRate();
    }

    /** " (4.9 sat/vB)": the lock's fee rate, one decimal; empty when the engine sent no size. */
    String feeRate() {
        if (lockVsize <= 0 || lockFeeSats <= 0) {
            return "";
        }
        BigDecimal rate = BigDecimal.valueOf(lockFeeSats).divide(BigDecimal.valueOf(lockVsize), 1, RoundingMode.HALF_UP);
        return " (" + rate.stripTrailingZeros().toPlainString() + " sat/vB)";
    }

    public String youReceive() {
        return "~" + xmr(xmrPico) + " (before the sweep fee)";
    }

    public String price() {
        return btc(offeredPriceSats) + " per XMR" + priceChange();
    }

    /** How the offer compares with the price the swap started with. */
    String priceChange() {
        if (quotedPriceSats <= 0) {
            return "";
        }
        long diff = offeredPriceSats - quotedPriceSats;
        BigDecimal percent = BigDecimal.valueOf(Math.abs(diff) * 100.0 / quotedPriceSats).setScale(2, RoundingMode.HALF_UP);
        if (percent.signum() == 0) {
            return " (unchanged since you started)";
        }
        return " (" + (diff > 0 ? "+" : "-") + percent.stripTrailingZeros().toPlainString() + "% since you started)";
    }


    public String sellerShort() {
        return seller.length() > 48 ? seller.substring(0, 24) + "…" + seller.substring(seller.length() - 18) : seller;
    }

    public static String title() {
        return "Confirm the swap";
    }

    public static String subtitle() {
        return "The seller's final offer. Nothing is locked yet.";
    }

    /**
     * What a failed swap returns, in the note rather than a row of its own: an "If cancelled" row next to
     * the "Cancel swap" button read as what pressing that button costs, while declining here spends nothing.
     */
    public String note() {
        String deposit = sellerDepositSats > 0 ? " (the seller keeps a " + btc(sellerDepositSats) + " deposit)" : "";
        return "If the swap fails, " + btc(refundIfCancelledSats) + deposit
                + " refunds after about 5 hours. Keep Outpost open until it finishes.";
    }

    public static String declineLabel() {
        return "Cancel swap";
    }

    public static String acceptLabel(int secondsLeft) {
        return "Lock BTC (" + secondsLeft + " s)";
    }
}
