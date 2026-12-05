package swap.helper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The app's DNS guard: every host-name lookup in this JVM goes through here (installed with
 * META-INF/services/java.net.spi.InetAddressResolverProvider, JEP 418), and only names on this computer or
 * the home network are looked up: localhost, *.local (HelperOwnNodes.isLocalHost, the rule the engine uses)
 * and this computer's own name. Every other name is refused and logged once, so nothing in the app, or in a
 * library it uses, can resolve a name outside Tor. A name for Tor must reach the SOCKS proxy unresolved;
 * java.net code that tries a local lookup first then falls back to handing Tor the name.
 *
 * <p>Why: the Dojo test and the Dojo list resolved the Dojo's name with the system resolver before
 * connecting through Tor (fixed in 26f270c). Code review had passed them; this makes any such lookup fail
 * loudly instead of leaking quietly.
 */
public final class TorOnlyResolverProvider extends InetAddressResolverProvider {

    private static final Logger log = LoggerFactory.getLogger(TorOnlyResolverProvider.class);
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    @Override
    public InetAddressResolver get(Configuration configuration) {
        InetAddressResolver system = configuration.builtinResolver();
        String ownName = configuration.lookupLocalHostName();
        return new InetAddressResolver() {
            @Override
            public Stream<InetAddress> lookupByName(String host, LookupPolicy policy) throws UnknownHostException {
                if (!lookupAllowed(host, ownName)) {
                    refused("lookup of " + host);
                    throw new UnknownHostException(host + ": DNS lookup outside Tor refused");
                }
                return system.lookupByName(host, policy);
            }

            @Override
            public String lookupByAddress(byte[] address) throws UnknownHostException {
                if (!reverseLookupAllowed(address)) {
                    refused("reverse lookup of an address");
                    throw new UnknownHostException("reverse DNS lookup outside Tor refused");
                }
                return system.lookupByAddress(address);
            }
        };
    }

    @Override
    public String name() {
        return "Outpost Tor-only resolver";
    }

    /** Names that may be looked up on this computer: local ones and the computer's own name. */
    static boolean lookupAllowed(String host, String ownName) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String h = host.trim();
        return HelperOwnNodes.isLocalHost(h) || (ownName != null && h.equalsIgnoreCase(ownName));
    }

    /** Reverse lookups only for loopback: anything else would ask a DNS server about that address. */
    static boolean reverseLookupAllowed(byte[] address) {
        if (address == null) {
            return false;
        }
        if (address.length == 4) {
            return (address[0] & 0xff) == 127;
        }
        if (address.length == 16) {
            for (int i = 0; i < 15; i++) {
                if (address[i] != 0) return false;
            }
            return address[15] == 1;
        }
        return false;
    }

    private static void refused(String what) {
        if (REPORTED.add(what)) {
            log.warn("DNS guard: refused a {} (names outside this computer and the home network go to Tor unresolved)", what);
        }
    }
}
