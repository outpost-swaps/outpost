package swap.model;

/**
 * Asked before a Settings change restarts a running ASB that has unfinished swaps: a new Monero node,
 * a new Electrum server, or new trading settings. The restart pauses those swaps; they resume when the
 * ASB is back, but if it does not start again nothing works on them, and a missed deadline can cost
 * funds. Same concern as Ashigaru Desktop AD-17/AD-27 (a restart that stopped running swaps).
 */
public final class AsbRestartWarning {

    private AsbRestartWarning() {}

    /** Ask only when the ASB is running and has at least one unfinished swap. */
    public static boolean needed(boolean asbRunning, long unfinishedSwaps) {
        return asbRunning && unfinishedSwaps > 0;
    }

    public static String summary(long unfinishedSwaps, String change) {
        return "Changing " + change + " restarts the ASB. It has " + unfinishedSwaps + " unfinished swap"
                + (unfinishedSwaps == 1 ? "" : "s") + ".";
    }

    /** Header, warning title, warning body, safe button, go-ahead button (PopupActiveSwapWarning's order). */
    public static String[] text(long unfinishedSwaps) {
        String them = unfinishedSwaps == 1 ? "it" : "them";
        return new String[] {
                "Keep the current settings until the ASB's swaps finish.",
                "RESTARTING PAUSES THE ASB'S SWAPS",
                "The swaps pause during the restart and resume when the ASB is back, usually within a minute. If the ASB"
                        + " does not start again, nothing works on " + them + " until you start it from the Liquidity page, and"
                        + " a missed deadline can cost funds.",
                "Keep current settings",
                "Change and restart",
        };
    }
}
