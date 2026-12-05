package swap.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

/** Runs the probe against a small fake Electrum server on this machine (the connector is injected; the app only uses Tor). */
public class HelperElectrumProbeTest {
    // the real mainnet and testnet4 genesis block headers (80 bytes)
    private static final String MAINNET_HEADER = "0100000000000000000000000000000000000000000000000000000000000000000000003ba3edfd7a7b12b27ac72c3e67768f617fc81bc3888a51323a9fb8aa4b1e5e4a29ab5f49ffff001d1dac2b7c";
    private static final String TESTNET4_HEADER = "0100000000000000000000000000000000000000000000000000000000000000000000004e7b2b9128fe0291db0693af2ae418b767e657cd407e80cb1434221eaea7a07a046f3566ffff001dbb0c78";

    private interface Behaviour {
        void serve(BufferedReader in, OutputStream out) throws IOException;
    }

    private static String reply(int id, String result) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + result + "}\n";
    }

    private static Behaviour honest(String header, int height) {
        return (in, out) -> {
            in.readLine();
            out.write(reply(1, "{\"height\":" + height + ",\"hex\":\"00\"}").getBytes(StandardCharsets.UTF_8));
            in.readLine();
            out.write(reply(2, "\"" + header + "\"").getBytes(StandardCharsets.UTF_8));
            out.flush();
        };
    }

    private static HelperElectrumProbe.Result run(Behaviour behaviour, boolean testnet) throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread thread = new Thread(() -> {
                try (Socket client = server.accept()) {
                    behaviour.serve(new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8)), client.getOutputStream());
                } catch (IOException ignored) {
                    // the probe hung up
                }
            });
            thread.setDaemon(true);
            thread.start();
            HelperElectrumProbe.Connector direct = (host, port, tls, timeout) -> {
                Socket socket = new Socket("127.0.0.1", server.getLocalPort());
                socket.setSoTimeout(timeout);
                return socket;
            };
            return HelperElectrumProbe.probe("tcp://fake.onion:50001", testnet, direct, 3000);
        }
    }

    @Test
    public void theGenesisHashesOfTheRealHeadersAreWhatTheProbeExpects() throws Exception {
        assertEquals(HelperElectrumProbe.MAINNET_GENESIS, HelperElectrumProbe.genesisHash(MAINNET_HEADER));
    }

    @Test
    public void anHonestMainnetServerPassesAndReportsItsTip() throws Exception {
        HelperElectrumProbe.Result result = run(honest(MAINNET_HEADER, 975189), false);

        assertTrue(result.reason(), result.ok());
        assertEquals(975189, result.height());
    }

    @Test
    public void aServerOnAnotherChainIsRejected() throws Exception {
        HelperElectrumProbe.Result result = run(honest(MAINNET_HEADER, 975189), true);

        assertFalse(result.ok());
        assertEquals("another chain", result.reason());
    }

    @Test
    public void aServerThatHangsUpOrErrorsIsRejectedWithAReason() throws Exception {
        assertFalse(run((in, out) -> { }, false).ok());
        HelperElectrumProbe.Result error = run((in, out) -> {
            in.readLine();
            out.write("{\"id\":1,\"error\":{\"code\":-1}}\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
        }, false);
        assertFalse(error.ok());
        assertEquals("server error", error.reason());
    }

    /**
     * Like Mullvad's servers: an error for anything until server.version, which the wallet never sends;
     * after it, honest answers (so a probe that sends server.version first would pass it).
     */
    @Test
    public void aServerThatInsistsOnServerVersionFirstIsRejectedLikeTheWalletWouldBe() throws Exception {
        HelperElectrumProbe.Result result = run((in, out) -> {
            boolean greeted = false;
            String line;
            while ((line = in.readLine()) != null) {
                int id = new org.json.JSONObject(line).getInt("id");
                String method = new org.json.JSONObject(line).getString("method");
                String answer;
                if (method.equals("server.version")) {
                    greeted = true;
                    answer = reply(id, "[\"Fake 1.0\",\"1.4\"]");
                } else if (!greeted) {
                    answer = "{\"id\":" + id + ",\"error\":{\"code\":-32600,\"message\":\"server.version first\"}}\n";
                } else if (method.equals("blockchain.headers.subscribe")) {
                    answer = reply(id, "{\"height\":975189,\"hex\":\"00\"}");
                } else {
                    answer = reply(id, "\"" + MAINNET_HEADER + "\"");
                }
                out.write(answer.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        }, false);
        assertFalse("the wallet cannot use it, so the check must not pass it", result.ok());
        assertEquals("server error", result.reason());
    }

    @Test
    public void aMalformedUrlIsRejectedWithoutConnecting() {
        HelperElectrumProbe.Result result = HelperElectrumProbe.probe("nonsense", false, (h, p, t, to) -> { throw new IOException("must not connect"); }, 1000);

        assertFalse(result.ok());
    }

    /** Servers on this machine or the home network are opened directly: Tor refuses them. */
    @Test
    public void onlyRemoteServersGoThroughTor() {
        assertFalse(HelperElectrumProbe.viaTor("192.168.1.20"));
        assertFalse(HelperElectrumProbe.viaTor("127.0.0.1"));
        assertFalse(HelperElectrumProbe.viaTor("umbrel.local"));
        assertFalse(HelperElectrumProbe.viaTor("fd12::1"));
        assertTrue(HelperElectrumProbe.viaTor("abcdefghijklmnop.onion"));
        assertTrue(HelperElectrumProbe.viaTor("electrum.example.org"));
        assertTrue(HelperElectrumProbe.viaTor("8.8.8.8"));
    }

    /**
     * The real connector, with Tor on a dead port: a server on this machine still answers, so it was
     * reached directly. Before this, every server went through Tor, which refuses local addresses,
     * so "Test connection" failed for any server on this machine or the home network.
     */
    @Test
    public void aServerOnThisMachineIsTestedWithoutTor() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            Thread thread = new Thread(() -> {
                try (Socket client = server.accept()) {
                    honest(MAINNET_HEADER, 975189).serve(new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8)), client.getOutputStream());
                } catch (IOException ignored) {
                    // the probe hung up
                }
            });
            thread.setDaemon(true);
            thread.start();
            HelperElectrumProbe.Result result = HelperElectrumProbe.probe("tcp://127.0.0.1:" + server.getLocalPort(), false,
                    HelperElectrumProbe.throughTor(9), 5000);

            assertTrue(result.reason(), result.ok());
            assertEquals(975189, result.height());
        }
    }
}
