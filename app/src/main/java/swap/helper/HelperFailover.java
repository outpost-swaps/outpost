package swap.helper;

import java.util.Collection;

/**
 * Whether a wallet may fail over from the saved Electrum server or Monero node to the app's public ones.
 * One rule for both, used by every place that builds a server pool:
 * <ol>
 *   <li><b>The user's own server is never failed over</b>, whatever the switch says: marked as own
 *       ("My own server/node", or in the own list), or on this computer or the home network. A fallback
 *       would show the wallet's addresses (Electrum) or its sync (Monero) to public servers.</li>
 *   <li>A switch the user set wins: "true" on, "false" off.</li>
 *   <li>Never set: on only when the saved server is one of the app's public servers. A server the user
 *       added stays pinned until they turn failover on, since it may be theirs without being marked
 *       (added before the own setting existed, or the box was not ticked).</li>
 * </ol>
 * History: on by default until 2026-11-07, then opt-in for everyone (N-09), which pinned public servers too:
 * on 2026-11-30 a public Electrum server died mid-swap and the swap had nowhere to go. The owner's rule:
 * failover on by default, but never for the user's own server.
 */
public final class HelperFailover {
    private HelperFailover() {}

    /**
     * @param savedSwitch   the saved failover switch: "true", "false", or null/blank when never set
     * @param markedOwn     the saved "is own" flag for the selected server
     * @param savedServer   the selected server's URL
     * @param ownListJson   the saved list of the user's own servers (JSON array), may be null
     * @param publicServers the app's public servers for this network (packaged list and discovered ones,
     *                      never the ones the user added)
     */
    public static boolean inEffect(String savedSwitch, boolean markedOwn, String savedServer, String ownListJson,
                                   Collection<String> publicServers) {
        if (savedServer == null || savedServer.isBlank()) {
            return false;
        }
        if (markedOwn || HelperOwnNodes.isOwn(ownListJson, savedServer)) {
            return false;
        }
        String setting = savedSwitch == null ? "" : savedSwitch.trim();
        if (setting.equals("true")) {
            return true;
        }
        if (setting.equals("false")) {
            return false;
        }
        return publicServers != null && publicServers.contains(savedServer);
    }
}
