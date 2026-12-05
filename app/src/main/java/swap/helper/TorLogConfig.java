package swap.helper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;

/**
 * Tor's own notice-level log, in the Tor folder as {@code tor-notice.log}. The app did not enable it,
 * so when onion services stopped answering through the app's Tor (2026-11-27: Dojo, an Electrum server,
 * a Monero node and the ASB's own onion for about five minutes) the reason (a guard, failed circuits,
 * missing descriptors) was lost. Tor's SafeLogging, on here explicitly, replaces addresses with
 * "[scrubbed]".
 */
public final class TorLogConfig {

    public static final String FILE_NAME = "tor-notice.log";
    /** Above this size the log is moved to tor-notice.log.1 (replacing an older one) at start. */
    static final long ROTATE_BYTES = 2L * 1024 * 1024;

    private TorLogConfig() {}

    /** torrc settings for the app's Tor: the notice log in {@code torDir}, addresses scrubbed. */
    public static LinkedHashMap<String, String> overrides(File torDir) {
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        // The path goes in as it is: Tor takes the rest of the line as the file name (spaces included)
        // and does not strip quotes on a Log line, so a quoted path made Tor exit at start
        // (2026-11-27: "Couldn't open file for 'Log notice file "<home folder>/..."'"). --verify-config does
        // not open the file, so only a real start shows it.
        settings.put("Log", "notice file " + new File(torDir, FILE_NAME).getAbsolutePath());
        settings.put("SafeLogging", "1");
        return settings;
    }

    /** Keeps one older log: moves an oversized log aside before Tor appends to it. */
    public static void rotate(File torDir) {
        File log = new File(torDir, FILE_NAME);
        if (log.length() <= ROTATE_BYTES) {
            return;
        }
        try {
            Files.move(log.toPath(), new File(torDir, FILE_NAME + ".1").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // Tor appends to the large file instead; nothing else depends on it.
        }
    }
}
