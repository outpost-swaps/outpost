package swap.helper;

import java.util.List;
import org.json.JSONArray;

/**
 * Which Monero nodes / Electrum servers the user has marked as their own, and which node a
 * "Public node" / "Personal node" choice should select. Pure functions over the saved JSON array so
 * they can be tested without a window.
 */
public final class HelperOwnNodes {
    private HelperOwnNodes() {}

    /** Host part of a node address such as {@code http://user@host:18081}, lower-cased. */
    static String host(String url) {
        if (url == null) {
            return "";
        }
        String s = url.trim().toLowerCase();
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            s = s.substring(scheme + 3);
        }
        int slash = s.indexOf('/');
        if (slash >= 0) {
            s = s.substring(0, slash);
        }
        int at = s.lastIndexOf('@');
        if (at >= 0) {
            s = s.substring(at + 1);
        }
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            return close > 0 ? s.substring(1, close) : s;
        }
        int colon = s.indexOf(':');
        return colon >= 0 ? s.substring(0, colon) : s;
    }

    /**
     * This machine or the user's own network: localhost, loopback, the private IPv4 ranges,
     * IPv4 link-local, IPv6 unique-local and link-local, and multicast-DNS {@code *.local} names.
     * The same rule as the engine ({@code bitcoin_wallet::tor_policy::host_is_local}): these are
     * reached directly, because Tor refuses them. Any other name goes through Tor.
     */
    public static boolean isLocal(String url) {
        return isLocalHost(host(url));
    }

    /** {@link #isLocal} for a bare host (IPv6 without brackets). */
    public static boolean isLocalHost(String host) {
        if (host == null) {
            return false;
        }
        String h = host.trim().toLowerCase();
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        if (h.equals("localhost") || (h.length() > ".local".length() && h.endsWith(".local"))) {
            return true;
        }
        if (h.contains(":")) {
            return isLocalIpv6(h);
        }
        String[] p = h.split("\\.");
        if (p.length != 4) {
            return false;
        }
        try {
            int[] octets = new int[4];
            for (int i = 0; i < 4; i++) {
                octets[i] = Integer.parseInt(p[i]);
                if (octets[i] < 0 || octets[i] > 255) {
                    return false;
                }
            }
            int a = octets[0];
            int b = octets[1];
            return a == 127 || a == 10 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31)
                    || (a == 169 && b == 254);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** IPv6 loopback, unique-local (fc00::/7) and link-local (fe80::/10). */
    private static boolean isLocalIpv6(String h) {
        if (h.equals("::1")) {
            return true;
        }
        int colon = h.indexOf(':');
        if (colon <= 0 || colon > 4) {
            return false;
        }
        try {
            int first = Integer.parseInt(h.substring(0, colon), 16);
            return (first & 0xfe00) == 0xfc00 || (first & 0xffc0) == 0xfe80;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * What the Add Node box starts as: only local and private-network addresses, which are the
     * user's own machine or network. Not .onion: most public Monero nodes are onions, and a Monero
     * node marked as the user's own is trusted alone to confirm a seller's lock (no witnesses), so
     * that must be a deliberate choice (funds-risk review 2026-11-13).
     */
    public static boolean suggestOwn(String url) {
        return isLocal(url);
    }

    public static boolean contains(String savedJson, String url) {
        if (url == null) {
            return false;
        }
        for (String own : parse(savedJson)) {
            if (own.equals(url)) {
                return true;
            }
        }
        return false;
    }

    /** Own = marked by the user, or a local address (always the user's machine or network). */
    public static boolean isOwn(String savedJson, String url) {
        return contains(savedJson, url) || isLocal(url);
    }

    public static String with(String savedJson, String url, boolean own) {
        JSONArray out = new JSONArray();
        for (String existing : parse(savedJson)) {
            if (!existing.equals(url)) {
                out.put(existing);
            }
        }
        if (own) {
            out.put(url);
        }
        return out.toString();
    }

    /**
     * The node a radio choice selects, or {@code null} when there is none (for "personal node": the
     * user has not saved one, so the Add Node window should open).
     */
    public static String pick(boolean wantOwn, String lastOwn, String lastPublic, String savedJson, List<String> shown) {
        String last = wantOwn ? lastOwn : lastPublic;
        if (last != null && shown.contains(last) && isOwn(savedJson, last) == wantOwn) {
            return last;
        }
        for (String candidate : shown) {
            if (isOwn(savedJson, candidate) == wantOwn) {
                return candidate;
            }
        }
        return null;
    }

    private static List<String> parse(String savedJson) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        if (savedJson == null || savedJson.isBlank()) {
            return out;
        }
        try {
            JSONArray array = new JSONArray(savedJson);
            for (int i = 0; i < array.length(); i++) {
                out.add(array.getString(i));
            }
        } catch (Exception ignored) {
            // a damaged value is treated as "none marked"
        }
        return out;
    }
}
