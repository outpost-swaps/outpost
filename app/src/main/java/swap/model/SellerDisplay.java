package swap.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * How a seller row reads in the Sellers table: a short name with a tag for how it is reached
 * (onion, dns, ip), its min-max range, its price and how far that is from the market. Pure text,
 * so it can be tested without a window; the full address stays in the row's tooltip.
 */
public final class SellerDisplay {
    private SellerDisplay() {}

    public enum Kind {
        ONION("onion"), DNS("dns"), IP("ip"), OTHER("peer");

        public final String tag;

        Kind(String tag) {
            this.tag = tag;
        }
    }

    public static Kind kind(String multiaddr) {
        if (multiaddr == null) {
            return Kind.OTHER;
        }
        if (multiaddr.startsWith("/onion3/")) {
            return Kind.ONION;
        }
        if (multiaddr.startsWith("/dns4/") || multiaddr.startsWith("/dns6/") || multiaddr.startsWith("/dns/")) {
            return Kind.DNS;
        }
        if (multiaddr.startsWith("/ip4/") || multiaddr.startsWith("/ip6/")) {
            return Kind.IP;
        }
        return Kind.OTHER;
    }

    /** The second part of the address: the onion, host name or IP. */
    static String host(String multiaddr) {
        String[] parts = multiaddr == null ? new String[0] : multiaddr.split("/");
        return parts.length > 2 ? parts[2] : (multiaddr == null ? "" : multiaddr);
    }

    /**
     * The full name: the onion address (without ".onion", the tag says it), the host name or the IP,
     * with no port or peer id. The table shows its start and cuts the end with "…" if it does not fit.
     */
    public static String shortName(String multiaddr) {
        String host = host(multiaddr);
        switch (kind(multiaddr)) {
            case ONION -> {
                // No ".onion": the tag beside the name already says it.
                return host.contains(":") ? host.substring(0, host.indexOf(':')) : host;
            }
            case DNS, IP -> {
                return host;
            }
            default -> {
                return multiaddr == null ? "" : multiaddr;
            }
        }
    }

    /** A BTC amount for the table: always 4 decimals so a column lines up ("0.0020", "11.0000"); under 0.0001 "<0.0001". */
    public static String amount(double btc) {
        if (btc > 0 && btc < 0.0001) {
            return "<0.0001";
        }
        return BigDecimal.valueOf(btc).setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    /** The exact amount with its unit, for the hover: "0.000021 BTC", "1.63163206 BTC". */
    public static String exactAmount(double btc) {
        return BigDecimal.valueOf(btc).stripTrailingZeros().toPlainString() + " BTC";
    }

    /** The price, BTC per XMR, always 8 decimals (satoshi precision) so the column lines up: "0.00776142". */
    public static String price(double btcPerXmr) {
        return BigDecimal.valueOf(btcPerXmr).setScale(8, RoundingMode.HALF_UP).toPlainString();
    }

    /** How far the price is above (positive) or below the market, in percent; NaN without a market price. */
    public static double deltaPercent(double price, double market) {
        if (!(market > 0)) {
            return Double.NaN;
        }
        return (price / market - 1.0) * 100.0;
    }

    /** "+1.6%", "-0.4%", "-" without a market price. */
    public static String delta(double percent) {
        if (Double.isNaN(percent)) {
            return "-";
        }
        return String.format(Locale.ROOT, "%+.1f%%", percent);
    }

    /** Style for the delta: close to market is good, far above it is a warning. */
    public static String deltaStyleClass(double percent) {
        if (Double.isNaN(percent)) {
            return "seller-delta-unknown";
        }
        if (percent <= 2.0) {
            return "seller-delta-good";
        }
        if (percent <= 5.0) {
            return "seller-delta-fair";
        }
        return "seller-delta-high";
    }
}
