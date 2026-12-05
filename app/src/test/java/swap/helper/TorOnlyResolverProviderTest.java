package swap.helper;

import org.junit.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.junit.Assert.*;

/**
 * The DNS guard is installed for the whole JVM (META-INF/services), so these run against the real resolver
 * path, not a mock: a name outside this computer and the home network must never be looked up locally.
 */
public class TorOnlyResolverProviderTest {

    @Test
    public void outsideNamesAreRefusedByTheRealResolver() {
        for (String name : new String[] {
                "example.com",
                "samouraiwallet.com",
                "dojobay.example.org",
                "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx.onion"}) {
            UnknownHostException e = assertThrows(name + " must not be resolved locally", UnknownHostException.class,
                    () -> InetAddress.getByName(name));
            assertTrue(e.getMessage(), e.getMessage().contains("outside Tor refused"));
        }
    }

    @Test
    public void localNamesStillResolve() throws Exception {
        assertTrue(InetAddress.getByName("localhost").isLoopbackAddress());
        assertNotNull("Java asks for this computer's own name; it must still work", InetAddress.getLocalHost());
    }

    @Test
    public void ipLiteralsNeverReachTheResolver() throws Exception {
        assertEquals("192.168.1.20", InetAddress.getByName("192.168.1.20").getHostAddress());
        assertEquals("127.0.0.1", InetAddress.getByName("127.0.0.1").getHostAddress());
    }

    @Test
    public void rules() {
        assertTrue(TorOnlyResolverProvider.lookupAllowed("localhost", "mac"));
        assertTrue(TorOnlyResolverProvider.lookupAllowed("umbrel.local", "mac"));
        assertTrue(TorOnlyResolverProvider.lookupAllowed("MAC", "mac"));
        assertFalse(TorOnlyResolverProvider.lookupAllowed("example.com", "mac"));
        assertFalse(TorOnlyResolverProvider.lookupAllowed("x.onion", "mac"));
        assertFalse(TorOnlyResolverProvider.lookupAllowed(".local", "mac"));
        assertFalse(TorOnlyResolverProvider.lookupAllowed("", "mac"));
        assertFalse(TorOnlyResolverProvider.lookupAllowed("example.com", null));

        assertTrue(TorOnlyResolverProvider.reverseLookupAllowed(new byte[] {127, 0, 0, 1}));
        byte[] v6Loopback = new byte[16];
        v6Loopback[15] = 1;
        assertTrue(TorOnlyResolverProvider.reverseLookupAllowed(v6Loopback));
        assertFalse(TorOnlyResolverProvider.reverseLookupAllowed(new byte[] {8, 8, 8, 8}));
        assertFalse(TorOnlyResolverProvider.reverseLookupAllowed(new byte[] {(byte) 192, (byte) 168, 1, 20}));
    }
}
