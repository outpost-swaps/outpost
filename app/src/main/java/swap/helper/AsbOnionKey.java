package swap.helper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Which Tor key the ASB's onion address comes from: one per network.
 *
 * <p>Up to 0.1.0 there was one key, {@code hiddenservice/asb-onion}, whatever the network. A
 * profile that was switched between testnet and mainnet (or a mainnet profile made from a copy of
 * a testnet one, 2026-11-14) advertised the same .onion for both ASBs, which links the two
 * sellers to one operator. Each network now has its own key folder; the other network gets a
 * fresh address the first time its ASB runs.
 *
 * <p>The old key is moved, once, to the network the profile is on when the update first runs, so
 * an ASB that already advertises its address keeps it.
 */
public final class AsbOnionKey {

    /** The single key folder of 0.1.0 and earlier. */
    static final String LEGACY = "asb-onion";

    private AsbOnionKey() {}

    /** The hidden-service name (its folder under {@code hiddenservice/}) for {@code testnet}. */
    public static String name(boolean testnet) {
        return LEGACY + (testnet ? "-testnet" : "-mainnet");
    }

    /**
     * Moves the 0.1.0 key to this network's folder when this network has none yet. Does nothing
     * when there is no old key or this network already has its own (the old one is then left
     * alone: it may be the other network's address).
     *
     * @return whether the old key was moved
     */
    public static boolean adoptLegacyKey(File torDir, boolean testnet) throws IOException {
        File services = new File(torDir, "hiddenservice");
        File legacy = new File(services, LEGACY);
        File target = new File(services, name(testnet));
        if (!legacy.isDirectory() || target.exists()) {
            return false;
        }
        Files.move(legacy.toPath(), target.toPath());
        return true;
    }
}
