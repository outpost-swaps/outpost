package swap.helper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class AsbOnionKeyTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File torDir;

    @Before
    public void setUp() {
        torDir = folder.getRoot();
    }

    private File key(String name, String hostname) throws IOException {
        File dir = new File(torDir, "hiddenservice/" + name);
        assertTrue(dir.mkdirs());
        Files.writeString(new File(dir, "hostname").toPath(), hostname);
        return dir;
    }

    private String hostname(String name) throws IOException {
        return Files.readString(new File(torDir, "hiddenservice/" + name + "/hostname").toPath());
    }

    @Test
    public void eachNetworkHasItsOwnKeyFolder() {
        assertEquals("asb-onion-testnet", AsbOnionKey.name(true));
        assertEquals("asb-onion-mainnet", AsbOnionKey.name(false));
        assertNotEquals(AsbOnionKey.name(true), AsbOnionKey.name(false));
    }

    @Test
    public void theOldKeyGoesToTheNetworkTheProfileIsOnSoItsAddressIsKept() throws IOException {
        key("asb-onion", "seller.onion");

        assertTrue(AsbOnionKey.adoptLegacyKey(torDir, false));

        assertEquals("seller.onion", hostname("asb-onion-mainnet"));
        assertFalse(new File(torDir, "hiddenservice/asb-onion").exists());
        // The other network has no key, so Tor makes it a new address.
        assertFalse(new File(torDir, "hiddenservice/asb-onion-testnet").exists());
    }

    @Test
    public void theOldKeyIsMovedOnlyOnce() throws IOException {
        key("asb-onion", "seller.onion");
        assertTrue(AsbOnionKey.adoptLegacyKey(torDir, true));

        // Switching the profile to the other network later must not hand it the same key.
        assertFalse(AsbOnionKey.adoptLegacyKey(torDir, false));
        assertFalse(new File(torDir, "hiddenservice/asb-onion-mainnet").exists());
    }

    @Test
    public void aNetworkThatAlreadyHasAKeyKeepsItAndTheOldOneIsLeftAlone() throws IOException {
        key("asb-onion-testnet", "testnet.onion");
        key("asb-onion", "old.onion");

        assertFalse(AsbOnionKey.adoptLegacyKey(torDir, true));

        assertEquals("testnet.onion", hostname("asb-onion-testnet"));
        assertEquals("old.onion", hostname("asb-onion"));
    }

    @Test
    public void aNewProfileHasNothingToMove() throws IOException {
        assertFalse(AsbOnionKey.adoptLegacyKey(torDir, false));
        assertFalse(new File(torDir, "hiddenservice").exists());
    }
}
