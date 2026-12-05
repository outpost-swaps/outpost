package swap.model;

/**
 * Shared wording for the "still working" heartbeats in the swap log and status line, so every
 * one of them counts time the same way: "40s" under a minute, "2m" on whole minutes, otherwise
 * "2m 30s". Heartbeats count ticks rather than reading the clock, so a 2-minute heartbeat reads
 * exactly 2m, 4m, 6m instead of drifting to "2m 1s".
 */
public final class HeartbeatText {

    private HeartbeatText() {
    }

    public static String elapsed(long seconds) {
        if (seconds < 60) return seconds + "s";
        long minutes = seconds / 60, rest = seconds % 60;
        return rest == 0 ? minutes + "m" : minutes + "m " + rest + "s";
    }

    /** Elapsed time at the n-th tick of a heartbeat with this period. */
    public static long atTick(long tick, long periodSeconds) {
        return tick * periodSeconds;
    }

    /**
     * "Still preparing swap... 1m". The note about slow Tor is said once, at the first minute: repeated in a long
     * parenthesis every 30 s it buried the lines that mattered (2026-11-30).
     */
    public static String preparingSwap(long seconds) {
        return "Still preparing swap... " + elapsed(seconds)
                + (seconds == 60 ? " (everything goes over Tor; slow connections can add a minute or two)" : "");
    }

    /** "Still resuming swap... 1m", with the Tor note once, at the first minute (as {@link #preparingSwap}). */
    public static String resumingSwap(long seconds) {
        return "Still resuming swap... " + elapsed(seconds)
                + (seconds == 60 ? " (loading the wallets over Tor; slow connections can add a minute or two)" : "");
    }
}
