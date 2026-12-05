package swap.helper;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A quiet check of the saved Electrum server and Monero node, over Tor: at start, then every 10 minutes while no
 * swap runs, so a server that dies after start shows up before a swap needs it (2026-11-30: the Electrum server
 * passed at 17:15 and died at 17:46, mid-swap, and nothing said so first). The checks carry no wallet data: the
 * Electrum one asks for the chain tip ({@code blockchain.headers.subscribe}), the Monero one for {@code get_info}.
 * It only logs, and only when something changes (down, or answering again); it never changes the choice. The
 * warning points to Settings, where Test connection and the list live. At swap start, {@link #startWarning} says
 * when the last check found a server down that the swap cannot route around.
 */
public final class HelperSavedServerCheck {
    private static final int TIMEOUT_MILLIS = 60_000;
    static final long RECHECK_MINUTES = 10;
    /** A failed check is asked again after this pause before it is reported. */
    static final long CONFIRM_PAUSE_SECONDS = 30;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    /** A server the last check found down: why, and when. */
    record Down(String reason, String time) {}

    /** URL -> its last result: present with a Down when it failed, absent when it answered or was never checked. */
    private static final Map<String, Down> DOWN = new ConcurrentHashMap<>();
    /** URLs checked at least once. */
    private static final Map<String, Boolean> CHECKED = new ConcurrentHashMap<>();

    private HelperSavedServerCheck() {}

    /** The warning for a saved server that failed its probe, or null when it passed. */
    public static String warning(String what, String url, boolean ok, String reason) {
        if (ok) {
            return null;
        }
        return "Your saved " + what + " " + url + " did not answer two checks " + CONFIRM_PAUSE_SECONDS + " s apart ("
                + why(reason) + "). It is checked again every " + RECHECK_MINUTES + " minutes; if it keeps failing, "
                + "choose another in Settings.";
    }

    /**
     * What a check result means for the log, given the previous result for the same URL ({@code wasDown}: null
     * when never checked). Only a change is said: down the first time it fails, and answering again after that.
     */
    static String change(String what, String url, Boolean wasDown, boolean ok, String reason, String time) {
        if (!ok) {
            if (Boolean.TRUE.equals(wasDown)) {
                return null;   // still down: said already
            }
            return wasDown == null ? warning(what, url, false, reason)
                    : "Your saved " + what + " " + url + " stopped answering (" + why(reason) + ", checked twice at "
                            + time + "). It is checked again every " + RECHECK_MINUTES + " minutes; if it keeps failing, "
                            + "choose another in Settings.";
        }
        return Boolean.TRUE.equals(wasDown) ? "Your saved " + what + " " + url + " is answering again." : null;
    }

    /**
     * Said when a swap starts: the last check found the selected server down, and the swap cannot move to another
     * (failover does not apply). Null otherwise. It warns and does not block: the server may be back.
     */
    public static String startWarning(String what, String url, boolean failoverInEffect, String settingsPlace) {
        if (url == null || failoverInEffect) {
            return null;
        }
        Down down = DOWN.get(url);
        if (down == null) {
            return null;
        }
        return "Your " + what + " " + url + " did not answer the last check (" + down.time() + ", " + why(down.reason())
                + "), and the swap has no other to use. If the swap does not get going, choose another in Settings "
                + "→ " + settingsPlace + ".";
    }

    /** Records one result and returns what to log (or null). */
    static String record(String what, String url, boolean ok, String reason, LocalTime now) {
        Boolean wasDown = CHECKED.containsKey(url) ? DOWN.containsKey(url) : null;
        CHECKED.put(url, true);
        String time = now.format(TIME);
        if (ok) {
            DOWN.remove(url);
        } else {
            DOWN.put(url, new Down(reason, time));
        }
        return change(what, url, wasDown, ok, reason, time);
    }

    /**
     * A Test connection in Settings that passed: the server is no longer remembered as down, so a swap starting now
     * does not warn about it (2026-12-01: a node down at startup passed the Settings test 8 minutes later).
     */
    public static void testPassed(String url) {
        if (url != null && DOWN.remove(url) != null) {
            CHECKED.put(url, true);
        }
    }

    /**
     * Asks again after {@code pauseMillis} when the first answer failed, and returns the second answer: a public node
     * behind a proxy can answer one request with an error (a "502 Proxy Error" at startup, 2026-12-01) and the next
     * one fine, and one failure is not worth sending the user to Settings.
     */
    static <R> R confirmFailure(Supplier<R> probe, java.util.function.Predicate<R> ok, long pauseMillis) {
        R first = probe.get();
        if (ok.test(first)) {
            return first;
        }
        try {
            Thread.sleep(pauseMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return first;
        }
        return probe.get();
    }

    /** Forgets every result (tests). */
    static void reset() {
        DOWN.clear();
        CHECKED.clear();
    }

    /**
     * Checks the selected servers now and every {@link #RECHECK_MINUTES} minutes after, on its own daemon thread
     * (a check can wait minutes for Tor, so it never holds a shared pool). A recheck is skipped while a swap runs, so
     * it adds no Tor load to one. The suppliers are read at each check, so a server changed in Settings is checked
     * next time. Never throws.
     */
    public static void startMonitor(boolean testnet, Supplier<String> electrumUrl, Supplier<String> moneroUrl,
                                    BooleanSupplier swapRunning, Consumer<String> log) {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "saved-server-check");
            thread.setDaemon(true);
            return thread;
        });
        boolean[] first = {true};
        timer.scheduleWithFixedDelay(() -> {
            try {
                boolean isFirst = first[0];
                first[0] = false;
                if (!isFirst && swapRunning.getAsBoolean()) {
                    return;
                }
                Integer port = HelperTorPort.waitForSocksPort(120_000);
                if (port == null) {
                    return;
                }
                HelperElectrumProbe.Connector connector = HelperElectrumProbe.throughTor(port);
                String electrum = electrumUrl.get();
                if (electrum != null && !electrum.isBlank()) {
                    HelperElectrumProbe.Result r = confirmFailure(() -> HelperElectrumProbe.probe(electrum, testnet, connector, TIMEOUT_MILLIS),
                            HelperElectrumProbe.Result::ok, CONFIRM_PAUSE_SECONDS * 1000L);
                    emit(log, record("Electrum server", electrum, r.ok(), r.reason(), LocalTime.now()));
                }
                String monero = moneroUrl.get();
                if (monero != null && !monero.isBlank()) {
                    HelperMoneroProbe.Result r = confirmFailure(() -> HelperMoneroProbe.probe(monero, testnet, connector, TIMEOUT_MILLIS),
                            HelperMoneroProbe.Result::ok, CONFIRM_PAUSE_SECONDS * 1000L);
                    emit(log, record("Monero node", monero, r.ok(), r.reason(), LocalTime.now()));
                }
            } catch (Throwable ignored) {
                // a convenience check: never disturb the app
            }
        }, 0, RECHECK_MINUTES, TimeUnit.MINUTES);
    }

    private static String why(String reason) {
        return reason == null || reason.isBlank() ? "no answer" : reason.trim();
    }

    private static void emit(Consumer<String> log, String line) {
        if (line != null && log != null) {
            log.accept(line);
        }
    }
}
